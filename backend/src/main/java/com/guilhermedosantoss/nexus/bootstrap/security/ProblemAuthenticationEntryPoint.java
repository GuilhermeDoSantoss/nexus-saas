package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Answers an unauthenticated request with the same error document the rest of the application uses.
 *
 * <p>Authentication fails inside the security filter chain, before Spring MVC is involved, so the
 * global exception handler would never see it. This entry point hands the exception to the MVC
 * exception resolver, which keeps a single place where error bodies are written.
 *
 * <p>Order of the two steps is significant. The challenge delegate runs first because it only sets
 * the status and the {@code WWW-Authenticate} header; the resolver runs second because it writes
 * the body and commits the response, after which no header can be added.
 */
final class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

  private final AuthenticationEntryPoint challenge;
  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Creates the entry point.
   *
   * @param challenge writes the authentication challenge header of the surface (for example the RFC
   *     6750 bearer challenge) without writing a body
   * @param exceptionResolver the MVC resolver that reaches the global exception handler
   */
  ProblemAuthenticationEntryPoint(
      AuthenticationEntryPoint challenge, HandlerExceptionResolver exceptionResolver) {
    this.challenge = challenge;
    this.exceptionResolver = exceptionResolver;
  }

  /** Entry point for a surface that offers no authentication scheme, so there is no challenge. */
  static ProblemAuthenticationEntryPoint withoutChallenge(
      HandlerExceptionResolver exceptionResolver) {
    return new ProblemAuthenticationEntryPoint(
        (request, response, failure) -> {}, exceptionResolver);
  }

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
      throws IOException, ServletException {
    challenge.commence(request, response, failure);
    if (exceptionResolver.resolveException(request, response, null, failure) == null) {
      // Fail closed: if no handler wrote a body, the request is still refused.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }
}
