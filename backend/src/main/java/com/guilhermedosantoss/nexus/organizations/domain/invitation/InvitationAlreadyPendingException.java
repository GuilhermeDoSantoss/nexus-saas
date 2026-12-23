package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The organization already has a pending, unexpired invitation for this address ({@code ACC-03});
 * revoke it before inviting again. Enforced by the database (one pending per address), never by a
 * prior read.
 */
public final class InvitationAlreadyPendingException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.already_pending");

  public InvitationAlreadyPendingException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This address already has a pending invitation. Revoke it before inviting again.");
  }
}
