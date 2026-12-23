package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * No invitation with this identifier in the organization of the request ({@code ACC-03}); one of
 * another organization is equally not found.
 */
public final class InvitationNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.not_found");

  public InvitationNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The invitation was not found.");
  }
}
