package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Answers an authenticated request that the HTTP edge refuses with the application's error
 * document. Counterpart of {@link ProblemAuthenticationEntryPoint} for authorization, with the same
 * two ordered steps: challenge header first, body second.
 */
final class ProblemAccessDeniedHandler implements AccessDeniedHandler {

  private final String challenge;
  private final HandlerExceptionResolver exceptionResolver;

  private ProblemAccessDeniedHandler(String challenge, HandlerExceptionResolver exceptionResolver) {
    this.challenge = challenge;
    this.exceptionResolver = exceptionResolver;
  }

  /**
   * Handler of a surface that authenticates with bearer tokens: the refusal carries the RFC 6750
   * {@code insufficient_scope} challenge.
   *
   * @param exceptionResolver the MVC resolver that reaches the global exception handler
   */
  static ProblemAccessDeniedHandler bearer(HandlerExceptionResolver exceptionResolver) {
    return new ProblemAccessDeniedHandler(BearerChallenge.INSUFFICIENT_SCOPE, exceptionResolver);
  }

  /**
   * Handler of a surface without an authentication challenge (the browser session): the refusal
   * carries no {@code WWW-Authenticate} header, only the error document.
   */
  static ProblemAccessDeniedHandler withoutChallenge(HandlerExceptionResolver exceptionResolver) {
    return new ProblemAccessDeniedHandler(null, exceptionResolver);
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException failure)
      throws IOException, ServletException {
    if (challenge != null) {
      response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge);
    }
    if (exceptionResolver.resolveException(request, response, null, failure) == null) {
      // Fail closed: if no handler wrote a body, the request is still refused.
      response.setStatus(HttpStatus.FORBIDDEN.value());
    }
  }
}
