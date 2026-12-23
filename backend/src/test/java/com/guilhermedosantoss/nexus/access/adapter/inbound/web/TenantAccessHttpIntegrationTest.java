package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRoute;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationScope;
import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tenant resolution end to end over HTTP: real login, real security chains, real database ({@code
 * ISO-06}).
 *
 * <p>Production declares no tenant-scoped route yet; each business capability will bring its own.
 * This test therefore serves a fixture "workspace" route that exists only in its application
 * context: the handler declares a {@link TenantAccess} parameter, like every future tenant-scoped
 * controller, and reads the organization through the production repository inside the tenant
 * transaction, so the answer comes from rows that Row-Level Security let through.
 *
 * <p>People sign in through the browser login of the BFF ({@code IAM-02}); their memberships are
 * then written through the production repositories. Scenario: person 1 is OWNER of A, MEMBER of B,
 * revoked ADMIN of C, without membership in D and MEMBER of a suspended organization; person 2 is
 * OWNER of B; person 3 has no membership.
 *
 * <p>Besides the outcomes of resolution, it proves what the edge adds: the organization comes only
 * from the route, the refusals are problem documents that reveal nothing, a browser session is not
 * an integration credential and an integration token is not linked to any organization, and a
 * database outage is a {@code 503}, never an access decision.
 */
