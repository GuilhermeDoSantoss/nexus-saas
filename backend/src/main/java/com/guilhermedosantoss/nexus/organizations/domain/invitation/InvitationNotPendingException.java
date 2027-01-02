package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O convite não está mais pendente: foi aceito, revogado ou venceu ({@code ACC-03}). Estados finais
 * nunca mudam.
 */
public final class InvitationNotPendingException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.not_pending");

  public InvitationNotPendingException() {
    super(CODE, ErrorCategory.CONFLICT, "The invitation is no longer pending.");
  }
}
