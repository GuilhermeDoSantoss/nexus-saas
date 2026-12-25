package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A status change the state machine does not allow ({@link TaskStatus}, {@code GOV-05}), whatever
 * the caller's role: for example {@code TODO → DONE}, or any change out of {@code CANCELED}.
 * Answered as {@code 409 Conflict}: the request is well formed and may be allowed to the caller,
 * but the task's current status does not accept it. Nothing changes.
 */
public final class InvalidTaskTransitionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.invalid_transition");

  /** Only {@link Task} decides this. */
  InvalidTaskTransitionException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The task cannot move from its current status to the one requested.");
  }
}
