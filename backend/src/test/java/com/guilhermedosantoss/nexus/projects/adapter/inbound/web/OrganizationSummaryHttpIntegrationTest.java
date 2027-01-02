package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TaskFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O contrato HTTP do resumo ({@code WEB-05}): o documento exato, nunca guardado em cache, o dia
 * obrigatório e estrito, e uma recusa que não diz nada sobre uma organização em que a pessoa não
 * está. O que cada papel conta está provado em {@code OrganizationSummaryIntegrationTest}.
 */
@IntegrationTest
class OrganizationSummaryHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String DAY = "2026-12-28";

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantId organization;
  private TenantId foreign;
  private BrowserSession owner;
  private IdentityId ownerId;
  private BrowserSession viewer;

  OrganizationSummaryHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void anOrganizationWithAnOwnerAndAViewer() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    organization = quota.organizationOnFree("Resumo pela web");
    foreign = quota.organizationOnFree("Resumo alheio");
    owner = signedIn("owner");
    ownerId = identity(owner);
    viewer = signedIn("viewer");
    scenario.grant(organization, ownerId, MembershipRole.OWNER);
    scenario.grant(organization, identity(viewer), MembershipRole.VIEWER);
  }

  /** Campo a campo, então um campo renomeado, trocado ou a mais falha. */
  @Test
  void theDocumentHoldsOnlyTheNumbersAndIsNeverCached() throws SQLException {
    ProjectId active = ProjectFixture.project(organization, ownerId, "Portal", Instant.now());
    ProjectId archived = ProjectFixture.project(organization, ownerId, "Antigo", Instant.now());
    ProjectFixture.archive(organization, archived);
    LocalDate past = LocalDate.parse(DAY).minusDays(1);
    int amount = 1;
    for (TaskStatus status : TaskStatus.values()) {
      for (int index = 0; index < amount; index++) {
        TaskFixture.task(organization, active, ownerId, status, null);
      }
      amount++;
    }
    TaskFixture.task(organization, active, ownerId, TaskStatus.TODO, past);

    HttpResponse<String> answer = owner.get(summary(organization, "?today=" + DAY));

    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    assertThat(JSON.readTree(answer.body()))
        .isEqualTo(
            JSON.readTree(
                """
                {"scope": "ORGANIZATION", "projects": {"active": 1, "archived": 1},
                 "tasks": {"todo": 2, "inProgress": 2, "blocked": 3, "done": 4, "canceled": 5,
                           "overdue": 1},
                 "activeMembers": 2}
                """));
  }

  /** O campo está lá e é {@code null}: um número que falta é distinguido de zero. */
  @Test
  void aViewerGetsItsOwnScopeAndNoNumberOfMembers() throws SQLException {
    ProjectFixture.project(organization, ownerId, "Invisível", Instant.now());

    JsonNode seen = JSON.readTree(viewer.get(summary(organization, "?today=" + DAY)).body());

    assertThat(seen.get("scope").asString()).isEqualTo("ASSIGNED");
    assertThat(seen.get("projects").get("active").asInt()).isZero();
    assertThat(seen.has("activeMembers")).isTrue();
    assertThat(seen.get("activeMembers").isNull()).isTrue();
  }

  /** Sem um dia, ou com qualquer coisa que não seja um, nada é contado com base num palpite. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "?today=",
        "?today=ontem",
        "?today=2026-02-30",
        "?today=2026-12-28T10:00:00Z",
        "?today=%2B1000000-01-01"
      })
  void theDayIsRequiredAndStrict(String query) {
    HttpResponse<String> answer = owner.get(summary(organization, query));

    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(400);
    JsonNode problem = JSON.readTree(answer.body());
    assertThat(problem.get("code").asString()).isEqualTo("request.invalid_parameter");
    assertThat(problem.get("details").get(0).get("field").asString()).isEqualTo("today");
    assertThat(answer.body()).doesNotContain("ontem").doesNotContain("1000000");
  }

  /**
   * Uma organização em que a pessoa não está não existe para ela, com um dia bom ou ruim: a
   * conferência do parâmetro nunca responde antes da conferência da membership.
   */
  @ParameterizedTest
  @ValueSource(strings = {"?today=" + DAY, "?today=ontem", ""})
  void anOutsiderLearnsNothing(String query) {
    HttpResponse<String> answer = owner.get(summary(foreign, query));

    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(404);
    assertThat(JSON.readTree(answer.body()).get("code").asString()).isEqualTo("tenant.not_found");
  }

  private static String summary(TenantId tenant, String query) {
    return OrganizationSummaryAPI.SUMMARY_PATH.replace("{tenantId}", tenant.toString()) + query;
  }

  private BrowserSession signedIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(browser.signIn(identityProvider, label + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    return browser;
  }

  private static IdentityId identity(BrowserSession browser) {
    return new IdentityId(
        UUID.fromString(
            JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                .get("identityId")
                .asString()));
  }
}
