package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Organizações preparadas para os testes da quota de projetos (ENT-02, ENT-03, PRJ-01), e leituras
 * de conferência que trazem o resultado gravado de volta como o superusuário do contêiner, sem
 * depender do código testado.
 *
 * <p>Uma organização no FREE é aberta pelo {@link StartFreePlanUseCase} real, como faz a criação da
 * organização. O que exigiria um fluxo inteiro de outro módulo, como um período do PRO com as datas
 * de que um teste precisa, ou projetos que já existem, é gravado aqui como o superusuário, só em
 * testes: em runtime, só um pagamento confirmado inicia um período do PRO (PAY-04).
 */
public final class ProjectQuotaScenario {

  private final TenantAccessScenario organizations;
  private final StartFreePlanUseCase startFreePlan;

  public ProjectQuotaScenario(
      TenantAccessScenario organizations, StartFreePlanUseCase startFreePlan) {
    this.organizations = organizations;
    this.startFreePlan = startFreePlan;
  }

  /** Uma nova organização ativa com o FREE de base e o contador de uso em zero. */
  public TenantId organizationOnFree(String label) {
    TenantId tenant = organizations.organization(label);
    startFreePlan.execute(new TenantContext(tenant, new IdentityId(UUID.randomUUID())));
    return tenant;
  }

  /**
   * {@code count} projetos ativos criados por {@code creator} (um membro da organização), com o
   * contador avançado na mesma medida, como se tivessem sido criados um a um.
   */
  public static void occupy(TenantId tenant, IdentityId creator, int count) throws SQLException {
    update(
        "insert into public.projects (tenant_id, id, name, created_by)"
            + " select ?, gen_random_uuid(), 'Existente ' || g, ? from generate_series(1, ?) g",
        count,
        tenant.value(),
        creator.value(),
        count);
    update(
        "update public.usage set active_projects = active_projects + ? where tenant_id = ?",
        1,
        count,
        tenant.value());
  }

  /**
   * Um período do PRO da organização com o pagamento que o comprou, feito por algum membro dela: o
   * banco não aceita período sem um. Só em testes.
   *
   * @return o identificador do período
   */
  public static UUID paidPeriod(TenantId tenant, String status, Instant startsAt, Instant endsAt)
      throws SQLException {
    UUID payment = PaymentFixture.confirmed(tenant, startsAt);
    UUID period = UUID.randomUUID();
    update(
        "insert into public.subscriptions"
            + " (tenant_id, id, plan_code, status, starts_at, ends_at, payment_id)"
            + " values (?, ?, 'PRO', ?, ?, ?, ?)",
        1,
        tenant.value(),
        period,
        status,
        Timestamp.from(startsAt),
        Timestamp.from(endsAt),
        payment);
    return period;
  }

  /** Apaga o contador de uso: uma criação quebrada, que a reserva tem de recusar por segurança. */
  public static void dropCounter(TenantId tenant) throws SQLException {
    update("delete from public.usage where tenant_id = ?", 1, tenant.value());
  }

  /** Apaga o FREE de base: uma criação quebrada, que a reserva tem de recusar por segurança. */
  public static void dropBaseline(TenantId tenant) throws SQLException {
    update(
        "delete from public.subscriptions where tenant_id = ? and plan_code = 'FREE'",
        1,
        tenant.value());
  }

  /** O contador de uso como gravado. */
  public static int counter(TenantId tenant) throws SQLException {
    return number("select active_projects from public.usage where tenant_id = ?", tenant.value());
  }

  /** Os projetos ativos como gravados, contados sem depender do contador. */
  public static int activeProjects(TenantId tenant) throws SQLException {
    return number(
        "select count(*) from public.projects where tenant_id = ? and status = 'ACTIVE'",
        tenant.value());
  }

  /** As participações de quem criou, como gravadas. */
  public static int assignments(TenantId tenant) throws SQLException {
    return number(
        "select count(*) from public.project_members where tenant_id = ?", tenant.value());
  }

  /** Os eventos de auditoria de {@code action} na organização. */
  public static int audited(TenantId tenant, String action) throws SQLException {
    return number(
        "select count(*) from public.audit_events where tenant_id = ? and action = ?",
        tenant.value(),
        action);
  }

  private static void update(String sql, int expectedRows, Object... parameters)
      throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(expectedRows);
    }
  }

  private static int number(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).as(sql).isTrue();
        return rows.getInt(1);
      }
    }
  }
}
