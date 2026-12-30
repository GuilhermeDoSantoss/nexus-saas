package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The {@code cursor} is not one the API issued for the payment history of this organization ({@code
 * PAY-10}, FR-API-04): malformed, edited, of another list, or issued while listing another
 * organization. Constant detail; the rejected value is never echoed.
 */
final class InvalidPaymentCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_cursor");

  InvalidPaymentCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
