package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Quem aceita já é um membro ativo da organização do convite ({@code ACC-04}). Nada muda: o convite
 * continua pendente, e a membership mantém o papel dela.
 */
public final class InvitationAlreadyMemberException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.already_member");

  public InvitationAlreadyMemberException() {
    super(CODE, ErrorCategory.CONFLICT, "You are already a member of this organization.");
  }
}
