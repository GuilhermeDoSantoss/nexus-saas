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
 * Responde a uma requisição sem autenticação com o mesmo documento de erro que o resto da aplicação
 * usa.
 *
 * <p>A autenticação falha dentro da cadeia de segurança, antes de o Spring MVC participar, então o
 * tratador global de exceções nunca a veria. Este ponto de entrada entrega a exceção ao resolvedor
 * de exceções do MVC, o que mantém um lugar só onde os corpos de erro são escritos.
 *
 * <p>A ordem dos dois passos importa. O cabeçalho de desafio é posto primeiro; o resolvedor roda
 * depois porque escreve o corpo e envia a resposta, e a partir daí nenhum cabeçalho pode ser
 * acrescentado.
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
   * Ponto de entrada de uma superfície que autentica com bearer tokens.
   *
   * @param exceptionResolver o resolvedor do MVC que alcança o tratador global de exceções
   */
  static ProblemAuthenticationEntryPoint bearer(HandlerExceptionResolver exceptionResolver) {
    return new ProblemAuthenticationEntryPoint(BearerChallenge::of, exceptionResolver);
  }

  /**
   * Ponto de entrada de uma superfície que não oferece esquema de autenticação; por isso, não há
   * desafio.
   */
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
      // Falha fechada: se nenhum tratador escreveu um corpo, a requisição continua recusada.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }
}
