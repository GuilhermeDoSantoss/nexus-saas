package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 409 entitlements.quota_exceeded}: the organization has as many active projects as its plan
 * in force allows (FR-ENT-04). Nothing was created. A business refusal, never a technical failure:
 * a lock wait cut short or an unavailable database is answered {@code 503}, not this.
 *
 * <p>The detail names neither the plan nor any price: the stable code is what a client relies on to
 * explain the limit, and the plan and usage are read from their own endpoint (ENT-05).
 */
public final class ProjectQuotaExceededException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("entitlements.quota_exceeded");

  /** Only {@link ProjectQuota} decides this. */
  ProjectQuotaExceededException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization has reached the limit of active projects of its plan.");
  }
}
