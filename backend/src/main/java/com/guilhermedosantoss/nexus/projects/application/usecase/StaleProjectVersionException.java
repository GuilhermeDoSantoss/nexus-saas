package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The change was made from a version of the project that is no longer the stored one (FR-PRJ-05):
 * someone else changed it first, or the precondition sent names no current version. Nothing was
 * written, no version moved and no event was recorded. The caller reads the project again, gets the
 * current details and {@code ETag}, and decides whether to repeat its change.
 *
 * <p>Answered as {@code 412 Precondition Failed}: the {@code If-Match} precondition evaluated false
 * (RFC 9110). The detail never says what the other change was.
 */
public final class StaleProjectVersionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("project.version_mismatch");

  public StaleProjectVersionException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_FAILED,
        "The project was changed since it was read; read it again before changing it.");
  }
}
