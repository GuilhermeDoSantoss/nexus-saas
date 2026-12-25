package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A filter of the task list is not a task status or a canonical member identifier (TSK-02).
 * Constant detail; the rejected value is never echoed.
 */
final class InvalidTaskFilterException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_filter");

  InvalidTaskFilterException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The task filters must name a task status or a member identifier.");
  }
}
