package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * The same refusals, asked for by a person in a browser and by a program, through real HTTP ({@code
 * WEB-10}).
 *
 * <p>Two things are proved together on purpose. A person receives a page they can read, styled
 * under the content security policy of the pages and never stored; and nothing else about the
 * refusal changes: the status, the cookies, the metric and the document a program receives are the
 * ones the security suites already fix. The documents come from the fixture; what the real ones say
 * is proved in a browser by the frontend's suites.
 */
@IntegrationTest
class ErrorPageNegotiationIntegrationTest {

  /** What Chromium sends when a person opens an address. */
  private static final Map<String, String> BROWSER =
      Map.of(
          "Accept",
          "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");

  private static final String NOT_FOUND = "Not found error fixture";
  private static final String SIGN_IN_FAILED = "Sign-in failed error fixture";

  private final int port;
  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MutableClock clock;
  @Autowired private MeterRegistry meters;

  ErrorPageNegotiationIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  @AfterEach
  void backToTheRealTime() {
    clock.reset();
  }

  // ---------------------------------------------------------------- an address that leads nowhere

  /** The refusal of the catch-all chain and the 404 of a file that is not in the build. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/organizacoes",
        "/home/",
        "/not-found.html",
        "/unavailable.html",
        "/error",
        "/app-other",
        "/assets/not-in-the-build.js"
      })
  void anAddressThatLeadsNowhereIsAPageForAPersonAndAProblemForAProgram(String path) {
    HttpResponse<String> program = http.get(path);

    HttpResponse<String> person = http.exchange("GET", path, BROWSER, null);

    assertThat(ProblemDocument.of(program).code()).isNotBlank();
    assertThat(person.statusCode()).isEqualTo(program.statusCode()).isBetween(400, 499);
    assertThat(person.body()).contains(NOT_FOUND);
    assertIsAPageOfARefusal(person);
  }

  /**
   * The page says nothing about what was asked. The address is the one input of an unknown route,
   * so echoing it would be the way to put someone else's text, or markup, under this origin.
   */
  @Test
  void thePageNeverRepeatsTheAddress() {
    HttpResponse<String> person =
        http.exchange(
            "GET", "/marcador-do-caminho?q=marcador-da-consulta%3Cscript%3E", BROWSER, null);

    assertThat(person.body())
        .contains(NOT_FOUND)
        .doesNotContain("marcador-do-caminho")
        .doesNotContain("marcador-da-consulta")
        .doesNotContain("<script");
  }

  /**
   * Refused by the HTTP firewall before any security chain ran: this answer is written during the
   * container's ERROR dispatch, the other of the two ways an error is rendered.
   */
  @Test
  void anAddressRefusedByTheFirewallIsAPageToo() {
    HttpResponse<String> program = http.get("/home;jsessionid=1");

    HttpResponse<String> person = http.exchange("GET", "/home;jsessionid=1", BROWSER, null);

    assertThat(ProblemDocument.of(program).code()).isEqualTo("request.rejected");
    assertThat(person.statusCode()).isEqualTo(400);
    assertThat(person.body()).contains(NOT_FOUND);
    assertIsAPageOfARefusal(person);
  }

