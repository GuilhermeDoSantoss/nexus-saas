package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The invitation is no longer pending: accepted, revoked or expired ({@code ACC-03}). Terminal
 * states never change.
 */
public final class InvitationNotPendingException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.not_pending");

  public InvitationNotPendingException() {
    super(CODE, ErrorCategory.CONFLICT, "The invitation is no longer pending.");
  }
}
