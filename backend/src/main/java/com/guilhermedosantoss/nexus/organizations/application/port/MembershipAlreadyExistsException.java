package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The identity already has a membership in this organization (active or revoked).
 *
 * <p>Part of the {@link MembershipRepository} contract: only the store can know it, through the
 * primary key {@code (tenant_id, identity_id)}. A revoked membership also counts: the only approved
 * way back is accepting a new invitation, which reactivates the same row ({@code ACC-04}) instead
 * of adding one, and silently creating a second link would erase the history of the first. The
 * detail never names the person or the organization.
 */
public final class MembershipAlreadyExistsException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.membership_already_exists");

  public MembershipAlreadyExistsException(Throwable cause) {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This person already has a membership in the organization.",
        cause);
  }
}
