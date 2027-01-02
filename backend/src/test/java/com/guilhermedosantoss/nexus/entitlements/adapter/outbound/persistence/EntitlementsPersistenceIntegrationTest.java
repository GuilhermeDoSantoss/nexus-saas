package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Planos contratados e uso no banco real, com a role de runtime ({@code ENT-01}): o FREE de base e
 * o contador em zero existem exatamente uma vez por organização, só são gravados para a organização
 * da transação, e a role de runtime só os muda até onde os privilégios dela deixam. Toda afirmação
 * sobre linhas gravadas as lê como o superusuário do contêiner, fora do Row-Level Security.
 */
@IntegrationTest
class EntitlementsPersistenceIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String UNIQUE_VIOLATION = "23505";

  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private SubscriptionRepository subscriptions;
  @Autowired private UsageRepository usage;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;

  private TenantId organizationA;
  private TenantId organizationB;

  @BeforeEach
  void twoOrganizations() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = scenario.organization("Entitlements A");
    organizationB = scenario.organization("Entitlements B");
  }

  @Test
  void startingTheFreePlanStoresOneOpenEndedFreeBaselineAndAZeroCounter() throws SQLException {
    startFreePlan.execute(context(organizationA));

    assertThat(baselines(organizationA)).containsExactly("FREE ACTIVE open-ended");
    assertThat(counters(organizationA)).containsExactly(0);
    assertThat(baselines(organizationB)).isEmpty();
    assertThat(counters(organizationB)).isEmpty();
  }

  /** É o índice único, e não uma conferência prévia, que recusa um segundo FREE de base. */
  @Test
  void anOrganizationNeverGetsASecondBaseline() throws SQLException {
    startFreePlan.execute(context(organizationA));

    Throwable second = catchThrowable(() -> startFreePlan.execute(context(organizationA)));

    assertThat(sqlState(second)).isEqualTo(UNIQUE_VIOLATION);
    assertThat(baselines(organizationA)).containsExactly("FREE ACTIVE open-ended");
    assertThat(counters(organizationA)).containsExactly(0);
  }

  @Test
  void aTransactionOfOneOrganizationCannotStartThePlanOfAnother() throws SQLException {
    Throwable subscriptionForB =
        catchThrowable(() ->
            transactions.run(
                context(organizationA),
                () ->
                    runtime
                        .sql(
                            "insert into public.subscriptions (tenant_id, id, plan_code)"
                                + " values (:tenant, :id, 'FREE')")
                        .param("tenant", organizationB.value())
                        .param("id", UUID.randomUUID())
                        .update()));
    Throwable usageForB =
        catchThrowable(() ->
            transactions.run(
                context(organizationA),
                () ->
                    runtime
                        .sql("insert into public.usage (tenant_id) values (:tenant)")
                        .param("tenant", organizationB.value())
                        .update()));

    assertThat(sqlState(subscriptionForB)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(sqlState(usageForB)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(baselines(organizationB)).isEmpty();
    assertThat(counters(organizationB)).isEmpty();
  }

  /** Os repositórios recusam antes do banco quando a transação não é a da organização. */
  @Test
  void theRepositoriesRequireTheTransactionOfTheSameOrganization() throws SQLException {
    assertThatThrownBy(
            () -> subscriptions.startBaseline(organizationA, UUID.randomUUID(), PlanCode.FREE))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(
            () -> transactions.run(context(organizationB), () -> usage.open(organizationA)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(baselines(organizationA)).isEmpty();
    assertThat(counters(organizationA)).isEmpty();
  }

  /**
   * A criação da organização insere; a reserva de quota (ENT-02) lê os períodos do plano e avança o
   * contador da própria organização. Mudar, encerrar ou suspender um período, apagar, e levar um
   * contador para outra organização ficam fora do alcance da role de runtime. Um período pago só
   * pode ser inserido com o pagamento dele, o que {@code PaidPeriodPersistenceIntegrationTest}
   * prova, e a única coisa gravada nele depois é que o fim foi registrado ({@code
   * PlanExpirationIntegrationTest}).
   */
  @Test
  void theRuntimeRoleCanOnlyOpenTheBaselineAndTheCounter() throws SQLException {
    startFreePlan.execute(context(organizationA));
    UUID a = organizationA.value();
    for (String statement :
        List.of(
            "select * from public.subscriptions",
            "select * from public.usage",
            "update public.subscriptions set plan_code = 'PRO'",
            "update public.usage set tenant_id = '" + UUID.randomUUID() + "'",
            "update public.subscriptions set ends_at = now() + interval '1 day'",
            "update public.subscriptions set status = 'SUSPENDED'",
            "update public.subscriptions set payment_id = null",
            "delete from public.subscriptions",
            "delete from public.usage",
            "insert into public.subscriptions (tenant_id, id, plan_code, status)"
                + " values ('"
                + a
                + "', '"
                + UUID.randomUUID()
                + "', 'PRO', 'ACTIVE')",
            "select payment_id from public.subscriptions",
            "insert into public.usage (tenant_id, active_projects) values ('" + a + "', 3)")) {
      Throwable failure =
          catchThrowable(() ->
              transactions.run(context(organizationA), () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(baselines(organizationA)).containsExactly("FREE ACTIVE open-ended");
    assertThat(counters(organizationA)).containsExactly(0);
  }

  private static TenantContext context(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  private static List<String> baselines(TenantId tenant) throws SQLException {
    return query(
        "select plan_code || ' ' || status || ' '"
            + " || case when ends_at is null then 'open-ended' else 'bounded' end"
            + " from public.subscriptions where tenant_id = ?",
        tenant);
  }

  private static List<Integer> counters(TenantId tenant) throws SQLException {
    return query("select active_projects from public.usage where tenant_id = ?", tenant).stream()
        .map(Integer::valueOf)
        .toList();
  }

  private static List<String> query(String sql, TenantId tenant) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, tenant.value());
      try (ResultSet rows = statement.executeQuery()) {
        List<String> values = new java.util.ArrayList<>();
        while (rows.next()) {
          values.add(rows.getString(1));
        }
        return values;
      }
    }
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }
}
