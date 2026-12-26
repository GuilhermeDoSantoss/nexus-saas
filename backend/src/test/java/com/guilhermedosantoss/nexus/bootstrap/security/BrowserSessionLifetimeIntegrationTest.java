package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * Session limits of the browser surface end to end ({@code IAM-06}): real login, real filter chain,
 * real session store; only the clock is moved by the test, so no test waits.
 *
 * <p>The limits are the configured defaults: 30 minutes idle, 8 hours absolute.
 */
@IntegrationTest
class BrowserSessionLifetimeIntegrationTest {

  private final int port;
  private final MutableClock clock;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired
  BrowserSessionLifetimeIntegrationTest(
      @Value("${local.server.port}") int port, MutableClock clock) {
    this.port = port;
    this.clock = clock;
  }

  @AfterEach
  void backToTheRealTime() {
    clock.reset();
  }

  /**
   * Each request renews the idle limit; thirty minutes without one end the session. The old cookie
   * is then dropped and, replayed, no longer authenticates.
   */
  @Test
  void aSessionEndsAfterThirtyMinutesWithoutARequest() {
    BrowserSession browser = signedIn("idle");
    String cookie = browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();

    clock.advance(Duration.ofMinutes(29));
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    clock.advance(Duration.ofMinutes(29));
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode())
        .as("58 minutes after sign-in, 29 after the last request")
        .isEqualTo(200);

    clock.advance(Duration.ofMinutes(30));
    HttpResponse<String> expired = browser.get(BrowserSession.SESSION_PATH);

    assertThat(expired.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(expired).code()).isEqualTo("auth.session_expired");
    assertThat(expired.body()).doesNotContain("identityId");
    // The expiry answer is written by the lifetime filter itself; it still carries the security
    // headers of every other answer (the filter runs after the header writer).
    assertThat(expired.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
    assertThat(expired.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
    assertThat(browser.cookie(BrowserSession.SESSION_COOKIE)).as("cookie dropped").isEmpty();
    BrowserSession replay = new BrowserSession(port);
    replay.setCookie(BrowserSession.SESSION_COOKIE, cookie);
    HttpResponse<String> replayed = replay.get(BrowserSession.SESSION_PATH);
    assertThat(replayed.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(replayed).code()).isEqualTo("auth.authentication_required");
  }

  /** A request every 25 minutes keeps the session alive only until eight hours after sign-in. */
  @Test
  void anActiveSessionEndsEightHoursAfterSignIn() {
    BrowserSession browser = signedIn("absolute");
    for (int request = 1; request <= 19; request++) {
      clock.advance(Duration.ofMinutes(25));
      assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode())
          .as("%d minutes after sign-in", request * 25)
          .isEqualTo(200);
    }

    clock.advance(Duration.ofMinutes(5));
    HttpResponse<String> expired = browser.get(BrowserSession.SESSION_PATH);

    assertThat(expired.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(expired).code()).isEqualTo("auth.session_expired");
  }

  /**
   * A mutation sent on an expired session, with a valid CSRF token, is answered 401 before CSRF and
   * before any controller: nothing is created.
   */
  @Test
  void aMutationOnAnExpiredSessionChangesNothing() throws SQLException {
    BrowserSession browser = signedIn("mutation");
    String token = browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    String slug = "expired-" + UUID.randomUUID().toString().substring(0, 13);

    clock.advance(Duration.ofMinutes(31));
    HttpResponse<String> refused =
        browser.send(
            "POST",
            "/app/api/v1/organizations",
            Map.of(
                BrowserSession.CSRF_HEADER, token, "Idempotency-Key", UUID.randomUUID().toString()),
            "{\"name\":\"Empresa expirada\",\"slug\":\"" + slug + "\"}");

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(refused).code()).isEqualTo("auth.session_expired");
    assertThat(organizationsWithSlug(slug)).isZero();
  }

  /** A session expired by time cannot be logged out of either: it no longer exists. */
  @Test
  void logoutOfAnExpiredSessionIsAnsweredAsExpired() {
    BrowserSession browser = signedIn("logout");

    clock.advance(Duration.ofHours(9));
    HttpResponse<String> logout = browser.postWithCsrfToken(BrowserSession.LOGOUT_PATH);

    assertThat(logout.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(logout).code()).isEqualTo("auth.session_expired");
  }

  private BrowserSession signedIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "session-" + label + "-" + UUID.randomUUID());
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    return browser;
  }

  private static long organizationsWithSlug(String slug) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select count(*) from public.tenants where slug = ?")) {
      statement.setString(1, slug);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getLong(1);
      }
    }
  }
}
