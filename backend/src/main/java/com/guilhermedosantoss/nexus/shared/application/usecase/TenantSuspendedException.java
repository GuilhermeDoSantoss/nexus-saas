package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The identity is an active member of the organization, but the organization is suspended ({@code
 * GOV-15}).
 *
 * <p>Suspension blocks every business operation of the tenant, reads and writes, for every role. It
 * is reported as access denied with its own stable code, not as "not found": the caller is a
 * member, so the existence of the organization is no secret to it, and it needs to know why it
 * cannot work. Only active members ever receive this answer, so it reveals nothing to anybody else.
 */
public final class TenantSuspendedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Published in the error catalogue. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.suspended");

  public TenantSuspendedException() {
    super(CODE, ErrorCategory.ACCESS_DENIED, "The organization is suspended.");
  }
}
