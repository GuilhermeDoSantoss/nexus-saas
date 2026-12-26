package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.activeProjects;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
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
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Project creation over real HTTP (PRJ-01, ENT-02): the browser login, the session cookie, the CSRF
 * token, the tenant resolver, the permission matrix, the quota and the stored rows behind each
 * answer. Every assertion about the outcome reads the tables back as the superuser.
 *
 * <p>Organization A is on FREE with one member of each role; organization B belongs to someone
 * else; organization S is suspended and Guilherme is OWNER of it.
 */
@IntegrationTest
class ProjectCreationHttpIntegrationTest {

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
  private TenantId suspended;

  ProjectCreationHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Agência A");
    b = quota.organizationOnFree("Agência B");
    suspended = quota.organizationOnFree("Suspensa");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(a, signIn("clara"), MembershipRole.ADMIN);
    scenario.grant(a, signIn("marcos"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("mirela"), MembershipRole.MEMBER);
    scenario.grant(a, signIn("vitor"), MembershipRole.VIEWER);
    scenario.grant(b, signIn("estranho"), MembershipRole.OWNER);
    scenario.grant(suspended, people.get("guilherme"), MembershipRole.OWNER);
    TenantAccessScenario.suspend(suspended);
  }

  /**
   * Scenarios 1, 16 to 18: 201 with the project, a Location naming it, a strong ETag of version 0,
   * and the row, the counter and the event stored. The identifier is the server's.
   */
  @Test
  void theOwnerCreatesAProjectAndGetsItsAddressAndVersion() throws SQLException {
    HttpResponse<String> response =
        create(
            "guilherme", a, "{\"name\":\"  Site  institucional \",\"description\":\"Novo site\"}");

    assertThat(response.statusCode()).isEqualTo(201);
    JsonNode body = JSON.readTree(response.body());
    String id = body.get("id").asString();
    assertThat(UUID.fromString(id).version()).isEqualTo(4);
    assertThat(body.get("name").asString()).isEqualTo("Site institucional");
    assertThat(body.get("description").asString()).isEqualTo("Novo site");
    assertThat(body.get("status").asString()).isEqualTo("ACTIVE");
    assertThat(body.has("createdAt")).isTrue();
    assertThat(response.headers().firstValue("Location"))
        .contains("/app/api/v1/organizations/" + a + "/projects/" + id);
    assertThat(response.headers().firstValue("ETag")).contains("\"0\"");
    assertThat(stored(id)).isEqualTo("ACTIVE 0 " + people.get("guilherme"));
    assertThat(counter(a)).isEqualTo(1);
  }

  /** Scenarios 2 to 5: ADMIN and MANAGER create; MEMBER and VIEWER get 403 and change nothing. */
  @Test
  void theMatrixDecidesWhoCreates() throws SQLException {
    assertThat(create("clara", a, "{\"name\":\"Do ADMIN\"}").statusCode()).isEqualTo(201);
    assertThat(create("marcos", a, "{\"name\":\"Do MANAGER\"}").statusCode()).isEqualTo(201);
    for (String refused : new String[] {"mirela", "vitor"}) {
      assertProblem(
          create(refused, a, "{\"name\":\"Recusado\"}"), 403, "authorization.permission_denied");
    }
    assertThat(counter(a)).isEqualTo(2);
    assertThat(activeProjects(a)).isEqualTo(2);
  }

