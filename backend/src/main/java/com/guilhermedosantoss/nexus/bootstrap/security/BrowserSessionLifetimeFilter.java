package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.error.BrowserSessionExpiredException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Ends a signed-in browser session that reached its idle or absolute limit ({@code IAM-06}).
 *
 * <p>Runs in the browser chain after the security context is loaded from the session and the
 * security headers are in place, and before CSRF, logout and authorization: an expired session
 * therefore answers {@code 401 auth.session_expired} even for a state-changing request with a valid
 * CSRF token, and no controller ever runs on it. Expiry invalidates the session (the tokens stored
 * in it die with it), clears the security context of the request and tells the browser to drop the
 * cookie.
 *
 * <p>Only sessions marked by {@link BrowserSessionStart} at sign-in are checked; a session in the
 * middle of a login (holding only the authorization request) passes untouched. The container's own
 * timeout ({@code server.servlet.session.timeout}) is only a memory backstop, set to the absolute
 * limit so that the container never drops a session before this filter can expire it ({@link
 * BrowserSessionLifetime#requireContainerTimeoutCovers}); this filter makes both limits exact and
 * testable with an injected clock.
 *
 * <p>Not a Spring bean on purpose: a bean of this type would also be registered by Spring Boot as a
 * servlet filter for every route. It is constructed and placed in the browser chain only.
 */
final class BrowserSessionLifetimeFilter extends OncePerRequestFilter {

  private final BrowserSessionLifetime lifetime;
  private final Clock clock;
  private final HandlerExceptionResolver exceptionResolver;
  private final String sessionCookieName;

  BrowserSessionLifetimeFilter(
      BrowserSessionLifetime lifetime,
      Clock clock,
      HandlerExceptionResolver exceptionResolver,
      String sessionCookieName) {
    this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.exceptionResolver = Objects.requireNonNull(exceptionResolver, "exceptionResolver");
    this.sessionCookieName = Objects.requireNonNull(sessionCookieName, "sessionCookieName");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    HttpSession session = request.getSession(false);
    BrowserSessionStart start = session == null ? null : BrowserSessionStart.of(session);
    if (start == null) {
      chain.doFilter(request, response);
      return;
    }
    Instant now = clock.instant();
    if (lifetime.isOver(start.signedInAt(), start.lastUsedAt(), now)) {
      expire(session, request, response);
      return;
    }
    BrowserSessionStart.recordUse(session, now);
    chain.doFilter(request, response);
  }

  private void expire(
      HttpSession session, HttpServletRequest request, HttpServletResponse response) {
    session.invalidate();
    SecurityContextHolder.clearContext();
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(sessionCookieName, "")
            .path("/")
            .maxAge(0)
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .build()
            .toString());
    if (exceptionResolver.resolveException(
            request, response, null, new BrowserSessionExpiredException())
        == null) {
      // Fail closed: if no handler wrote a body, the request is still refused.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }
}
