package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A revocation was asked for a membership that is already revoked. A conflict, not a silent no-op,
 * so a duplicated command is visible. The detail never names the person or the organization.
 */
public final class MembershipAlreadyRevokedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.membership_already_revoked");

  /** Only {@link Membership} decides this. */
  MembershipAlreadyRevokedException() {
    super(CODE, ErrorCategory.CONFLICT, "The membership is already revoked.");
  }
}
