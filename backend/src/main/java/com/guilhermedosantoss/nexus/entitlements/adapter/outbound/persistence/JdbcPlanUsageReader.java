package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link PlanUsageReader} num comando só sobre {@code usage}, {@code subscriptions} e {@code
 * plans}, filtrado pela organização e pelo Row-Level Security.
 *
 * <p><b>Por que um comando só.</b> Em READ COMMITTED, cada comando tira a própria fotografia dos
 * dados; ler o contador e os períodos em separado poderia juntar uma contagem com períodos de outro
 * momento. Um comando vê uma fotografia, e {@code statement_timestamp()} é o instante dela, aquele
 * em que o plano em vigor é decidido. Não é {@code now()}, que é o começo da transação, nem há o
 * lock da quota: uma leitura nunca entra na fila de quem escreve.
 *
 * <p>Os períodos entram por left join para uma organização sem o FREE de base ainda devolver o
 * contador, sem períodos, e o domínio recusar por segurança, em vez de a leitura fingir que falta o
 * contador.
 */
@Component
final class JdbcPlanUsageReader implements PlanUsageReader {

  private static final String READ =
      """
      select u.active_projects, statement_timestamp() as read_at,
             s.plan_code, s.status, s.starts_at, s.ends_at, p.active_project_limit
        from public.usage u
        left join public.subscriptions s on s.tenant_id = u.tenant_id
        left join public.plans p on p.code = s.plan_code
       where u.tenant_id = :tenantId
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPlanUsageReader(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Optional<Reading> read(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(READ)
        .param("tenantId", tenantId.value())
        .query(rows -> {
          Integer activeProjects = null;
          Instant readAt = null;
          List<PlanPeriod> periods = new ArrayList<>();
          while (rows.next()) {
            activeProjects = rows.getInt("active_projects");
            readAt = rows.getObject("read_at", OffsetDateTime.class).toInstant();
            if (rows.getString("plan_code") != null) {
              periods.add(PlanPeriodRows.period(rows));
            }
          }
          return activeProjects == null
              ? Optional.<Reading>empty()
              : Optional.of(new Reading(activeProjects, periods, readAt));
        });
  }
}
