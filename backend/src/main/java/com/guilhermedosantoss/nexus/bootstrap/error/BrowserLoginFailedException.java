package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;
import org.springframework.security.core.AuthenticationException;

/**
 * Uma entrada pelo navegador que não estabeleceu sessão ({@code IAM-02}).
 *
 * <p>É lançada pelo tratador de falha da entrada no lugar da exceção do framework, por duas razões.
 * O framework comunica uma entrada recusada e um bearer token recusado com o mesmo tipo de exceção,
 * e os dois não podem ter a mesma resposta: uma entrada recusada não diz nada sobre token nenhum. E
 * a mensagem do framework pode citar o que o navegador enviou no callback (uma {@code
 * error_description} escolhida por um atacante), então nunca pode ser publicada; esta exceção tem
 * mensagem fixa.
 *
 * <p>A falha original é mantida como causa só para o diagnóstico no servidor.
 */
public final class BrowserLoginFailedException extends AuthenticationException {

  @Serial private static final long serialVersionUID = 1L;

  private final boolean identityProviderUnavailable;

  private BrowserLoginFailedException(boolean identityProviderUnavailable, Throwable cause) {
    super("Browser login failed", cause);
    this.identityProviderUnavailable = identityProviderUnavailable;
  }

  /** A entrada foi recusada: state, nonce, code, verifier, ID token ou identidade inválidos. */
  public static BrowserLoginFailedException refused(Throwable cause) {
    return new BrowserLoginFailedException(false, cause);
  }

  /**
   * O provedor de identidade não pôde ser alcançado para concluir a entrada; tentar de novo pode
   * dar certo.
   */
  public static BrowserLoginFailedException identityProviderUnavailable(Throwable cause) {
    return new BrowserLoginFailedException(true, cause);
  }

  boolean isIdentityProviderUnavailable() {
    return identityProviderUnavailable;
  }
}
