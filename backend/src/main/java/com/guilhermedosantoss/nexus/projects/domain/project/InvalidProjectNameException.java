package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A project name supplied from outside breaks the rule of {@link ProjectName}.
 *
 * <p>The detail is constant: it states the rule and never repeats the rejected value, which is
 * customer input and may carry anything.
 */
public final class InvalidProjectNameException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("project.invalid_name");

  /** Only {@link ProjectName} decides this. */
  InvalidProjectNameException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The project name must have 1 to 150 characters, without control or text direction characters.");
  }
}
