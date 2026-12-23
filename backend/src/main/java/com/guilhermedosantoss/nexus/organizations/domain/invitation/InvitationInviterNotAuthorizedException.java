package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The member who sent the invitation no longer holds a role that may grant the invited role, or is
 * no longer a member ({@code ACC-04}). Denied by default: an invitation carries its inviter's
 * authority, re-checked when it is used, so a removed or demoted inviter cannot let anyone in.
 */
public final class InvitationInviterNotAuthorizedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.inviter_not_authorized");

  public InvitationInviterNotAuthorizedException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This invitation can no longer be accepted. Ask a current administrator for a new one.");
  }
}
