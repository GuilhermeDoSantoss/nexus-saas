package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As leituras {@code usage} e {@code subscription} do blueprint, por HTTP real e com o PostgreSQL
 * (ENT-05): o FREE de base de uma organização nova, um período PRO em vigor com as datas dele, um
 * plano cheio que não foi excedido, o estado depois do fim do PRO com projetos acima do FREE, a
 * organização B nunca misturada na resposta de A, e nenhum cache. As recusas da rota (sem sessão,
 * outra organização, suspensa) são células da suíte de autorização.
 */
@IntegrationTest
class EntitlementHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantId a;
  private TenantId b;
  private BrowserSession viewer;
  private IdentityId viewerId;

  EntitlementHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void twoOrganizations() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Plano pela web A");
    b = quota.organizationOnFree("Plano pela web B");
    viewer = new BrowserSession(port);
    assertThat(viewer.signIn(identityProvider, "viewer-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    viewerId =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(viewer.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    scenario.grant(a, viewerId, MembershipRole.VIEWER);
    // A mesma pessoa em B, para os projetos de B também poderem ser dela e, mesmo assim, nunca
    // contarem em A.
    scenario.grant(b, viewerId, MembershipRole.OWNER);
  }

  /**
   * Uma organização nova: FREE, sem período, 0 de 5, sem excesso; nenhuma das respostas fica em
   * cache.
   */
  @Test
  void aNewOrganizationIsOnFreeWithEveryFreeSlot() {
    HttpResponse<String> usage = viewer.get(usage(a));
    HttpResponse<String> subscription = viewer.get(subscription(a));

    for (HttpResponse<String> answer : List.of(usage, subscription)) {
      assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
      assertThat(answer.headers().firstValue("Cache-Control"))
          .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
      assertThat(answer.body()).doesNotContainIgnoringCase("price").doesNotContain("payment");
    }
    JsonNode quota = JSON.readTree(usage.body());
    assertThat(quota.get("plan").asString()).isEqualTo("FREE");
    assertThat(quota.get("activeProjectLimit").asInt()).isEqualTo(5);
    assertThat(quota.get("activeProjects").asInt()).isZero();
    assertThat(quota.get("slotsLeft").asInt()).isEqualTo(5);
    assertThat(quota.get("overLimit").asBoolean()).isFalse();
    JsonNode plan = JSON.readTree(subscription.body());
    assertThat(plan.get("plan").asString()).isEqualTo("FREE");
    assertThat(plan.get("period").isNull()).isTrue();
  }

  /**
   * Um período PRO em vigor mostra PRO, as datas dele e 50; depois de um período PRO terminar com
   * oito projetos ativos, FREE, 0 vagas, acima do limite. Os projetos de B nunca contam em A.
   */
  @Test
  void aPaidPeriodAndItsEndAreReflected() throws SQLException {
    Instant now = databaseNow();
    Instant ends = now.plus(Duration.ofDays(20));
    ProjectQuotaScenario.paidPeriod(a, "ACTIVE", now.minus(Duration.ofDays(10)), ends);
    ProjectQuotaScenario.occupy(a, viewerId, 7);
    ProjectQuotaScenario.occupy(b, viewerId, 3);

    JsonNode pro = JSON.readTree(viewer.get(usage(a)).body());
    JsonNode proPeriod = JSON.readTree(viewer.get(subscription(a)).body());
    assertThat(proPeriod.get("plan").asString()).isEqualTo("PRO");
    assertThat(Instant.parse(proPeriod.get("period").get("endsAt").asString()))
        .isCloseTo(ends, org.assertj.core.api.Assertions.within(Duration.ofMillis(1)));
    assertThat(pro.get("activeProjectLimit").asInt()).isEqualTo(50);
    assertThat(pro.get("activeProjects").asInt()).isEqualTo(7);
    assertThat(pro.get("slotsLeft").asInt()).isEqualTo(43);

    endPaidPeriods(a);
    ProjectQuotaScenario.occupy(a, viewerId, 1);
    JsonNode after = JSON.readTree(viewer.get(usage(a)).body());
    assertThat(after.get("plan").asString()).isEqualTo("FREE");
    assertThat(JSON.readTree(viewer.get(subscription(a)).body()).get("period").isNull()).isTrue();
    assertThat(after.get("activeProjects").asInt()).isEqualTo(8);
    assertThat(after.get("slotsLeft").asInt()).isZero();
    assertThat(after.get("overLimit").asBoolean()).isTrue();
  }

  /** Exatamente no limite do FREE: nenhuma vaga, mas não acima do limite (ADR-012). */
  @Test
  void aFullPlanIsNotAnExceededPlan() throws SQLException {
    ProjectQuotaScenario.occupy(a, viewerId, 5);

    JsonNode full = JSON.readTree(viewer.get(usage(a)).body());

    assertThat(full.get("slotsLeft").asInt()).isZero();
    assertThat(full.get("overLimit").asBoolean()).isFalse();
  }

  private String usage(TenantId tenant) {
    return EntitlementAPI.USAGE_PATH.replace("{tenantId}", tenant.toString());
  }

  private String subscription(TenantId tenant) {
    return EntitlementAPI.SUBSCRIPTION_PATH.replace("{tenantId}", tenant.toString());
  }

  // Leva todo período pago da organização para o passado, como se tivesse acabado.
  private static void endPaidPeriods(TenantId tenant) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "update public.subscriptions set starts_at = clock_timestamp() - interval '31 days',"
                    + " ends_at = clock_timestamp() - interval '1 second'"
                    + " where tenant_id = ? and plan_code = 'PRO'")) {
      statement.setObject(1, tenant.value());
      statement.executeUpdate();
    }
  }

  private static Instant databaseNow() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "select to_char(clock_timestamp() at time zone 'UTC',"
                    + " 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')");
        ResultSet rows = statement.executeQuery()) {
      rows.next();
      return Instant.parse(rows.getString(1));
    }
  }
}