@IntegrationTest
@Import(TenantAccessHttpIntegrationTest.Fixture.class)
class TenantAccessHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String BROWSER_WORKSPACE = "/app/api/v1/fixtures/organizations/%s/workspace";
  private static final String INTEGRATION_WORKSPACE = "/api/v1/fixtures/organizations/%s/workspace";
  private static final String ROUTE_WITHOUT_TENANT = "/app/api/v1/fixtures/workspace";

  /** Switch of the simulated outage; reset after every test. */
  private static final AtomicBoolean DATABASE_DOWN = new AtomicBoolean();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private TenantId organizationD;
  private TenantId suspendedOrganization;
  private BrowserSession person1;
  private BrowserSession person2;
  private BrowserSession person3;
  private IdentityId identity1;
  private IdentityId identity2;

  TenantAccessHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /**
   * The fixture route and two test doubles. The integration catalog declares the fixture route with
   * a read scope, so a token that holds it gets past the scope check and reaches the resolver. The
   * membership use case is the production one, wrapped so a test can simulate an unreachable
   * database with the exception the JDBC layer raises in that case.
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class Fixture {

    @Bean
    WorkspaceFixtureController workspaceFixtureController(
        OrganizationRepository organizations, TenantTransactionRunner transactions) {
      return new WorkspaceFixtureController(organizations, transactions);
    }

    @Bean
    @Primary
    IntegrationRouteCatalog fixtureCatalog() {
      return new IntegrationRouteCatalog(
          List.of(
              new IntegrationRoute(
                  HttpMethod.GET,
                  "/api/v1/fixtures/organizations/{tenantId}/workspace",
                  IntegrationScope.PROJECTS_READ)));
    }

    @Bean
    @Primary
    FindActiveMembershipUseCase switchableMembershipLookup(ActiveMembershipLookup lookup) {
      FindActiveMembershipUseCase production = new DefaultFindActiveMembershipUseCase(lookup);
      return query -> {
        if (DATABASE_DOWN.get()) {
          throw new CannotGetJdbcConnectionException(
              "Simulated: database unreachable", new java.sql.SQLException("connection refused"));
        }
        return production.execute(query);
      };
    }
  }

  /** A tenant-scoped handler as future capabilities will write them. */
  @RestController
  static class WorkspaceFixtureController {

    private final OrganizationRepository organizations;
    private final TenantTransactionRunner transactions;

    WorkspaceFixtureController(
        OrganizationRepository organizations, TenantTransactionRunner transactions) {
      this.organizations = organizations;
      this.transactions = transactions;
    }

    @GetMapping({
      "/app/api/v1/fixtures/organizations/{tenantId}/workspace",
      "/api/v1/fixtures/organizations/{tenantId}/workspace"
    })
    Map<String, String> workspace(TenantAccess access) {
      TenantId tenant = access.context().tenantId();
      Optional<Organization> organization =
          transactions.read(access.context(), () -> organizations.findById(tenant));
      return Map.of(
          "tenantId", tenant.toString(),
          "identityId", access.context().identityId().toString(),
          "role", access.role().name(),
          "organizationName", organization.orElseThrow().name().value());
    }

    @PostMapping("/app/api/v1/fixtures/organizations/{tenantId}/workspace")
    ResponseEntity<Void> touch(TenantAccess access) {
      return ResponseEntity.noContent().build();
    }

    /** A handler that wrongly asks for a tenant on a route without one. */
    @GetMapping("/app/api/v1/fixtures/workspace")
    Map<String, String> misconfigured(TenantAccess access) {
      return Map.of("unreachable", "true");
    }
  }

  @BeforeEach
  void signInAndBuildTheScenario() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = scenario.organization("Organização A");
    organizationB = scenario.organization("Organização B");
    organizationC = scenario.organization("Organização C");
    organizationD = scenario.organization("Organização D");
    suspendedOrganization = scenario.organization("Organização suspensa");

    person1 = new BrowserSession(port);
    person2 = new BrowserSession(port);
    person3 = new BrowserSession(port);
    identity1 = signIn(person1, "person-1");
    identity2 = signIn(person2, "person-2");
    signIn(person3, "person-3");

    scenario.grant(organizationA, identity1, MembershipRole.OWNER);
    scenario.grant(organizationB, identity1, MembershipRole.MEMBER);
    scenario.grant(organizationC, identity1, MembershipRole.ADMIN);
    TenantAccessScenario.revoke(organizationC, identity1);
    scenario.grant(suspendedOrganization, identity1, MembershipRole.MEMBER);
    TenantAccessScenario.suspend(suspendedOrganization);
    scenario.grant(organizationB, identity2, MembershipRole.OWNER);
  }

  @AfterEach
  void restoreTheDatabase() {
    DATABASE_DOWN.set(false);
  }

  // ------------------------------------------------------------------ legitimate access

  /** The answer is built from the organization row that Row-Level Security let through. */
  @Test
  void eachMemberReachesItsOrganizationWithItsOwnRole() {
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
    assertWorkspace(person1, organizationB, identity1, "MEMBER", "Organização B");
    assertWorkspace(person2, organizationB, identity2, "OWNER", "Organização B");
  }

  /** Switching organizations in one session re-resolves each time and reuses nothing. */
  @Test
  void switchingFromAToBAndBackInOneSessionResolvesEachOrganizationAgain() {
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
    assertWorkspace(person1, organizationB, identity1, "MEMBER", "Organização B");
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
  }

  // ------------------------------------------------------------------ refusals

  /** Revoked, absent, foreign, nonexistent and membership-less all look exactly the same. */
  @Test
  void everyMissingLinkIsTheSameNotFoundAndRevealsNothing() {
    List<HttpResponse<String>> refusals =
        List.of(
            person1.get(workspace(organizationC)),
            person1.get(workspace(organizationD)),
            person2.get(workspace(organizationA)),
            person1.get(workspace(new TenantId(UUID.randomUUID()))),
            person3.get(workspace(organizationA)));

    List<ProblemDocument> problems = refusals.stream().map(ProblemDocument::of).toList();
    assertThat(problems)
        .allSatisfy(problem -> {
          assertThat(problem.status()).isEqualTo(404);
          assertThat(problem.code()).isEqualTo("tenant.not_found");
          assertThat(problem.detail()).isEqualTo("The organization was not found.");
          assertThat(problem.type()).isEqualTo("/problems/not-found");
        });
    assertThat(refusals)
        .allSatisfy(response ->
            assertThat(response.body())
                .doesNotContain("OWNER", "ADMIN", "MEMBER", "Organização", "person-"));
    assertThat(person2.get(workspace(organizationB)).statusCode()).isEqualTo(200);
  }

  @Test
  void aRevocationIsHonouredByTheNextRequestOfTheSameSession() throws SQLException {
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");

    TenantAccessScenario.revoke(organizationA, identity1);

    assertThat(ProblemDocument.of(person1.get(workspace(organizationA))).code())
        .isEqualTo("tenant.not_found");
    assertWorkspace(person1, organizationB, identity1, "MEMBER", "Organização B");
  }

  @Test
  void anActiveMemberOfASuspendedOrganizationIsToldItIsSuspendedAndNobodyElseIs() {
    ProblemDocument member = ProblemDocument.of(person1.get(workspace(suspendedOrganization)));
    assertThat(member.status()).isEqualTo(403);
    assertThat(member.code()).isEqualTo("tenant.suspended");

    ProblemDocument stranger = ProblemDocument.of(person2.get(workspace(suspendedOrganization)));
    assertThat(stranger.status()).isEqualTo(404);
    assertThat(stranger.code()).isEqualTo("tenant.not_found");
  }

  // ------------------------------------------------------------------ manipulated input

  /** A tenant named in a header, a query parameter or both never replaces the route's tenant. */
  @Test
  void headersAndQueryParametersCannotRedirectTheRequestToAnotherOrganization() {
    Map<String, String> pointingAtA = Map.of("X-Tenant-ID", organizationA.toString());

    HttpResponse<String> deniedDespiteHeader =
        person2.send("GET", workspace(organizationA) + "?tenantId=" + organizationB, pointingAtA);
    assertThat(ProblemDocument.of(deniedDespiteHeader).code()).isEqualTo("tenant.not_found");

    HttpResponse<String> routeWins =
        person2.send("GET", workspace(organizationB) + "?tenantId=" + organizationA, pointingAtA);
    assertThat(routeWins.statusCode()).isEqualTo(200);
    assertThat(json(routeWins).get("tenantId").asString()).isEqualTo(organizationB.toString());
  }

  @Test
  void aMalformedOrganizationIdentifierIsABadRequestThatEchoesNothing() {
    for (String malformed : List.of("1-1-1-1-1", "not-a-tenant", "%27%20or%201%3D1")) {
      HttpResponse<String> response = person1.get(String.format(BROWSER_WORKSPACE, malformed));

      ProblemDocument problem = ProblemDocument.of(response);
      assertThat(problem.status()).isEqualTo(400);
      assertThat(problem.code()).isEqualTo("tenant.invalid_identifier");
    }
  }

  // ------------------------------------------------------------------ surfaces

  @Test
  void withoutASessionTheAnswerIsUnauthenticated() {
    HttpResponse<String> response = new HttpProbe(port).get(workspace(organizationA));

    assertThat(ProblemDocument.of(response).status()).isEqualTo(401);
  }

  /** CSRF protection of the BFF still applies before any tenant is resolved. */
  @Test
  void aBrowserMutationNeedsTheCsrfTokenAndThenTheMembership() {
    assertThat(person1.send("POST", workspace(organizationA), Map.of()).statusCode())
        .as("no CSRF token")
        .isEqualTo(403);
    assertThat(person1.postWithCsrfToken(workspace(organizationA)).statusCode()).isEqualTo(204);
    assertThat(ProblemDocument.of(person2.postWithCsrfToken(workspace(organizationA))).code())
        .isEqualTo("tenant.not_found");
  }

  /**
   * An integration token with the right scope reaches a route for people and is refused there: a
   * service principal never has a role, linked or not ({@code IAM-05}). The refusal is the same for
   * any organization, real or not.
   */
  @Test
  void anIntegrationTokenWithTheRightScopeIsNotLinkedToAnyOrganization() {
    String token = identityProvider.tokenWithScope("projects:read");

    for (TenantId tenant : List.of(organizationA, new TenantId(UUID.randomUUID()))) {
      ProblemDocument problem =
          ProblemDocument.of(
              new HttpProbe(port)
                  .getWithBearerToken(String.format(INTEGRATION_WORKSPACE, tenant), token));
      assertThat(problem.status()).isEqualTo(403);
      assertThat(problem.code()).isEqualTo("tenant.service_principal_not_linked");
    }
  }

  @Test
  void anIntegrationTokenWithoutTheScopeIsStoppedByTheScopeCheckFirst() {
    HttpResponse<String> response =
        new HttpProbe(port)
            .getWithBearerToken(
                String.format(INTEGRATION_WORKSPACE, organizationA), identityProvider.validToken());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValueSatisfying(challenge -> assertThat(challenge).contains("insufficient_scope"));
  }

  /** Each credential works only on its own surface. */
  @Test
  void aSessionCookieIsNotAnIntegrationCredentialAndATokenIsNotABrowserSession() {
    HttpResponse<String> cookieOnIntegrationApi =
        person1.get(String.format(INTEGRATION_WORKSPACE, organizationA));
    assertThat(cookieOnIntegrationApi.statusCode()).isEqualTo(401);

    HttpResponse<String> tokenOnBrowserApi =
        new HttpProbe(port)
            .getWithBearerToken(
                workspace(organizationA), identityProvider.tokenWithScope("projects:read"));
    assertThat(tokenOnBrowserApi.statusCode()).isEqualTo(401);
  }

  // ------------------------------------------------------------------ failures

  /** An outage is a 503 for everybody, then the next request after recovery succeeds. */
  @Test
  void anUnreachableDatabaseIsServiceUnavailableNeverAnAccessDecision() {
    DATABASE_DOWN.set(true);

    for (BrowserSession person : List.of(person1, person2, person3)) {
      ProblemDocument problem = ProblemDocument.of(person.get(workspace(organizationA)));
      assertThat(problem.status()).isEqualTo(503);
      assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    }

    DATABASE_DOWN.set(false);
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
  }

  /** A handler that asks for a tenant on a route without one is a defect: 500, nothing granted. */
  @Test
  void aRouteWithoutTheTenantVariableFailsAsAnInternalError() {
    ProblemDocument problem = ProblemDocument.of(person1.get(ROUTE_WITHOUT_TENANT));

    assertThat(problem.status()).isEqualTo(500);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
  }

  // ------------------------------------------------------------------ concurrency

  /**
   * Three sessions released together, repeatedly, each asking for its own organization while one
   * also asks for one it does not belong to. Every answer is the requester's own.
   */
  @Test
  void concurrentRequestsOfDifferentPeopleAndOrganizationsStayApart() throws Exception {
    record Call(BrowserSession person, TenantId tenant, int expectedStatus, String expectedRole) {}
    List<Call> calls =
        List.of(
            new Call(person1, organizationA, 200, "OWNER"),
            new Call(person1, organizationB, 200, "MEMBER"),
            new Call(person2, organizationB, 200, "OWNER"),
            new Call(person2, organizationA, 404, null));
    int rounds = 10;
    CyclicBarrier start = new CyclicBarrier(calls.size());
    ExecutorService workers = Executors.newFixedThreadPool(calls.size());
    try {
      List<Future<List<String>>> futures = new ArrayList<>();
      for (Call call : calls) {
        futures.add(
            workers.submit(() -> {
              List<String> problems = new ArrayList<>();
              for (int round = 0; round < rounds; round++) {
                start.await(10, TimeUnit.SECONDS);
                HttpResponse<String> response = call.person().get(workspace(call.tenant()));
                if (response.statusCode() != call.expectedStatus()) {
                  problems.add(call + " answered " + response.statusCode());
                } else if (call.expectedRole() != null) {
                  JsonNode body = json(response);
                  if (!body.get("tenantId").asString().equals(call.tenant().toString())
                      || !body.get("role").asString().equals(call.expectedRole())) {
                    problems.add(call + " answered " + body);
                  }
                }
              }
              return problems;
            }));
      }
      for (Future<List<String>> future : futures) {
        assertThat(future.get(120, TimeUnit.SECONDS)).isEmpty();
      }
    } finally {
      workers.shutdownNow();
    }
  }

  // ------------------------------------------------------------------ helpers

  private void assertWorkspace(
      BrowserSession person,
      TenantId tenant,
      IdentityId identity,
      String role,
      String organizationLabel) {
    HttpResponse<String> response = person.get(workspace(tenant));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode body = json(response);
    assertThat(body.get("tenantId").asString()).isEqualTo(tenant.toString());
    assertThat(body.get("identityId").asString()).isEqualTo(identity.toString());
    assertThat(body.get("role").asString()).isEqualTo(role);
    assertThat(body.get("organizationName").asString()).isEqualTo(organizationLabel + " " + tenant);
  }

  private IdentityId signIn(BrowserSession browser, String label) {
    HttpResponse<String> callback =
        browser.signIn(identityProvider, label + "-" + UUID.randomUUID());
    assertThat(callback.statusCode()).isEqualTo(302);
    return new IdentityId(
        UUID.fromString(
            json(browser.get(BrowserSession.SESSION_PATH)).get("identityId").asString()));
  }

  private static String workspace(TenantId tenant) {
    return String.format(BROWSER_WORKSPACE, tenant);
  }

  private static JsonNode json(HttpResponse<String> response) {
    return JSON.readTree(response.body());
  }
}
