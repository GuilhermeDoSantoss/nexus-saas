package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The cursor is not one this API issued for this organization's audit trail and these filters:
 * malformed, edited, or of another list (AUD-03, FR-API-04). Constant detail; the value is never
 * echoed.
 */
final class InvalidAuditCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("audit.invalid_cursor");

  InvalidAuditCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor was not issued for this audit trail and these filters.");
  }
}
