package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A requested role is not one of the five roles ({@code ACC-02}). The detail lists the accepted
 * names, which are public, and never repeats the rejected value.
 */
public final class InvalidMembershipRoleException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_member_role");

  /** Only {@link MembershipRole} decides this. */
  InvalidMembershipRoleException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The role must be one of OWNER, ADMIN, MANAGER, MEMBER or VIEWER.");
  }
}
