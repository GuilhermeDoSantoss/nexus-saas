package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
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

  private final AccessDeniedHandler challenge;
  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Creates the handler.
   *
   * @param challenge writes the challenge header of the surface (for example the RFC 6750 {@code
   *     insufficient_scope} challenge) without writing a body
   * @param exceptionResolver the MVC resolver that reaches the global exception handler
   */
  ProblemAccessDeniedHandler(
      AccessDeniedHandler challenge, HandlerExceptionResolver exceptionResolver) {
    this.challenge = challenge;
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException failure)
      throws IOException, ServletException {
    challenge.handle(request, response, failure);
    if (exceptionResolver.resolveException(request, response, null, failure) == null) {
      // Fail closed: if no handler wrote a body, the request is still refused.
      response.setStatus(HttpStatus.FORBIDDEN.value());
    }
  }
}