  /**
   * Scenarios 6 to 8: without a session, without the CSRF token, or with a forged one. For an
   * unsafe method the CSRF check runs before authentication: an anonymous POST without a token is
   * 403, and with a token it obtained without signing in it is 401. Both create nothing.
   */
  @Test
  void sessionAndCsrfAreRequired() throws SQLException {
    BrowserSession anonymous = new BrowserSession(port);
    assertProblem(
        anonymous.send("POST", path(a), jsonHeaders(), "{\"name\":\"Anônimo\"}"),
        403,
        "auth.csrf_rejected");
    anonymous.get(BrowserSession.SESSION_PATH);
    Map<String, String> anonymousToken = jsonHeaders();
    anonymousToken.put(
        BrowserSession.CSRF_HEADER, anonymous.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    assertProblem(
        anonymous.send("POST", path(a), anonymousToken, "{\"name\":\"Anônimo\"}"),
        401,
        "auth.authentication_required");
    assertProblem(
        browsers.get("guilherme").send("POST", path(a), jsonHeaders(), "{\"name\":\"Sem CSRF\"}"),
        403,
        "auth.csrf_rejected");
    Map<String, String> forged = jsonHeaders();
    forged.put(BrowserSession.CSRF_HEADER, UUID.randomUUID().toString());
    assertProblem(
        browsers.get("guilherme").send("POST", path(a), forged, "{\"name\":\"CSRF falso\"}"),
        403,
        "auth.csrf_rejected");
    assertThat(counter(a)).isZero();
  }

  /**
   * Scenarios 9 to 11 and 14: an organization that does not exist, someone else's, a suspended one,
   * and one whose membership was revoked. The organization is the route's, never chosen elsewhere.
   */
  @Test
  void theOrganizationIsTheRoutesAndMustBeOpenToTheCaller() throws SQLException {
    assertProblem(
        create("guilherme", new TenantId(UUID.randomUUID()), "{\"name\":\"X\"}"),
        404,
        "tenant.not_found");
    assertProblem(create("guilherme", b, "{\"name\":\"Em B\"}"), 404, "tenant.not_found");
    assertProblem(create("guilherme", suspended, "{\"name\":\"X\"}"), 403, "tenant.suspended");
    TenantAccessScenario.revoke(a, people.get("marcos"));
    assertProblem(create("marcos", a, "{\"name\":\"Revogado\"}"), 404, "tenant.not_found");
    assertThat(counter(a)).isZero();
    assertThat(counter(b)).isZero();
  }

  /**
   * Scenarios 12, 13 and 15: invalid input is refused; fields the client may not set are ignored.
   */
  @Test
  void inputIsValidatedAndServerFieldsCannotBeChosen() throws SQLException {
    assertProblem(create("guilherme", a, "{\"name\":\"   \"}"), 400, "project.invalid_name");
    assertProblem(create("guilherme", a, "{}"), 400, "request.validation_failed");
    assertProblem(
        create("guilherme", a, "{\"name\":\"Ok\",\"description\":\"tab\\tno texto\"}"),
        400,
        "project.invalid_description");
    assertThat(counter(a)).isZero();

    HttpResponse<String> response =
        create(
            "guilherme",
            a,
            "{\"name\":\"Campos extras\",\"tenantId\":\""
                + b
                + "\",\"id\":\""
                + UUID.randomUUID()
                + "\",\"status\":\"ARCHIVED\",\"version\":7,\"createdBy\":\""
                + people.get("estranho")
                + "\",\"activeProjectLimit\":999}");
    assertThat(response.statusCode()).isEqualTo(201);
    String id = JSON.readTree(response.body()).get("id").asString();
    assertThat(stored(id)).isEqualTo("ACTIVE 0 " + people.get("guilherme"));
    assertThat(counter(a)).isEqualTo(1);
    assertThat(counter(b)).isZero();
  }

  /**
   * Scenario 20: at the FREE limit the answer is 409 entitlements.quota_exceeded, a problem
   * document with a correlation identifier and no plan or price, and nothing is created.
   */
  @Test
  void atTheLimitTheAnswerIsAQuotaConflictAndNothingIsCreated() throws SQLException {
    ProjectQuotaScenario.occupy(a, people.get("guilherme"), 5);

    HttpResponse<String> response = create("clara", a, "{\"name\":\"Sexto\"}");

    ProblemDocument problem = assertProblem(response, 409, "entitlements.quota_exceeded");
    assertThat(problem.rawBody()).contains("\"correlationId\"").doesNotContain("FREE", "PRO");
    assertThat(counter(a)).isEqualTo(5);
    assertThat(activeProjects(a)).isEqualTo(5);
  }

  /**
   * Scenario 24: an integration token creates nothing, neither on the browser route nor on the
   * integration API, which reads projects and writes none ({@code API-07}).
   */
  @Test
  void anIntegrationTokenCreatesNothing() throws Exception {
    String token = identityProvider.tokenWithScope("projects:read");
    for (String route : new String[] {path(a), "/api/v1/organizations/" + a + "/projects"}) {
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + route))
                      .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Máquina\"}"))
                      .header("Content-Type", "application/json")
                      .header("Authorization", "Bearer " + token)
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).as(route).isBetween(400, 499);
    }
    assertThat(counter(a)).isZero();
    assertThat(activeProjects(a)).isZero();
  }

  // ------------------------------------------------------------------------------ helpers

  private HttpResponse<String> create(String person, TenantId tenant, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = jsonHeaders();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    return browser.send("POST", path(tenant), headers, body);
  }

  private static Map<String, String> jsonHeaders() {
    Map<String, String> headers = new HashMap<>();
    headers.put("Content-Type", "application/json");
    return headers;
  }

  private static String path(TenantId tenant) {
    return "/app/api/v1/organizations/" + tenant + "/projects";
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

  private static ProblemDocument assertProblem(
      HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("projects_");
    return problem;
  }

  private static String stored(String projectId) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select status || ' ' || version || ' ' || created_by from public.projects"
                    + " where id = ?")) {
      statement.setObject(1, UUID.fromString(projectId));
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).isTrue();
        return rows.getString(1);
      }
    }
  }
}
