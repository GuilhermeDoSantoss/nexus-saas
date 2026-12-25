package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The {@code cursor} of a task list is not one the API issued for this project and these filters
 * (TSK-02, FR-API-04): malformed, edited, of another list, project, filter or organization.
 * Constant detail; the rejected value is never echoed.
 */
final class InvalidTaskCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_cursor");

  InvalidTaskCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
