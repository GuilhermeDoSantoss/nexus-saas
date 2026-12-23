package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The person accepting is already an active member of the invitation's organization ({@code
 * ACC-04}). Nothing changes: the invitation stays pending and the membership keeps its role.
 */
public final class InvitationAlreadyMemberException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.already_member");

  public InvitationAlreadyMemberException() {
    super(CODE, ErrorCategory.CONFLICT, "You are already a member of this organization.");
  }
}
