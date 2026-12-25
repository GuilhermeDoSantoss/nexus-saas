package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A filter of the audit trail query is not one of the closed shapes the trail stores, or the period
 * is not ISO-8601 instants with the end after the start (AUD-03). Constant detail; the rejected
 * value is never echoed.
 */
final class InvalidAuditFilterException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("audit.invalid_filter");

  InvalidAuditFilterException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The audit filters must be an action, a resource type, a resource identifier or an ISO-8601 period whose end follows its start.");
  }
}
