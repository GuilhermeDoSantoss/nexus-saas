package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The plan sent is not one that is sold, spelled exactly (PAY-03). FREE is a plan, but nobody buys
 * it. Constant detail; the rejected value is never echoed.
 */
final class InvalidPurchasePlanException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_plan");

  InvalidPurchasePlanException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The plan must be PRO.");
  }
}