  @Test
  void headAnswersTheHeadersOfThePageWithoutTheDocument() {
    HttpResponse<String> response = http.exchange("HEAD", "/organizacoes", BROWSER, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
    assertThat(response.body()).isEmpty();
  }

  /** Counted and answered like any other refusal: the format is not a way around the metrics. */
  @Test
  void aRefusalAnsweredWithAPageIsCountedLikeAnyOther() {
    double before = refusalsWithoutCredential();

    http.exchange("GET", "/organizacoes", BROWSER, null);

    assertThat(refusalsWithoutCredential()).isEqualTo(before + 1);
  }

  // ------------------------------------------------------------------ what keeps answering JSON

  /** The APIs and the operational endpoints publish one error format, and keep it. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/app/api/v1/session",
        "/app/api/v1/organizations",
        "/app/unknown",
        "/api/v1/organizations/7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d/projects",
        "/api/v2/unknown",
        "/api",
        "/actuator",
        "/actuator/env"
      })
  void theApisAnswerTheProblemEvenToABrowser(String path) {
    HttpResponse<String> response = http.exchange("GET", path, BROWSER, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().allValues("Content-Security-Policy"))
        .containsExactly(ApiResponseHeaders.CONTENT_SECURITY_POLICY);
  }

  /**
   * Only opening an address is a navigation. A change is answered with a problem whether a chain
   * refused it or the HTTP firewall did, before any chain: there the container renders the error in
   * a second dispatch, which presents every request as a {@code GET}.
   */
  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void aChangeIsNeverAnsweredWithAPage(String method) {
    HttpResponse<String> byAChain = http.exchange(method, "/organizacoes", BROWSER, null);
    HttpResponse<String> byTheFirewall = http.exchange(method, "/home;a=b", BROWSER, null);

    assertThat(byAChain.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(byAChain).code()).isEqualTo("auth.authentication_required");
    assertThat(byTheFirewall.statusCode()).isEqualTo(400);
    assertThat(ProblemDocument.of(byTheFirewall).code()).isEqualTo("request.rejected");
  }

  // ------------------------------------------------------------------ sign-in

  /**
   * A return from the identity provider that cannot be accepted. The person is told to start again,
   * the reason stays unpublished, whatever the address carried is not repeated, and no signed-in
   * session exists: exactly what a program is answered, in another format.
   */
  @Test
  void aSignInThatFailedIsAPageThatOffersANewOne() {
    BrowserSession browser = new BrowserSession(port);
    browser.startLogin();

    HttpResponse<String> callback =
        browser.send(
            "GET",
            BrowserSession.CALLBACK_PATH
                + "?error=access_denied&error_description=texto-de-terceiros&state=forged",
            BROWSER);

    assertThat(callback.statusCode()).isEqualTo(401);
    assertThat(callback.body()).contains(SIGN_IN_FAILED).doesNotContain("texto-de-terceiros");
    assertIsAPageOfARefusal(callback);
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
  }

  /**
   * A session that reached its limit, noticed when the person asks to sign in. The refusal ends it
   * on the server and drops its cookie, as it does for a program, so the sign-in the page offers
   * starts clean instead of being refused for the same reason.
   */
  @Test
  void aSessionThatEndedIsAPageThatOffersANewSignIn() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "ended-" + UUID.randomUUID());
    clock.advance(Duration.ofMinutes(31));

    HttpResponse<String> refused = browser.send("GET", BrowserSession.LOGIN_PATH, BROWSER);
    Optional<String> sessionLeft = browser.cookie(BrowserSession.SESSION_COOKIE);
    HttpResponse<String> again = browser.send("GET", BrowserSession.LOGIN_PATH, BROWSER);

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(refused.body()).contains(SIGN_IN_FAILED);
    assertThat(sessionLeft).isEmpty();
    assertThat(again.statusCode()).isEqualTo(302);
  }

  // ------------------------------------------------------------------ support

  /** What the person reads to support is what finds the request in the log. */
  @Test
  void theSupportCodeOfThePageIsTheCorrelationIdOfTheRequest() {
    HttpResponse<String> callback =
        http.exchange("GET", BrowserSession.CALLBACK_PATH + "?state=forged", BROWSER, null);

    String correlationId = callback.headers().firstValue("X-Correlation-Id").orElseThrow();
    assertThat(callback.body()).contains("<code>" + correlationId + "</code>").doesNotContain("{{");
  }

  /** The one value of the request that reaches the document is refused when it is not an id. */
  @Test
  void aHostileCorrelationIdNeverReachesThePage() {
    HttpResponse<String> callback =
        http.exchange(
            "GET",
            BrowserSession.CALLBACK_PATH + "?state=forged",
            Map.of("Accept", "text/html", "X-Correlation-Id", "<img src=x onerror=alert(1)>"),
            null);

    // Neither as markup nor as escaped text: the value is replaced, not only made harmless.
    assertThat(callback.body()).contains(SIGN_IN_FAILED).doesNotContain("onerror");
  }

  /**
   * One policy, and the right one: two would be enforced together, and the policy of the JSON
   * answers forbids the page its style sheet. The other headers are the ones of every answer.
   */
  private static void assertIsAPageOfARefusal(HttpResponse<String> response) {
    assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
    assertThat(response.headers().allValues("Content-Security-Policy"))
        .containsExactly(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
    assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
    assertThat(response.headers().firstValue("Cross-Origin-Resource-Policy"))
        .hasValue("same-origin");
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(cacheControl -> assertThat(cacheControl).contains("no-store"));
    assertThat(response.headers().firstValue("ETag")).isEmpty();
    assertThat(response.headers().firstValue("X-Correlation-Id")).isPresent();
  }

  private double refusalsWithoutCredential() {
    return meters
        .counter("nexus.http.problems", "status", "401", "code", "auth.authentication_required")
        .count();
  }
}
