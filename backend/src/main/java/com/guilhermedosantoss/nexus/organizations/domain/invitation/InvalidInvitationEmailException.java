package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/** O endereço do convite não é um endereço de e-mail utilizável ({@code ACC-03}). */
public final class InvalidInvitationEmailException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.invalid_email");

  public InvalidInvitationEmailException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The e-mail address of the invitation is not valid.");
  }
}
