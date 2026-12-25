package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The due date of a task is not a calendar date in ISO-8601 form ({@code YYYY-MM-DD}, GOV-13).
 * Constant detail; the rejected value is never echoed.
 */
final class InvalidTaskDueDateException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_due_date");

  InvalidTaskDueDateException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The due date must be a calendar date in the form YYYY-MM-DD.");
  }
}
