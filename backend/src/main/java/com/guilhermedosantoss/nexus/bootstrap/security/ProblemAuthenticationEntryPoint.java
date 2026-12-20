package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.function.Function;
import org.springframework.http.HttpHeaders;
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
 * <p>Order of the two steps is significant. The challenge header is set first; the resolver runs
 * second because it writes the body and commits the response, after which no header can be added.
 */
final class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

  private final Function<AuthenticationException, String> challenge;
  private final HandlerExceptionResolver exceptionResolver;

  private ProblemAuthenticationEntryPoint(
      Function<AuthenticationException, String> challenge,
      HandlerExceptionResolver exceptionResolver) {
    this.challenge = challenge;
    this.exceptionResolver = exceptionResolver;
  }

  /**
   * Entry point of a surface that authenticates with bearer tokens.
   *
   * @param exceptionResolver the MVC resolver that reaches the global exception handler
   */
  static ProblemAuthenticationEntryPoint bearer(HandlerExceptionResolver exceptionResolver) {
    return new ProblemAuthenticationEntryPoint(BearerChallenge::of, exceptionResolver);
  }

  /** Entry point for a surface that offers no authentication scheme, so there is no challenge. */
  static ProblemAuthenticationEntryPoint withoutChallenge(
      HandlerExceptionResolver exceptionResolver) {
    return new ProblemAuthenticationEntryPoint(failure -> null, exceptionResolver);
  }

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
      throws IOException, ServletException {
    String headerValue = challenge.apply(failure);
    if (headerValue != null) {
      response.setHeader(HttpHeaders.WWW_AUTHENTICATE, headerValue);
    }
    if (exceptionResolver.resolveException(request, response, null, failure) == null) {
      // Fail closed: if no handler wrote a body, the request is still refused.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }
}
