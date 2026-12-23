package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The signed-in person has no e-mail address verified by the identity provider ({@code ACC-04},
 * {@code GOV-30}): no {@code email} claim, {@code email_verified} absent or false, or a session
 * opened before the provider sent them. Checked before the token is looked at, so it reveals
 * nothing about any invitation.
 */
public final class InvitationRecipientUnverifiedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("invitation.recipient_unverified");

  public InvitationRecipientUnverifiedException() {
    super(
        CODE,
        ErrorCategory.ACCESS_DENIED,
        "Your e-mail address must be verified by the identity provider to accept an invitation. Verify it and sign in again.");
  }
}
