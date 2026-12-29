package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The method sent is not one of the three of the product, spelled exactly (PAY-03). Constant
 * detail; the rejected value is never echoed.
 */
final class InvalidPaymentMethodException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_method");

  InvalidPaymentMethodException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The method must be PIX, DEBIT_CARD or CREDIT_CARD.");
  }
}
