package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Project participants over real HTTP (PRJ-05): session, CSRF token, the three routes, the cursor,
 * and what an assignment changes in what a member sees.
 */
@IntegrationTest
class ProjectParticipantsHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantAccessScenario scenario;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantId a;
  private TenantId b;
  private ProjectId project;

  ProjectParticipantsHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Equipe HTTP A");
    b = quota.organizationOnFree("Equipe HTTP B");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(a, signIn("marcos"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("mirela"), MembershipRole.MEMBER);
    scenario.grant(a, signIn("vera"), MembershipRole.VIEWER);
    scenario.grant(b, signIn("estranho"), MembershipRole.MEMBER);
    project = ProjectFixture.project(a, people.get("guilherme"), "Portal", Instant.now());
  }

  /**
   * The OWNER assigns the MEMBER ({@code 204}); the MEMBER now reads the project and sees itself in
   * the member list; assigning again is {@code 204}; removing makes the project vanish for it.
   */
  @Test
  void anAssignmentOpensTheProjectAndItsRemovalClosesIt() {
    String members = members(project);
    assertThat(browsers.get("mirela").get(path(project)).statusCode()).isEqualTo(404);

    assertThat(send("guilherme", "PUT", members + "/" + people.get("mirela")).statusCode())
        .isEqualTo(204);
    assertThat(send("guilherme", "PUT", members + "/" + people.get("mirela")).statusCode())
        .isEqualTo(204);

    assertThat(browsers.get("mirela").get(path(project)).statusCode()).isEqualTo(200);
    JsonNode page = JSON.readTree(browsers.get("mirela").get(members).body());
    assertThat(page.get("items").size()).isEqualTo(1);
    assertThat(page.get("items").get(0).get("identityId").asString())
        .isEqualTo(people.get("mirela").toString());
    assertThat(page.get("items").get(0).get("assignedAt").asString()).isNotBlank();
    assertThat(page.get("nextCursor").isNull()).isTrue();

    assertThat(send("guilherme", "DELETE", members + "/" + people.get("mirela")).statusCode())
        .isEqualTo(204);
    assertThat(send("guilherme", "DELETE", members + "/" + people.get("mirela")).statusCode())
        .isEqualTo(204);
    assertThat(browsers.get("mirela").get(path(project)).statusCode()).isEqualTo(404);
  }

  /**
   * Refusals: MEMBER and VIEWER {@code 403}; unassigned MANAGER {@code 404}; no CSRF token {@code
   * 403}; a member of another organization, an unknown or a malformed identity {@code 404
   * project.member_not_found}; an archived project {@code 409}. Nothing is assigned.
   */
  @Test
  void refusalsAssignNobody() throws SQLException {
    String members = members(project);
    String mirela = members + "/" + people.get("mirela");
    ProjectFixture.assign(a, project, people.get("mirela"));
    ProjectFixture.assign(a, project, people.get("vera"));

    assertProblem(
        send("mirela", "PUT", members + "/" + people.get("vera")),
        403,
        "authorization.permission_denied");
    assertProblem(send("vera", "DELETE", mirela), 403, "authorization.permission_denied");
    assertProblem(send("marcos", "PUT", mirela), 404, "project.not_found");
    assertProblem(
        browsers.get("guilherme").send("PUT", members + "/" + people.get("marcos"), Map.of()),
        403,
        "auth.csrf_rejected");
    for (String ineligible :
        List.of(people.get("estranho").toString(), UUID.randomUUID().toString(), "nao-e-uuid")) {
      assertProblem(
          send("guilherme", "PUT", members + "/" + ineligible), 404, "project.member_not_found");
    }
    ProjectFixture.archive(a, project);
    assertProblem(
        send("guilherme", "PUT", members + "/" + people.get("marcos")), 409, "project.archived");
    assertProblem(send("guilherme", "DELETE", mirela), 409, "project.archived");

    JsonNode page = JSON.readTree(browsers.get("guilherme").get(members).body());
    assertThat(page.get("items").size()).isEqualTo(2);
  }

  /**
   * The member list pages with a cursor bound to its project: the next page continues it, and the
   * cursor of one project's list is refused on another's ({@code 400 project.invalid_cursor}).
   */
  @Test
  void theMemberListPagesWithACursorBoundToItsProject() throws SQLException {
    for (String person : List.of("guilherme", "marcos", "mirela")) {
      ProjectFixture.assign(a, project, people.get(person));
    }
    String members = members(project);

    HttpResponse<String> firstResponse = browsers.get("guilherme").get(members + "?limit=2");
    assertThat(firstResponse.statusCode()).as(firstResponse.body()).isEqualTo(200);
    JsonNode first = JSON.readTree(firstResponse.body());
    String cursor = first.get("nextCursor").asString();
    JsonNode second =
        JSON.readTree(browsers.get("guilherme").get(members + "?limit=2&cursor=" + cursor).body());

    assertThat(first.get("items").size()).isEqualTo(2);
    assertThat(second.get("items").size()).isEqualTo(1);
    assertThat(second.get("nextCursor").isNull()).isTrue();

    ProjectId other = ProjectFixture.project(a, people.get("guilherme"), "Outro", Instant.now());
    assertProblem(
        browsers.get("guilherme").get(members(other) + "?cursor=" + cursor),
        400,
        "project.invalid_cursor");
  }

  private HttpResponse<String> send(String person, String method, String path) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    return browser.send(
        method,
        path,
        Map.of(
            BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow()));
  }

  private String path(ProjectId target) {
    return "/app/api/v1/organizations/" + a + "/projects/" + target;
  }

  private String members(ProjectId target) {
    return path(target) + "/members";
  }

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(browser.signIn(identityProvider, label + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    browsers.put(label, browser);
    people.put(label, identity);
    return identity;
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody())
        .doesNotContainIgnoringCase("sql")
        .doesNotContain("project_members");
  }
}
