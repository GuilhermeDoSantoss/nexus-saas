package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRoute;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationScope;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Integration requests resolved through service principal links ({@code IAM-05}), end to end:
 * bearer token validated by the resource server, scope required by the route catalog, organization
 * of the route resolved against the link in PostgreSQL, problem details on refusal.
 *
 * <p>The route is a fixture declared only in this test, as in {@code
 * IntegrationScopeAuthorizationIntegrationTest}: it echoes the organization it was given, so each
 * test sees exactly which organization a request reached, independently of the production reads of
 * {@code API-07} ({@code IntegrationProjectApiHttpIntegrationTest}).
 */
@IntegrationTest
@Import(IntegrationAccessHttpIntegrationTest.FixtureRoutes.class)
class IntegrationAccessHttpIntegrationTest {

  private static final String ROUTE = "/api/v1/fixtures/organizations/{tenantId}/projects";

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId a;
  private TenantId b;
  private String subject;

  IntegrationAccessHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /** The fixture operation, its declaration in the catalog, and its handler. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixtureRoutes {

    @Bean
    @Primary
    IntegrationRouteCatalog fixtureCatalog() {
      return new IntegrationRouteCatalog(
          List.of(new IntegrationRoute(HttpMethod.GET, ROUTE, IntegrationScope.PROJECTS_READ)));
    }

    @Bean
    FixtureController fixtureController() {
      return new FixtureController();
    }
  }

  @RestController
  static class FixtureController {

    @GetMapping(ROUTE)
    String projects(IntegrationAccess access) {
      return access.tenantId().toString();
    }
  }

  @BeforeEach
  void twoOrganizationsAndAClientLinkedToA() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Integra HTTP A");
    b = scenario.organization("Integra HTTP B");
    subject = "service-account-" + UUID.randomUUID();
    ServicePrincipalLinkRunbook.run("link", link(a));
  }

  @Test
  void aLinkedClientReachesItsOrganization() {
    HttpResponse<String> response = get(a, token("projects:read", Map.of()));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo(a.toString());
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * Another organization, named by the route, is not found; the same as one that does not exist.
   */
  @Test
  void aLinkedClientCannotReachAnotherOrganization() {
    String token = token("projects:read", Map.of());

    assertProblem(get(b, token), 404, "tenant.not_found");
    assertProblem(get(new TenantId(UUID.randomUUID()), token), 404, "tenant.not_found");
  }

  /** The acceptance criterion: a tenant claim in the token carries no weight without a link. */
  @Test
  void aTokenWithoutALinkIsRefusedEvenWithATenantClaim() {
    String unlinked =
        identityProvider.tokenForServicePrincipal(
            "service-account-" + UUID.randomUUID(),
            "projects:read",
            Map.of(
                "tenant_id",
                a.toString(),
                "organization_id",
                a.toString(),
                "tenant",
                a.toString()));
    String linkedButClaimsB = token("projects:read", Map.of("tenant_id", b.toString()));
    // Linked to A, asking for B while claiming A: if the claim counted, B's request would reach A.
    String linkedAndClaimsA = token("projects:read", Map.of("tenant_id", a.toString()));

    assertProblem(get(a, unlinked), 404, "tenant.not_found");
    assertProblem(get(b, linkedButClaimsB), 404, "tenant.not_found");
    assertProblem(get(b, linkedAndClaimsA), 404, "tenant.not_found");
  }

  @Test
  void aRevokedLinkStopsOnTheNextRequestAndARelinkRestoresIt() throws SQLException {
    String token = token("projects:read", Map.of());

    ServicePrincipalLinkRunbook.run("revoke", link(a));
    assertProblem(get(a, token), 404, "tenant.not_found");

    ServicePrincipalLinkRunbook.run("relink", link(a));
    assertThat(get(a, token).statusCode()).isEqualTo(200);
  }

  @Test
  void aSuspendedOrganizationAnswersSuspended() throws SQLException {
    TenantAccessScenario.suspend(a);

    assertProblem(get(a, token("projects:read", Map.of())), 403, "tenant.suspended");
  }

  /** The link says in which organization; the scope still says what. Without it, nothing. */
  @Test
  void theScopeIsStillRequiredBeforeTheOrganizationIsResolved() {
    assertProblem(get(a, token("tasks:read", Map.of())), 403, "auth.access_denied");
  }

  @Test
  void aMalformedOrganizationIdentifierIsRefused() {
    HttpResponse<String> response =
        http.getWithBearerToken(
            ROUTE.replace("{tenantId}", "not-a-uuid"), token("projects:read", Map.of()));

    assertProblem(response, 400, "tenant.invalid_identifier");
  }

  @Test
  void withoutATokenTheRequestIsUnauthenticated() {
    assertThat(http.get(ROUTE.replace("{tenantId}", a.toString())).statusCode()).isEqualTo(401);
  }

  private HttpResponse<String> get(TenantId tenant, String token) {
    return http.getWithBearerToken(ROUTE.replace("{tenantId}", tenant.toString()), token);
  }

  private String token(String scope, Map<String, Object> extraClaims) {
    return identityProvider.tokenForServicePrincipal(subject, scope, extraClaims);
  }

  private Map<String, Object> link(TenantId tenant) {
    return Map.of(
        "tenant_id", tenant.value(), "issuer", TestIdentityProvider.ISSUER, "subject", subject);
  }

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody())
        .doesNotContainIgnoringCase("sql")
        .doesNotContain("service_principal");
  }
}
