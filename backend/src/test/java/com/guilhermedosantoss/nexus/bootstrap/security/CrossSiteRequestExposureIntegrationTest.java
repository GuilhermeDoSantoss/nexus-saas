package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * Evidence behind disabling CSRF protection on the stateless filter chains (CodeQL alert "Disabled
 * Spring CSRF protection", {@code EXT-07}), and proof that the one chain with a browser session
 * enforces it ({@code IAM-02}).
 *
 * <p>A cross-site request forgery needs a credential the victim's browser attaches on its own: a
 * cookie, cached HTTP Basic or Negotiate credentials, or a client certificate. The forged request
 * can also only use what a page can send without a CORS preflight: a form post or a simple request,
 * never an {@code Authorization} header. These tests send every such ingredient to every chain and
 * show that none of them authenticates anyone, and that no response creates a cookie a later
 * forgery could ride on.
 *
 * <p>The browser chain authenticates with a session cookie, the ingredient a forgery needs, so it
 * requires a CSRF token on every state-changing request; the tests below forge requests against a
 * real signed-in session and show they are refused and leave the session intact.
 *
 * <p>The last test is a tripwire: a chain that authenticates through the browser (form login,
 * OAuth2 login, Basic, remember-me, client certificate) must carry CSRF protection, or the build
 * fails. It was written before the browser chain existed and now also proves that this chain has
 * it.
 */
@IntegrationTest
class CrossSiteRequestExposureIntegrationTest {

  private static final String API_ROUTE = "/api/v1/cross-site-probe";
  private static final String FORM = "application/x-www-form-urlencoded";

  /**
   * Cookies a browser may hold for this host. In the local environment Keycloak runs on the same
   * host on another port, and cookies are not isolated by port, so its session cookies reach the
   * API too.
   */
  private static final String AMBIENT_COOKIES =
      "JSESSIONID=forged-session; SESSION=forged; KEYCLOAK_SESSION=nexus/abc; AUTH_SESSION_ID=xyz";

  private final HttpProbe http;
  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private List<SecurityFilterChain> chains;

  CrossSiteRequestExposureIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
    this.port = port;
  }

  /**
   * One path per stateless chain that guards something: integration API, management, notifications
   * of the payment provider (PAY-05), catch-all. The chain of the pages is left out because it has
   * nothing to authenticate for: it serves the same public document to everyone and accepts no
   * state-changing method ({@code StaticPageDeliveryIntegrationTest}).
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        API_ROUTE,
        "/actuator/health",
        "/webhooks/payments/pagbank",
        "/console/organizations"
      })
  void browserAttachedCredentialsAuthenticateNobody(String path) {
    for (Map<String, String> ambient :
        List.of(
            Map.of("Cookie", AMBIENT_COOKIES),
            Map.of("Authorization", "Basic dXNlcjpwYXNzd29yZA=="),
            Map.of("Authorization", "Negotiate YIIBhwYGKwYBBQUCoIIBezCCAXegDTAL"))) {
      HttpResponse<String> response =
          http.exchange("POST", path, withFormHeaders(ambient), "name=forged");

      assertThat(response.statusCode()).as("%s with %s", path, ambient.keySet()).isEqualTo(401);
      assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
      assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
    }
  }

  /**
   * An HTML form is the only way a page on another site can send a token without a preflight. The
   * token is read from the {@code Authorization} header only, so even a valid token placed in the
   * form body or in the query string authenticates nobody.
   */
  @Test
  void aValidTokenOutsideTheAuthorizationHeaderIsIgnored() {
    String token = identityProvider.validToken();

    HttpResponse<String> inForm =
        http.exchange("POST", API_ROUTE, Map.of("Content-Type", FORM), "access_token=" + token);
    HttpResponse<String> inQuery = http.get(API_ROUTE + "?access_token=" + token);

    assertThat(inForm.statusCode()).isEqualTo(401);
    assertThat(inQuery.statusCode()).isEqualTo(401);
  }

  /**
   * Another site's script could send the header only after a successful CORS preflight. No origin
   * is allowed, so the browser never sends the real request.
   */
  @Test
  void aCrossOriginPreflightIsNotGranted() {
    HttpResponse<String> response =
        http.exchange(
            "OPTIONS",
            API_ROUTE,
            Map.of(
                "Origin", "https://attacker.example",
                "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,content-type"),
            null);

    assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
  }

  /**
   * A successful bearer request must not leave a session behind: a session cookie is precisely the
   * ambient credential a later forged request would use. A forged session cookie sent along is
   * ignored, since only the token decides.
   */
  @Test
  void anAuthenticatedRequestCreatesNoSession() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            API_ROUTE,
            Map.of(
                "Authorization",
                "Bearer " + identityProvider.validToken(),
                "Cookie",
                AMBIENT_COOKIES),
            null);

    assertThat(response.statusCode()).as("token accepted, no operation declared").isEqualTo(403);
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * The browser chain with forged ambient credentials and no CSRF token: refused by the CSRF check
   * before anything else, and no session is created for the forger.
   */
  @Test
  void aForgedStateChangingRequestToTheBrowserSurfaceIsRefusedWithoutCreatingASession() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            BrowserSession.LOGOUT_PATH,
            withFormHeaders(Map.of("Cookie", AMBIENT_COOKIES)),
            "name=forged");

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.csrf_rejected");
    assertThat(BrowserSession.setCookieHeader(response, BrowserSession.SESSION_COOKIE)).isEmpty();
  }

  /**
   * The case CSRF protection exists for: a person is signed in, and another site makes their
   * browser send a state-changing request with the real session cookie. Without the token the
   * request is refused, and the session is still signed in afterwards (the forged logout did not
   * happen). A token from another session does not help either.
   */
  @Test
  void aSignedInSessionCannotBeRiddenByAForgedRequest() {
    BrowserSession victim = new BrowserSession(port);
    victim.signIn(identityProvider, "csrf-victim-" + UUID.randomUUID());
    BrowserSession attacker = new BrowserSession(port);
    attacker.get(BrowserSession.SESSION_PATH);
    String attackersToken = attacker.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();

    HttpResponse<String> withoutToken =
        victim.send(
            "POST", BrowserSession.LOGOUT_PATH, Map.of("Origin", "https://attacker.example"));
    HttpResponse<String> withAnotherSessionsToken =
        victim.send(
            "POST", BrowserSession.LOGOUT_PATH, Map.of(BrowserSession.CSRF_HEADER, attackersToken));

    assertThat(withoutToken.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(withoutToken).code()).isEqualTo("auth.csrf_rejected");
    assertThat(withAnotherSessionsToken.statusCode()).isEqualTo(403);
    assertThat(victim.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
  }

  /**
   * Tripwire: a chain that authenticates through the browser must carry CSRF protection. Exactly
   * one chain does (the browser chain, with the OIDC login), and it has it; the five stateless
   * chains (management, integration API, pages of the interface, notifications of the payment
   * provider, catch-all) accept no browser credential. The count is part of the tripwire: a seventh
   * chain has to be reviewed here.
   */
  @Test
  void everyChainThatAcceptsBrowserCredentialsHasCsrfProtection() {
    assertThat(chains).hasSize(6);
    for (SecurityFilterChain chain : chains) {
      assertThat(BrowserCredentialFilters.violations(chain.getFilters()))
          .as("browser credential filters without CSRF protection in %s", chain)
          .isEmpty();
    }
    assertThat(chains)
        .filteredOn(chain ->
            chain.getFilters().stream().anyMatch(OAuth2LoginAuthenticationFilter.class::isInstance))
        .singleElement()
        .satisfies(
            browser -> assertThat(browser.getFilters()).anyMatch(CsrfFilter.class::isInstance));
  }

  private static Map<String, String> withFormHeaders(Map<String, String> ambient) {
    Map<String, String> headers = new HashMap<>(ambient);
    headers.put("Content-Type", FORM);
    headers.put("Origin", "https://attacker.example");
    return headers;
  }
}
