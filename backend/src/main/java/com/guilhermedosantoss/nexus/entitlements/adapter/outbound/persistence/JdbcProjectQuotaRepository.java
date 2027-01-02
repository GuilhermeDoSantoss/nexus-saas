package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link ProjectQuotaRepository} sobre {@code usage}, {@code subscriptions} e {@code plans}.
 *
 * <p>A linha de {@code usage} é o mutex da quota da organização (ADR-006): {@link #lockUsage} a
 * trava com {@code FOR UPDATE} sob um {@code lock_timeout} local da transação, e {@link
 * #addActiveProject} a avança na mesma transação. A constraint {@code
 * usage_active_projects_not_negative} impede a contagem de ficar abaixo de zero; o limite superior
 * é o do plano, decidido pelo domínio com o lock na mão, porque muda com o plano em vigor e não
 * pode ser uma constraint fixa. Os limites são lidos de {@code plans}, a única fonte dos números
 * (ENT-01): nenhum está escrito no código.
 */
@Component
final class JdbcProjectQuotaRepository implements ProjectQuotaRepository {

  /**
   * Quanto uma reserva espera pelo contador que outra segura. Uma criação o segura por poucos
   * comandos, sem chamada externa, então uma espera maior significa que algo travou; quem chama
   * recebe um erro que pode ser tentado de novo ({@code 503}), em vez de prender uma conexão
   * indefinidamente. É o mesmo limite da administração de membros.
   */
  static final String LOCK_TIMEOUT = "5s";

  // SET LOCAL: o limite dura até o fim desta transação e nunca vaza para a conexão do pool. É um
  // literal porque SET não aceita parâmetro.
  private static final String BOUND_LOCK_WAIT = "set local lock_timeout = '" + LOCK_TIMEOUT + "'";

  // Em READ COMMITTED, uma transação que esperou aqui lê a contagem confirmada por quem tinha o
  // lock antes, nunca uma antiga.
  private static final String LOCK_USAGE =
      """
      select active_projects
        from public.usage
       where tenant_id = :tenantId
         for update
      """;

  // O instante em que o plano em vigor é decidido (ENT-04, decisão D1): o relógio do banco, lido
  // uma vez, num comando próprio, depois de obtido o lock acima. Não é now(): esse é o começo da
  // transação, e uma que começou antes do fim de um período PRO e esperou aqui até depois dele
  // ainda veria o PRO. Também não é clock_timestamp() dentro do comando que trava: ali, o valor
  // pode ser calculado antes da espera. Um relógio só para todas as instâncias da aplicação, sob o
  // mesmo lock que serializa a decisão.
  private static final String CLOCK_AFTER_LOCK = "select clock_timestamp()";

  private static final String PLAN_PERIODS =
      """
      select s.plan_code, s.status, s.starts_at, s.ends_at, p.active_project_limit
        from public.subscriptions s
        join public.plans p on p.code = s.plan_code
       where s.tenant_id = :tenantId
      """;

  private static final String ADD_ACTIVE_PROJECT =
      """
      update public.usage
         set active_projects = active_projects + 1, updated_at = now()
       where tenant_id = :tenantId
      """;

  // O piso está no comando: um contador em zero é deixado como está e comunicado, nunca diminuído.
  private static final String REMOVE_ACTIVE_PROJECT =
      """
      update public.usage
         set active_projects = active_projects - 1, updated_at = now()
       where tenant_id = :tenantId and active_projects > 0
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectQuotaRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Optional<LockedUsage> lockUsage(TenantId tenantId) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    Optional<Integer> activeProjects;
    try {
      activeProjects =
          jdbc.sql(LOCK_USAGE)
              .param("tenantId", tenantId.value())
              .query((row, number) -> row.getInt("active_projects"))
              .optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "The usage counter");
    }
    return activeProjects.map(count ->
        new LockedUsage(
            count, jdbc.sql(CLOCK_AFTER_LOCK).query(OffsetDateTime.class).single().toInstant()));
  }

  @Override
  public List<PlanPeriod> planPeriods(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(PLAN_PERIODS)
        .param("tenantId", tenantId.value())
        .query((row, number) -> PlanPeriodRows.period(row))
        .list();
  }

  @Override
  public void addActiveProject(TenantId tenantId) {
    guard.requireActive(tenantId);
    int updated = jdbc.sql(ADD_ACTIVE_PROJECT).param("tenantId", tenantId.value()).update();
    if (updated != 1) {
      throw new IllegalStateException("The usage counter of the organization was not updated");
    }
  }

  @Override
  public boolean removeActiveProject(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(REMOVE_ACTIVE_PROJECT).param("tenantId", tenantId.value()).update() == 1;
  }
}
