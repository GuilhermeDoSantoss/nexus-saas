package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The change was made from a version of the task that is no longer the stored one (TSK-03): someone
 * else changed it first (another update, an unassignment caused by a role change or a departure),
 * or the precondition names no current version. Nothing was written. Answered as {@code 412}; the
 * detail never says what the other change was.
 */
public final class StaleTaskVersionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.version_mismatch");

  public StaleTaskVersionException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_FAILED,
        "The task was changed since it was read; read it again before changing it.");
  }
}
