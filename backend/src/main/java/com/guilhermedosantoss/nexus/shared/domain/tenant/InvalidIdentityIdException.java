package com.guilhermedosantoss.nexus.shared.domain.tenant;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um identificador de identidade vindo de fora não é um UUID versão 4.
 *
 * <p>É publicada porque uma rota que nomeia um membro ({@code ACC-02}) leva um: quem chama precisa
 * saber que a requisição, como está escrita, nunca pode dar certo. Como em {@link
 * InvalidTenantIdException}, o texto é constante e nunca repete o valor recusado, que é entrada
 * controlada por um possível atacante.
 */
public final class InvalidIdentityIdException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("identity.invalid_identifier");

  /** Só {@link IdentityId} decide que um identificador é inválido. */
  InvalidIdentityIdException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The identity identifier must be a UUID version 4.");
  }
}
