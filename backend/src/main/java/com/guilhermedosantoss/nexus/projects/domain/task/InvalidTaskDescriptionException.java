package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/** A task description that breaks the rule of {@link TaskDescription}; answered as {@code 400}. */
public final class InvalidTaskDescriptionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.invalid_description");

  /** Only {@link TaskDescription} decides this. */
  InvalidTaskDescriptionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The task description must have 1 to 2000 characters, without control or text direction characters other than line breaks.");
  }
}
