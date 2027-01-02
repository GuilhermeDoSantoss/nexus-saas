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
 * Responde com o documento de erro da aplicação a uma requisição autenticada que a borda HTTP
 * recusa. É o equivalente de {@link ProblemAuthenticationEntryPoint} para a autorização, com os
 * mesmos dois passos, nesta ordem: primeiro o cabeçalho de desafio, depois o corpo.
 */
final class ProblemAccessDeniedHandler implements AccessDeniedHandler {

  private final String challenge;
  private final HandlerExceptionResolver exceptionResolver;

  private ProblemAccessDeniedHandler(String challenge, HandlerExceptionResolver exceptionResolver) {
    this.challenge = challenge;
    this.exceptionResolver = exceptionResolver;
  }

  /**
   * Tratador de uma superfície que autentica com bearer tokens: a recusa leva o desafio {@code
   * insufficient_scope} da RFC 6750.
   *
   * @param exceptionResolver o resolvedor do MVC que alcança o tratador global de exceções
   */
  static ProblemAccessDeniedHandler bearer(HandlerExceptionResolver exceptionResolver) {
    return new ProblemAccessDeniedHandler(BearerChallenge.INSUFFICIENT_SCOPE, exceptionResolver);
  }

  /**
   * Tratador de uma superfície sem desafio de autenticação (a sessão do navegador): a recusa não
   * leva o cabeçalho {@code WWW-Authenticate}, só o documento de erro.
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
      // Falha fechada: se nenhum tratador escreveu um corpo, a requisição continua recusada.
      response.setStatus(HttpStatus.FORBIDDEN.value());
    }
  }
}
