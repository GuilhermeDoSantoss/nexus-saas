package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Não há convite com este identificador na organização da requisição ({@code ACC-03}); um de outra
 * organização também não é encontrado.
 */
public final class InvitationNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.not_found");

  public InvitationNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The invitation was not found.");
  }
}
