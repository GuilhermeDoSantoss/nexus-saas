package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The change was made from a version of the organization that is no longer the stored one ({@code
 * ORG-03}): someone else changed it first, or the precondition sent does not name the current
 * version. Nothing was written. The caller reads the organization again, sees the current name and
 * version, and decides whether to repeat the change.
 *
 * <p>Answered as {@code 412 Precondition Failed}: the {@code If-Match} precondition evaluated false
 * (RFC 9110). The detail never says what the other change was.
 */
public final class StaleOrganizationVersionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.version_mismatch");

  public StaleOrganizationVersionException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_FAILED,
        "The organization was changed since it was read; read it again before changing it.");
  }
}
