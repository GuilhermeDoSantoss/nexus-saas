package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The {@code cursor} of a project list, or of a project's member list, is not one the API issued
 * for this organization and list (PRJ-02, PRJ-05, FR-API-04): malformed, edited, of another list,
 * or issued while listing another organization or project. Constant detail; the rejected value is
 * never echoed.
 */
final class InvalidProjectCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("project.invalid_cursor");

  InvalidProjectCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
