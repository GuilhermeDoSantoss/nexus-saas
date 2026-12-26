package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The caller is entitled to the organization, as an active member or as a service principal linked
 * to it ({@code IAM-05}), but the organization is suspended ({@code GOV-15}).
 *
 * <p>Suspension blocks every business operation of the tenant, reads and writes, for every role and
 * every linked service principal. It is not a role decision; it is reported as access denied with
 * its own stable code, not as "not found": the caller is a member or holds a link, so the existence
 * of the organization is no secret to it, and it needs to know why it cannot work. Only active
 * members and linked service principals ever receive this answer, so it reveals nothing to anybody
 * else.
 */
public final class TenantSuspendedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Published in the error catalogue. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.suspended");

  public TenantSuspendedException() {
    super(CODE, ErrorCategory.ACCESS_DENIED, "The organization is suspended.");
  }
}
