package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A project description supplied from outside breaks the rule of {@link ProjectDescription}.
 *
 * <p>The detail is constant: it states the rule and never repeats the rejected value, which is
 * customer input and may carry anything.
 */
public final class InvalidProjectDescriptionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("project.invalid_description");

  /** Only {@link ProjectDescription} decides this. */
  InvalidProjectDescriptionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The project description must have at most 2000 characters, without control or text direction characters other than line breaks.");
  }
}
