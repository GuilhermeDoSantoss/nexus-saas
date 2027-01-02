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
 * Responde a uma entrada pelo navegador que falhou com o documento de erro da aplicação ({@code
 * IAM-02}).
 *
 * <p>O padrão do framework redirecionaria para uma página de entrada gerada por ele, com o motivo
 * na query string. Essa página não existe, e o motivo não pode ser publicado: ele pode citar a
 * {@code error_description} que veio na URL de callback, que qualquer um pode forjar. Toda recusa é
 * comunicada do mesmo jeito ({@code 401 auth.login_failed}): um state inválido, um code repetido,
 * um verifier de PKCE errado, um nonce ou um emissor que não confere e uma identidade recusada não
 * são distinguidos para o navegador.
 *
 * <p>Uma distinção é mantida: quando o provedor de identidade não pôde ser alcançado (a troca do
 * token ou a busca das chaves de assinatura estourou o tempo ou foi recusada), a resposta é 503,
 * porque recomeçar a entrada mais tarde pode dar certo e a pessoa não fez nada de errado.
 *
 * <p>Nada é guardado numa falha: o framework só guarda uma autenticação depois do sucesso, então um
 * callback que falhou deixa o navegador sem sessão autenticada.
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
      // Falha fechada: se nenhum tratador escreveu um corpo, a entrada continua recusada.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }

  /**
   * Verdadeiro quando a falha vem de não alcançar o provedor: uma falha de entrada e saída na troca
   * do token, ou as chaves de assinatura do ID token que não puderam ser buscadas. Um provedor que
   * respondeu e recusou é uma recusa, não uma indisponibilidade.
   */
  static boolean providerUnreachable(Throwable failure) {
    // Percurso limitado: uma cadeia de causas é curta, e um ciclo criado por uma biblioteca
    // malcomportada não pode transformar uma entrada que falhou num laço sem fim.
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
