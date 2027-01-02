package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A organização já tem um convite pendente e dentro da validade para este endereço ({@code
 * ACC-03}); é preciso revogá-lo antes de convidar de novo. Quem impõe é o banco (um pendente por
 * endereço), nunca uma leitura feita antes.
 */
public final class InvitationAlreadyPendingException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.already_pending");

  public InvitationAlreadyPendingException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This address already has a pending invitation. Revoke it before inviting again.");
  }
}
