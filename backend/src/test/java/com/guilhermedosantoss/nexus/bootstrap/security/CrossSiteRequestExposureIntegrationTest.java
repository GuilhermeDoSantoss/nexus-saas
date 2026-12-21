package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Evidence behind disabling CSRF protection on the current filter chains (CodeQL alert "Disabled
 * Spring CSRF protection", {@code EXT-07}).
 *
 * <p>A cross-site request forgery needs a credential the victim's browser attaches on its own: a
 * cookie, cached HTTP Basic or Negotiate credentials, or a client certificate. The forged request
 * can also only use what a page can send without a CORS preflight: a form post or a simple request,
 * never an {@code Authorization} header. These tests send every such ingredient to every chain and
 * show that none of them authenticates anyone, and that no response creates a cookie a later
 * forgery could ride on.
 *
 * <p>The last test is a tripwire for the future: if a chain gains a mechanism that authenticates
 * through the browser (form login, OAuth2 login, Basic, remember-me, client certificate), it must
 * also carry CSRF protection, or the build fails. That is exactly the change that will happen when
 * the browser chain ({@code IAM-02}) is introduced.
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
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private List<SecurityFilterChain> chains;

  CrossSiteRequestExposureIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /** One path per chain: integration API, management, catch-all. */
  @ParameterizedTest
  @ValueSource(strings = {API_ROUTE, "/actuator/health", "/app/organizations"})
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

    assertThat(response.statusCode()).as("token accepted, route absent").isEqualTo(404);
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * Tripwire: a chain that authenticates through the browser must carry CSRF protection. Today no
   * chain does, so CSRF is disabled on all of them; the browser chain must switch it on.
   */
  @Test
  void everyChainThatAcceptsBrowserCredentialsHasCsrfProtection() {
    assertThat(chains).hasSize(3);
    for (SecurityFilterChain chain : chains) {
      assertThat(BrowserCredentialFilters.violations(chain.getFilters()))
          .as("browser credential filters without CSRF protection in %s", chain)
          .isEmpty();
    }
  }

  private static Map<String, String> withFormHeaders(Map<String, String> ambient) {
    Map<String, String> headers = new HashMap<>(ambient);
    headers.put("Content-Type", FORM);
    headers.put("Origin", "https://attacker.example");
    return headers;
  }
}
