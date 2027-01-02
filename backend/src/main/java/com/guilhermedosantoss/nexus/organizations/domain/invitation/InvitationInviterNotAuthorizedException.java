package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Quem enviou o convite não tem mais um papel que possa conceder o papel convidado, ou não é mais
 * membro ({@code ACC-04}). A recusa é o padrão: um convite leva a autoridade de quem convidou,
 * conferida de novo na hora do uso, então quem foi removido ou rebaixado não pode deixar ninguém
 * entrar.
 */
public final class InvitationInviterNotAuthorizedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.inviter_not_authorized");

  public InvitationInviterNotAuthorizedException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This invitation can no longer be accepted. Ask a current administrator for a new one.");
  }
}
