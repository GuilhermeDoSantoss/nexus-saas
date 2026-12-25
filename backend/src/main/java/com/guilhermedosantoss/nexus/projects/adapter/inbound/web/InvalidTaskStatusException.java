package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The status sent in a task change is not one of the five states of GOV-05, spelled exactly
 * (TSK-03). Constant detail; the rejected value is never echoed.
 */
final class InvalidTaskStatusException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_status");

  InvalidTaskStatusException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The status must be TODO, IN_PROGRESS, BLOCKED, DONE or CANCELED.");
  }
}
