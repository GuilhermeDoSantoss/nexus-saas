package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.Objects;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

/**
 * Keeps the authorization request of a browser sign-in in the session, like the framework's
 * default, and bounds how long a session that only holds a pending sign-in may live (SEC-02).
 *
 * <p>Why: starting a sign-in creates a server session before anyone has authenticated. Without
 * this, that session lives for the container timeout, which is the absolute limit of a signed-in
 * session (8 h) because the idle limit is enforced by {@link BrowserSessionLifetimeFilter} only for
 * signed-in sessions. Every abandoned or scripted sign-in start would hold memory for eight hours.
 * With this, a session that never completes a sign-in expires after the idle limit (30 min), the
 * same patience a signed-in session gets; the sign-in success handler restores the container
 * timeout once the session is signed in. The rate limit on sign-in starts bounds how many such
 * sessions one address can create in the meantime.
 *
 * <p>A session that is already signed in (a person starting a new sign-in from an open session)
 * keeps its timeout: its limits are the lifetime filter's business.
 */
final class PendingLoginRequestRepository
    implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

  private final AuthorizationRequestRepository<OAuth2AuthorizationRequest> delegate =
      new HttpSessionOAuth2AuthorizationRequestRepository();
  private final int pendingSeconds;

  /**
   * Creates the repository.
   *
   * @param pendingLimit how long a session holding only a pending sign-in may stay idle
   */
  PendingLoginRequestRepository(Duration pendingLimit) {
    Objects.requireNonNull(pendingLimit, "pendingLimit");
    if (pendingLimit.isNegative() || pendingLimit.isZero()) {
      throw new IllegalArgumentException("pendingLimit must be positive");
    }
    this.pendingSeconds = Math.toIntExact(pendingLimit.toSeconds());
  }

  @Override
  public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
    return delegate.loadAuthorizationRequest(request);
  }

  @Override
  public void saveAuthorizationRequest(
      OAuth2AuthorizationRequest authorizationRequest,
      HttpServletRequest request,
      HttpServletResponse response) {
    delegate.saveAuthorizationRequest(authorizationRequest, request, response);
    HttpSession session = request.getSession(false);
    if (authorizationRequest != null
        && session != null
        && BrowserSessionStart.of(session) == null) {
      session.setMaxInactiveInterval(pendingSeconds);
    }
  }

  @Override
  public OAuth2AuthorizationRequest removeAuthorizationRequest(
      HttpServletRequest request, HttpServletResponse response) {
    return delegate.removeAuthorizationRequest(request, response);
  }
}
