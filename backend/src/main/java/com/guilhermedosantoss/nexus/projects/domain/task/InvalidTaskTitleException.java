package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/** A task title that breaks the rule of {@link TaskTitle}; answered as {@code 400}. */
public final class InvalidTaskTitleException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.invalid_title");

  /** Only {@link TaskTitle} decides this. */
  InvalidTaskTitleException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The task title must have 1 to 150 characters, without control or text direction characters.");
  }
}
