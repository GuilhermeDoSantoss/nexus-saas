package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The body has a field that a purchase does not accept (PAY-03, {@code GOV-19}). The detail does
 * not say which: a name can also carry what should never have been sent.
 */
final class UnexpectedPaymentFieldException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("payment.unexpected_field");

  UnexpectedPaymentFieldException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The request has a field that a purchase does not accept. Send only the plan and the"
            + " method, and never the data of a card.");
  }
}
