package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Foi pedida uma mudança de situação para uma organização que já está na situação pedida.
 *
 * <p>O detalhe é constante: diz a regra e nunca repete um valor recebido.
 */
public final class InvalidOrganizationStatusTransitionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_status_transition");

  /** Só {@link Organization} decide isto. */
  InvalidOrganizationStatusTransitionException() {
    super(CODE, ErrorCategory.CONFLICT, "The organization is already in the requested state.");
  }
}
