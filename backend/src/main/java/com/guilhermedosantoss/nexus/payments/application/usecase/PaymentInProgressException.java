package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The organization has a charge whose result nobody knows yet, or that changed while this request
 * was looking at it (ADR-007, section 5). Another one could charge twice, so it is refused until
 * the first has a result. Answered as {@code 409}; nothing was charged by this request.
 */
public final class PaymentInProgressException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.in_progress");

  public PaymentInProgressException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "Another charge of the organization is still being processed. Wait for its result.");
  }
}
