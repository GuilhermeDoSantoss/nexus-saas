package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Removing or demoting this member would leave the organization without an active OWNER ({@code
 * ACC-02}). A conflict with the current state: once another member is made OWNER, the same request
 * succeeds. The detail names neither the person nor the organization.
 */
public final class LastOwnerException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.last_owner");

  /** Only {@link OwnerContinuity} decides this. */
  LastOwnerException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization must keep at least one active owner; make another member owner first.");
  }
}
