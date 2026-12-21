package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.error.BrowserLoginFailedException;
import com.nimbusds.jose.KeySourceException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Answers a browser login that failed with the application's error document ({@code IAM-02}).
 *
 * <p>The framework's default would redirect to a generated login page with the reason in the query
 * string. There is no such page, and the reason must not be published: it can quote the {@code
 * error_description} the callback URL carried, which anyone can forge. Every refusal is reported
 * alike ({@code 401 auth.login_failed}): an invalid state, a replayed code, a wrong PKCE verifier,
 * a nonce or issuer mismatch and a refused identity are not told apart to the browser.
 *
 * <p>One distinction is kept: when the identity provider could not be reached (the token exchange
 * or its signing keys timed out or were refused), the answer is 503, because starting the login
 * again later may succeed and the person did nothing wrong.
 *
 * <p>Nothing is stored on failure: the framework only stores an authentication after success, so a
 * failed callback leaves the browser without a signed-in session.
 */
final class BrowserLoginFailureHandler implements AuthenticationFailureHandler {

  private static final int MAXIMUM_CAUSE_DEPTH = 16;

  private final HandlerExceptionResolver exceptionResolver;

  BrowserLoginFailureHandler(HandlerExceptionResolver exceptionResolver) {
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  public void onAuthenticationFailure(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
      throws IOException, ServletException {
    BrowserLoginFailedException translated =
        providerUnreachable(failure)
            ? BrowserLoginFailedException.identityProviderUnavailable(failure)
            : BrowserLoginFailedException.refused(failure);
    if (exceptionResolver.resolveException(request, response, null, translated) == null) {
      // Fail closed: if no handler wrote a body, the login is still refused.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }

  /**
   * True when the failure comes from not reaching the provider: an I/O failure of the token
   * exchange, or the signing keys of the ID token that could not be fetched. A provider that
   * answered and refused is a refusal, not an outage.
   */
  static boolean providerUnreachable(Throwable failure) {
    // Bounded walk: a cause chain is short, and a cycle built by a misbehaving library must not
    // turn a failed login into an endless loop.
    Throwable cause = failure;
    for (int depth = 0; cause != null && depth < MAXIMUM_CAUSE_DEPTH; depth++) {
      if (cause instanceof AuthenticationServiceException
          || cause instanceof ResourceAccessException
          || cause instanceof KeySourceException
          || cause instanceof IOException) {
        return true;
      }
      cause = cause.getCause();
    }
    return false;
  }
}
