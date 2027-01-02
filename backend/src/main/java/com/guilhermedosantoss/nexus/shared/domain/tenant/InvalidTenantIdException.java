package com.guilhermedosantoss.nexus.shared.domain.tenant;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um identificador de organização vindo de fora não é um UUID versão 4.
 *
 * <p>É uma falha publicada porque o identificador da organização faz parte de toda rota restrita a
 * uma: quem chama precisa saber que a requisição, como está escrita, nunca pode dar certo. O texto
 * é constante de propósito. Ele não repete o valor recusado nem diz se alguma organização existe,
 * então a resposta é a mesma para toda entrada malformada.
 */
public final class InvalidTenantIdException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.invalid_identifier");

  /** Só {@link TenantId} decide que um identificador é inválido. */
  InvalidTenantIdException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The tenant identifier must be a UUID version 4.");
  }
}
