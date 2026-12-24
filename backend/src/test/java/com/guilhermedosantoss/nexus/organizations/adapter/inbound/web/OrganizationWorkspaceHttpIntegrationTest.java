package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The person's organizations over real HTTP ({@code ORG-03}): the BFF login, the session cookie,
 * the CSRF token, the tenant resolver, the permission matrix, {@code ETag}/{@code If-Match} and the
 * stored rows behind each answer.
 */
@IntegrationTest
class OrganizationWorkspaceHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String LIST = OrganizationAPI.PATH;

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantAccessScenario scenario;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantId a;
  private TenantId b;
  private TenantId c;

  OrganizationWorkspaceHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Guilherme is OWNER of A and MANAGER of B; Clara is ADMIN of A; Vítor is VIEWER of A. */
  @BeforeEach
  void organizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Empresa A");
    b = scenario.organization("Empresa B");
    c = scenario.organization("Empresa C");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(b, people.get("guilherme"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("clara"), MembershipRole.ADMIN);
    scenario.grant(a, signIn("vitor"), MembershipRole.VIEWER);
    scenario.grant(c, signIn("estranho"), MembershipRole.OWNER);
    signIn("novato");
  }

  @Test
  void theListCarriesEachOrganizationWithTheRoleAndNothingAboutOtherPeople() {
    HttpResponse<String> response = browser("guilherme").get(LIST);

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode items = JSON.readTree(response.body()).get("items");
    assertThat(items).hasSize(2);
    Map<String, String> roles = new HashMap<>();
    items.forEach(item -> {
      List<String> fields = new ArrayList<>();
      item.propertyNames().forEach(fields::add);
      assertThat(fields).containsExactlyInAnyOrder("id", "name", "slug", "status", "role");
      roles.put(item.get("id").asString(), item.get("role").asString());
    });
    assertThat(roles).containsEntry(a.toString(), "OWNER").containsEntry(b.toString(), "MANAGER");
    assertThat(response.body())
        .doesNotContain(c.toString())
        .doesNotContain(TestIdentityProvider.ISSUER)
        .doesNotContain("subject");
  }

  /** Scenario 1: before creating or joining an organization the list is empty, not an error. */
  @Test
  void aNewcomerGetsAnEmptyList() {
    HttpResponse<String> response = browser("novato").get(LIST);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(response.body()).get("items")).isEmpty();
  }

  @Test
  void readingAnOrganizationAnswersWithTheRoleAndAnEntityTag() {
    HttpResponse<String> response = browser("vitor").get(organization(a));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("ETag")).contains("\"0.viewer\"");
    JsonNode body = JSON.readTree(response.body());
    assertThat(body.get("id").asString()).isEqualTo(a.toString());
    assertThat(body.get("role").asString()).isEqualTo("VIEWER");
    assertThat(body.get("status").asString()).isEqualTo("ACTIVE");
  }

  /** Scenarios 7 to 9: unknown, foreign or malformed organizations; headers never choose one. */
  @Test
  void unknownForeignOrManipulatedOrganizationsAreNotFound() {
    assertProblem(browser("guilherme").get(organization(c)), 404, "tenant.not_found");
    assertProblem(
        browser("guilherme").get(organization(new TenantId(UUID.randomUUID()))),
        404,
        "tenant.not_found");
    assertProblem(
        browser("guilherme").get(LIST + "/not-a-tenant"), 400, "tenant.invalid_identifier");
    HttpResponse<String> withHeader =
        browser("guilherme").send("GET", organization(b), Map.of("X-Tenant-ID", c.toString()));
    assertThat(withHeader.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(withHeader.body()).get("id").asString()).isEqualTo(b.toString());
  }

  @Test
  void theOwnerRenamesWithTheCurrentTagAndGetsTheNextOne() throws SQLException {
    HttpResponse<String> response =
        patch("guilherme", a, "\"0.owner\"", "{\"name\":\"Empresa A Nova\"}");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("ETag")).contains("\"1.owner\"");
    assertThat(JSON.readTree(response.body()).get("name").asString()).isEqualTo("Empresa A Nova");
    assertThat(stored(a)).isEqualTo("Empresa A Nova 1");
  }

  /** Scenarios 11 to 13 and invalid input: nothing changes in any of these cases. */
  @Test
  void refusalsAndInvalidRequestsChangeNothing() throws SQLException {
    String before = stored(a);

    assertProblem(
        patch("clara", a, "\"0\"", "{\"name\":\"Tomada\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("vitor", a, "\"0\"", "{\"name\":\"Tomada\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("guilherme", b, "\"0\"", "{\"name\":\"Tomada\"}"),
        403,
        "authorization.permission_denied");
    assertProblem(
        patch("guilherme", a, "\"7.owner\"", "{\"name\":\"Tomada\"}"),
        412,
        "organization.version_mismatch");
    assertProblem(
        patch("guilherme", a, "*", "{\"name\":\"Tomada\"}"), 428, "request.precondition_required");
    assertProblem(
        patch("guilherme", a, null, "{\"name\":\"Tomada\"}"), 428, "request.precondition_required");
    assertProblem(
        patch("guilherme", a, "\"0.owner\"", "{\"name\":\"   \"}"),
        400,
        "organization.invalid_name");
    assertProblem(patch("guilherme", a, "\"0.owner\"", "{}"), 400, "request.validation_failed");

    assertThat(stored(a)).isEqualTo(before);
  }

  /**
   * Every form of {@code If-Match} over HTTP ({@code API-04}, RFC 9110 section 13.1.1): absent or
   * {@code *} is {@code 428}; invalid syntax, {@code *} inside a list or a list over the limit is
   * {@code 400}; a list with no tag that can match (weak, another role's, without the role, not a
   * version, an old version) is {@code 412}. Each answer is a problem document with its correlation
   * identifier that does not echo the header, and nothing changes.
   */
  @Test
  void everyFormOfIfMatchThatCannotProceedHasItsAnswerAndChangesNothing() throws Exception {
    String before = stored(a);
    String body = "{\"name\":\"Tomada\"}";

    for (String missing : new String[] {null, "*"}) {
      assertProblem(patch("guilherme", a, missing, body), 428, "request.precondition_required");
    }
    String overLimit = String.join(", ", java.util.Collections.nCopies(17, "\"0.owner\""));
    for (String invalid :
        new String[] {
          "0", "\"0", "W/0", "\"a b\"", "\"0.owner\" \"1.owner\"", "*, \"0.owner\"", overLimit
        }) {
      HttpResponse<String> response = patch("guilherme", a, invalid, body);
      assertProblem(response, 400, "request.invalid_precondition");
      assertThat(response.body()).doesNotContain("a b").doesNotContain("0.owner");
    }
    for (String stale :
        new String[] {
          "W/\"0.owner\"",
          "\"0\"",
          "\"0.admin\"",
          "\"-1.owner\"",
          "\"abc.owner\"",
          "\"1234567890123456789.owner\"",
          "\"9.owner\"",
          "W/\"0.owner\", \"9.owner\", \"0.viewer\""
        }) {
      assertProblem(patch("guilherme", a, stale, body), 412, "organization.version_mismatch");
    }
    assertProblem(
        twoIfMatchLines("guilherme", a, "\"8.owner\"", "\"9.owner\"", body),
        412,
        "organization.version_mismatch");

    assertThat(stored(a)).isEqualTo(before);
  }

  /**
   * RFC 9110 section 13.1.1: a list is true when any listed tag matches. A list holding the current
   * tag among stale ones renames, and so do two header lines, which are the same list (section
   * 5.3). Each confirmed change advances the version by one.
   */
  @Test
  void aListOrRepeatedLinesHoldingTheCurrentTagProceed() throws Exception {
    HttpResponse<String> listed =
        patch(
            "guilherme",
            a,
            "W/\"0.owner\", \"9.owner\", \"0.owner\"",
            "{\"name\":\"Empresa A Lista\"}");
    assertThat(listed.statusCode()).isEqualTo(200);
    assertThat(listed.headers().firstValue("ETag")).contains("\"1.owner\"");

    HttpResponse<String> repeated =
        twoIfMatchLines(
            "guilherme", a, "\"0.owner\"", "\"1.owner\"", "{\"name\":\"Empresa A Linhas\"}");
    assertThat(repeated.statusCode()).isEqualTo(200);
    assertThat(repeated.headers().firstValue("ETag")).contains("\"2.owner\"");
    assertThat(stored(a)).isEqualTo("Empresa A Linhas 2");
  }

  /**
   * RFC 9110 section 13.2.1: a request refused without the precondition is refused the same way
   * with it. An ADMIN or a VIEWER is denied whether {@code If-Match} is absent, a wildcard, invalid
   * or even the current tag of their own representation; a non-member is not found.
   */
  @Test
  void refusalsThatDoNotDependOnThePreconditionComeFirst() throws SQLException {
    String before = stored(a);
    String body = "{\"name\":\"Tomada\"}";

    for (String ifMatch : new String[] {null, "*", "\"0", "\"0.admin\"", "\"9.admin\""}) {
      assertProblem(patch("clara", a, ifMatch, body), 403, "authorization.permission_denied");
    }
    assertProblem(patch("vitor", a, null, body), 403, "authorization.permission_denied");
    assertProblem(patch("estranho", a, null, body), 404, "tenant.not_found");

    assertThat(stored(a)).isEqualTo(before);
  }

  /**
   * RFC 9110 section 8.8.1: the body shows the caller's role, so the strong tag names it. Two
   * members see different tags for the same version, and when Clara becomes OWNER her tag changes
   * with no change of version: the tag she held no longer matches, the new one does.
   */
  @Test
  void theTagChangesWithTheRoleTheBodyShows() throws SQLException {
    assertThat(browser("guilherme").get(organization(a)).headers().firstValue("ETag"))
        .contains("\"0.owner\"");
    assertThat(browser("clara").get(organization(a)).headers().firstValue("ETag"))
        .contains("\"0.admin\"");

    TenantAccessScenario.changeRole(a, people.get("clara"), "OWNER");

    HttpResponse<String> reread = browser("clara").get(organization(a));
    assertThat(reread.headers().firstValue("ETag")).contains("\"0.owner\"");
    assertThat(JSON.readTree(reread.body()).get("role").asString()).isEqualTo("OWNER");
    assertProblem(
        patch("clara", a, "\"0.admin\"", "{\"name\":\"Empresa A Clara\"}"),
        412,
        "organization.version_mismatch");
    assertThat(patch("clara", a, "\"0.owner\"", "{\"name\":\"Empresa A Clara\"}").statusCode())
        .isEqualTo(200);
  }

  /**
   * RFC 6585 section 3: a {@code 428} explains how to resubmit and must not be stored by a cache.
   * The answer is a problem document with the stable code, guidance naming {@code If-Match}, the
   * correlation identifier, and {@code Cache-Control: no-store}; the wildcard gets its own guidance
   * under the same code.
   */
  @Test
  void aPreconditionRequiredAnswerGuidesTheClientAndIsNeverCached() {
    HttpResponse<String> missing = patch("guilherme", a, null, "{\"name\":\"Tomada\"}");
    HttpResponse<String> wildcard = patch("guilherme", a, "*", "{\"name\":\"Tomada\"}");

    for (HttpResponse<String> response : List.of(missing, wildcard)) {
      assertThat(response.statusCode()).isEqualTo(428);
      assertThat(response.headers().firstValue("Content-Type"))
          .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
      assertThat(response.headers().firstValue("Cache-Control"))
          .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
      JsonNode problem = JSON.readTree(response.body());
      assertThat(problem.get("type").asString()).endsWith("/problems/precondition-required");
      assertThat(problem.get("code").asString()).isEqualTo("request.precondition_required");
      assertThat(problem.get("correlationId").asString()).isNotBlank();
      assertThat(problem.get("detail").asString()).contains("If-Match", "ETag");
    }
    assertThat(JSON.readTree(wildcard.body()).get("detail").asString())
        .contains("names no version");
  }

  /** A header larger than the container accepts never reaches the application. */
  @Test
  void anOversizedIfMatchIsRefusedBeforeTheApplication() throws SQLException {
    String before = stored(a);
    String huge = "\"" + "9".repeat(20_000) + ".owner\"";

    HttpResponse<String> response = patch("guilherme", a, huge, "{\"name\":\"Tomada\"}");

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).doesNotContain("99999");
    assertThat(stored(a)).isEqualTo(before);
  }

  /** Extra fields never reach the slug, the status or the identifier. */
  @Test
  void onlyTheNameChangesWhateverTheBodyCarries() throws SQLException {
    String slug = text("select slug from public.tenants where id = ?", a.value());
    HttpResponse<String> response =
        patch(
            "guilherme",
            a,
            "\"0.owner\"",
            "{\"name\":\"Nome\",\"slug\":\"outro\",\"status\":\"SUSPENDED\",\"id\":\""
                + UUID.randomUUID()
                + "\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(text("select slug || ' ' || status from public.tenants where id = ?", a.value()))
        .isEqualTo(slug + " ACTIVE");
  }

  /** Scenarios 16 to 18: no session, no CSRF token, or an integration token: nothing changes. */
  @Test
  void withoutASessionTheTokenOrWithAnIntegrationTokenNothingChanges() throws SQLException {
    String before = stored(a);
    BrowserSession anonymous = new BrowserSession(port);

    assertProblem(anonymous.get(LIST), 401, "auth.authentication_required");
    assertProblem(
        browser("guilherme")
            .send("PATCH", organization(a), Map.of("If-Match", "\"0\""), "{\"name\":\"X\"}"),
        403,
        "auth.csrf_rejected");
    HttpResponse<String> withBearer =
        new HttpProbe(port)
            .getWithBearerToken(LIST, identityProvider.tokenWithScope("projects:read"));
    assertThat(withBearer.statusCode()).isBetween(400, 499);
    assertThat(withBearer.body()).doesNotContain(a.toString());

    assertThat(stored(a)).isEqualTo(before);
  }

  /** Scenario 21: one session, A then B then A: each answer is the organization of its route. */
  @Test
  void oneSessionMovesBetweenOrganizationsByRouteOnly() {
    for (TenantId organization : List.of(a, b, a, b, a)) {
      JsonNode body = JSON.readTree(browser("guilherme").get(organization(organization)).body());
      assertThat(body.get("id").asString()).isEqualTo(organization.toString());
      assertThat(body.get("role").asString())
          .isEqualTo(organization.equals(a) ? "OWNER" : "MANAGER");
    }
  }

  /**
   * Scenario 22: two "tabs" of the same session read A and B at the same time, many times. Each
   * answer belongs to its own route: no state of one request reaches the other.
   */
  @Test
  void twoTabsOfTheSameSessionReadDifferentOrganizationsAtTheSameTime() {
    String cookie =
        BrowserSession.SESSION_COOKIE
            + "="
            + browser("guilherme").cookie(BrowserSession.SESSION_COOKIE).orElseThrow();
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    List<CompletableFuture<Boolean>> checks = new ArrayList<>();
    for (int round = 0; round < 30; round++) {
      TenantId organization = round % 2 == 0 ? a : b;
      HttpRequest request =
          HttpRequest.newBuilder(
                  URI.create("http://localhost:" + port + organization(organization)))
              .header("Cookie", cookie)
              .GET()
              .build();
      checks.add(
          client
              .sendAsync(request, HttpResponse.BodyHandlers.ofString())
              .thenApply(response ->
                  response.statusCode() == 200
                      && JSON.readTree(response.body())
                          .get("id")
                          .asString()
                          .equals(organization.toString())));
    }
    checks.forEach(check -> assertThat(check.join()).isTrue());
  }

  /** Scenario 23: removed between two requests, the session is still valid and A is gone. */
  @Test
  void aRevocationTakesEffectOnTheNextRequest() throws SQLException {
    assertThat(browser("clara").get(organization(a)).statusCode()).isEqualTo(200);

    TenantAccessScenario.revoke(a, people.get("clara"));

    assertProblem(browser("clara").get(organization(a)), 404, "tenant.not_found");
    assertThat(JSON.readTree(browser("clara").get(LIST).body()).get("items")).isEmpty();
    assertThat(browser("clara").get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
  }

  /** Scenario 5: a suspended organization stays in the list and cannot be opened. */
  @Test
  void aSuspendedOrganizationIsListedWithItsStatusAndCannotBeOpened() throws SQLException {
    TenantAccessScenario.suspend(b);

    JsonNode items = JSON.readTree(browser("guilherme").get(LIST).body()).get("items");
    assertThat(items)
        .anySatisfy(item -> {
          assertThat(item.get("id").asString()).isEqualTo(b.toString());
          assertThat(item.get("status").asString()).isEqualTo("SUSPENDED");
        });
    assertProblem(browser("guilherme").get(organization(b)), 403, "tenant.suspended");
  }

  // ------------------------------------------------------------------------------------ helpers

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

  private BrowserSession browser(String label) {
    return browsers.get(label);
  }

  private static String organization(TenantId organization) {
    return OrganizationAPI.ORGANIZATION_PATH.replace("{tenantId}", organization.toString());
  }

  /**
   * A PATCH with two {@code If-Match} header lines. RFC 9110 section 5.3 makes them one list, and
   * the framework joins them with a comma.
   */
  private HttpResponse<String> twoIfMatchLines(
      String person, TenantId organization, String first, String second, String body)
      throws Exception {
    BrowserSession browser = browser(person);
    browser.get(BrowserSession.SESSION_PATH);
    String cookies =
        BrowserSession.SESSION_COOKIE
            + "="
            + browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow()
            + "; "
            + BrowserSession.CSRF_COOKIE
            + "="
            + browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    java.net.http.HttpRequest request =
        java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://127.0.0.1:" + port + organization(organization)))
            .method("PATCH", java.net.http.HttpRequest.BodyPublishers.ofString(body))
            .header("Content-Type", "application/json")
            .header("Cookie", cookies)
            .header(
                BrowserSession.CSRF_HEADER,
                browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow())
            .header("If-Match", first)
            .header("If-Match", second)
            .build();
    try (java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient()) {
      return client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
    }
  }

  private HttpResponse<String> patch(
      String person, TenantId organization, String ifMatch, String body) {
    BrowserSession browser = browser(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = new HashMap<>();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    if (ifMatch != null) {
      headers.put("If-Match", ifMatch);
    }
    return browser.send("PATCH", organization(organization), headers, body);
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("tenants");
  }

  private static String stored(TenantId organization) throws SQLException {
    return text(
        "select name || ' ' || version from public.tenants where id = ?", organization.value());
  }

  private static String text(String sql, Object parameter) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, parameter);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getString(1);
      }
    }
  }
}
