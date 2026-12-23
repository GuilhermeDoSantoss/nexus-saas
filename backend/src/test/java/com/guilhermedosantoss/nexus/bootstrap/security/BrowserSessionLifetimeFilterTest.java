package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.error.BrowserSessionExpiredException;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * What the browser chain does with a session at each moment of its life ({@code IAM-06}), with a
 * fixed clock: no test waits.
 */
class BrowserSessionLifetimeFilterTest {

  private static final Instant SIGNED_IN = Instant.parse("2026-12-23T08:00:00Z");
  private static final BrowserSessionLifetime LIFETIME =
      new BrowserSessionLifetime(Duration.ofMinutes(30), Duration.ofHours(8));

  private final List<Exception> resolved = new ArrayList<>();
  private final HandlerExceptionResolver resolver =
      (request, response, handler, failure) -> {
        resolved.add(failure);
        response.setStatus(401);
        return new ModelAndView();
      };

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  /** A request inside both limits goes on and renews the idle limit, never the sign-in instant. */
  @Test
  void anActiveSessionGoesOnAndRenewsItsIdleLimit() throws Exception {
    MockHttpSession session = signedIn();
    Instant now = SIGNED_IN.plus(Duration.ofMinutes(29));

    MockFilterChain chain = run(session, now);

    assertThat(chain.getRequest()).as("the request reached the rest of the chain").isNotNull();
    assertThat(session.isInvalid()).isFalse();
    assertThat(session.getAttribute(BrowserSessionStart.LAST_USED_AT)).isEqualTo(now);
    assertThat(session.getAttribute(BrowserSessionStart.SIGNED_IN_AT)).isEqualTo(SIGNED_IN);
  }

  /**
   * At the idle limit the session is over: invalidated, the security context of the request
   * cleared, the cookie dropped, and the request answered without reaching anything else.
   */
  @Test
  void anIdleSessionEndsAtItsLimitWithoutReachingTheApplication() throws Exception {
    MockHttpSession session = signedIn();
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken("person", null, "ROLE_USER"));
    MockHttpServletResponse response = new MockHttpServletResponse();

    MockFilterChain chain = run(session, SIGNED_IN.plus(Duration.ofMinutes(30)), response);

    assertThat(chain.getRequest()).as("nothing after the filter ran").isNull();
    assertThat(session.isInvalid()).isTrue();
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(resolved).singleElement().isInstanceOf(BrowserSessionExpiredException.class);
    assertThat(response.getHeader("Set-Cookie"))
        .startsWith("NEXUS_SESSION=;")
        .contains("Max-Age=0", "Path=/", "HttpOnly", "Secure", "SameSite=Lax");
  }

  /** Regular activity cannot carry a session past the absolute limit. */
  @Test
  void anActiveSessionStillEndsAtTheAbsoluteLimit() throws Exception {
    MockHttpSession session = signedIn();
    Instant now = SIGNED_IN;
    for (int request = 0; request < 23; request++) {
      now = now.plus(Duration.ofMinutes(20));
      assertThat(run(session, now).getRequest()).as("request at %s", now).isNotNull();
    }
    assertThat(now).isEqualTo(SIGNED_IN.plus(Duration.ofMinutes(460)));

    MockFilterChain last = run(session, SIGNED_IN.plus(Duration.ofHours(8)));

    assertThat(last.getRequest()).isNull();
    assertThat(session.isInvalid()).isTrue();
  }

  /**
   * Requests without a session, or with a session still in the middle of a login, are untouched.
   */
  @Test
  void requestsWithoutASignedInSessionPassUntouched() throws Exception {
    MockHttpServletRequest anonymous = new MockHttpServletRequest("GET", "/app/api/v1/session");
    MockFilterChain chain = new MockFilterChain();
    filterAt(SIGNED_IN).doFilter(anonymous, new MockHttpServletResponse(), chain);
    assertThat(chain.getRequest()).isNotNull();
    assertThat(anonymous.getSession(false)).as("no session is created").isNull();

    MockHttpSession loginInProgress = new MockHttpSession();
    loginInProgress.setAttribute("authorization request", "state");
    assertThat(run(loginInProgress, SIGNED_IN.plus(Duration.ofDays(1))).getRequest()).isNotNull();
    assertThat(loginInProgress.isInvalid()).isFalse();
    assertThat(resolved).isEmpty();
  }

  private static MockHttpSession signedIn() {
    MockHttpSession session = new MockHttpSession();
    BrowserSessionStart.mark(session, SIGNED_IN);
    return session;
  }

  private MockFilterChain run(MockHttpSession session, Instant now)
      throws ServletException, IOException {
    return run(session, now, new MockHttpServletResponse());
  }

  private MockFilterChain run(
      MockHttpSession session, Instant now, MockHttpServletResponse response)
      throws ServletException, IOException {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/api/v1/session");
    request.setSession(session);
    MockFilterChain chain = new MockFilterChain();
    filterAt(now).doFilter(request, response, chain);
    return chain;
  }

  private BrowserSessionLifetimeFilter filterAt(Instant now) {
    return new BrowserSessionLifetimeFilter(
        LIFETIME, Clock.fixed(now, ZoneOffset.UTC), resolver, "NEXUS_SESSION");
  }
}
