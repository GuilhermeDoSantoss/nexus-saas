package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;

/**
 * Verifies the deny-by-default HTTP baseline through real requests.
 *
 * <p>No business endpoint exists yet, so an authenticated request to the integration API is
 * expected to reach the dispatcher and be answered with 404. What matters here is the difference
 * between 401 (the caller was not accepted) and 404 (the caller was accepted, the route does not
 * exist): it proves that token validation, not the absence of a handler, is what rejects a caller.
 */
@IntegrationTest
class HttpSecurityIntegrationTest {

  private static final String INTEGRATION_API_ROUTE = "/api/v1/route-that-does-not-exist";

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  HttpSecurityIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /**
   * Deny-by-default proof. The list mixes routes that will exist later (payment notifications, API
   * documentation, an operator console) with the container error path and with a file name of the
   * built interface, which is not an address of the page catalog. None has a filter chain of its
   * own, so every one must end in the catch-all chain. The browser routes ({@code /app/**}) have
   * their own chain and their own proofs in {@code BrowserLoginIntegrationTest}; the pages of the
   * interface, the only public addresses besides the probes, have theirs in {@code
   * StaticPageDeliveryIntegrationTest}. A 404 here would mean the request reached the dispatcher,
   * i.e. that routes can be probed without authentication.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/index.html",
        "/console/api/v1/organizations",
        "/webhooks/payments/pagbank",
        "/error",
        "/v3/api-docs"
      })
  void routesWithoutAnExplicitRuleAreDeniedToAnonymousCallers(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  /**
   * The management chain denies everything except the three probes, so the answer does not depend
   * on which actuator endpoints happen to be exposed: {@code /actuator/health/db} belongs to the
   * exposed health endpoint and is still refused.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/actuator",
        "/actuator/env",
        "/actuator/beans",
        "/actuator/configprops",
        "/actuator/heapdump",
        "/actuator/metrics",
        "/actuator/prometheus",
        "/actuator/health/db"
      })
  void operationalEndpointsOtherThanTheProbesAreDenied(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
  }

  /**
   * Guards the reason CSRF protection is off on the stateless chains (see {@code
   * HttpSecurityConfiguration}): with the CSRF filter enabled, each anonymous state-changing
   * request allocated an HTTP session. The request must be refused and leave no state behind.
   * {@code /} is the entry page for {@code GET}; any other method on it is an unknown route.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {"/", "/console/api/v1/organizations", "/actuator/health", "/actuator/env"})
  void anonymousStateChangingRequestIsDeniedWithoutCreatingServerSideState(String path) {
    HttpResponse<String> response = http.post(path, "{}");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    // A session created for an anonymous request would let anyone exhaust server memory.
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  @Test
  void integrationApiRejectsRequestWithoutToken() {
    HttpResponse<String> response = http.get(INTEGRATION_API_ROUTE);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValueSatisfying(challenge -> assertThat(challenge).startsWith("Bearer"));
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  @Test
  void integrationApiRejectsStateChangingRequestWithoutToken() {
    HttpResponse<String> response = http.post(INTEGRATION_API_ROUTE, "{}");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  /**
   * Positive control of every rejection test below: once the token is accepted, the same route
   * answers 403 (authenticated, but no declared operation), so a 401 elsewhere is caused by token
   * validation and not by authorization.
   */
  @Test
  void integrationApiAcceptsTokenWithValidSignatureIssuerAudienceAndExpiry() {
    HttpResponse<String> response =
        http.getWithBearerToken(INTEGRATION_API_ROUTE, identityProvider.validToken());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.access_denied");
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"insufficient_scope\"");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  /**
   * Only the declared operations exist ({@code API-07}: four reads under {@code
   * /organizations/{tenantId}/projects}); any other path stays denied, even for a token holding
   * every capability, whatever organization or resource the path names.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11/tasks",
        "/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11",
        "/api/v1/projects",
        "/api/v1/tasks"
      })
  void aFullyScopedTokenReachesNoUndeclaredRoute(String path) {
    HttpResponse<String> response =
        http.getWithBearerToken(path, identityProvider.tokenWithScope("projects:read tasks:read"));

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.access_denied");
  }

  /**
   * A declared read with every capability still reaches no organization the client is not linked to
   * ({@code IAM-05}): the scope says what, the link says where.
   */
  @Test
  void aFullyScopedTokenReachesNoOrganizationItIsNotLinkedTo() {
    HttpResponse<String> response =
        http.getWithBearerToken(
            "/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11/projects",
            identityProvider.tokenWithScope("projects:read tasks:read"));

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("tenant.not_found");
  }

  @Test
  void integrationApiRejectsExpiredToken() {
    assertRejected(identityProvider.expiredToken());
  }

  @Test
  void integrationApiRejectsTokenFromAnotherIssuer() {
    assertRejected(identityProvider.tokenFromIssuer("https://attacker.test.invalid/realms/nexus"));
  }

  @Test
  void integrationApiRejectsTokenIssuedForAnotherAudience() {
    assertRejected(identityProvider.tokenForAudience("another-api"));
  }

  @Test
  void integrationApiRejectsTokenSignedByUntrustedKey() {
    assertRejected(identityProvider.tokenSignedByUntrustedKey());
  }

  @Test
  void integrationApiRejectsUnsignedToken() {
    assertRejected(identityProvider.unsignedToken());
  }

  @Test
  void integrationApiRejectsMalformedToken() {
    assertRejected("not-a-jwt");
  }

  /**
   * Every surface that answers JSON carries the security headers of a JSON API (SEC-02), success
   * and refusal alike: one route per filter chain (health probe, integration API, browser API,
   * catch-all). The fifth chain, of the pages, has the policy of documents instead ({@code
   * StaticPageDeliveryIntegrationTest}).
   */
  @ParameterizedTest
  @ValueSource(
      strings = {"/actuator/health", INTEGRATION_API_ROUTE, "/app/api/v1/session", "/index.html"})
  void everySurfaceCarriesTheSecurityHeadersOfAJsonApi(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(cacheControl -> assertThat(cacheControl).contains("no-store"));
    assertThat(response.headers().firstValue("Content-Security-Policy"))
        .hasValue(
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
    assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
    assertThat(response.headers().firstValue("Cross-Origin-Resource-Policy"))
        .hasValue("same-origin");
    // HSTS is written only on a request that arrived over HTTPS; TLS ends before the application.
    assertThat(response.headers().firstValue("Strict-Transport-Security")).isEmpty();
  }

  /**
   * A refused token gets the standard bearer challenge and one fixed error document. The body is
   * the same for every reason of refusal, so it cannot be used to learn which check failed.
   */
  private void assertRejected(String token) {
    HttpResponse<String> response = http.getWithBearerToken(INTEGRATION_API_ROUTE, token);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValueSatisfying(challenge -> assertThat(challenge).startsWith("Bearer"));
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("auth.invalid_token");
    assertThat(problem.detail())
        .isEqualTo("The access token is malformed, expired or not valid for this API.");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }
}
