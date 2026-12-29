package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A status change that the payment does not accept ({@link PaymentStatus}, {@code GOV-05}): giving
 * up a charge that is not waiting for the payer, refusing or canceling a confirmed payment, or
 * concluding anything about money or deadlines before the provider was heard. Answered as {@code
 * 409 Conflict}. Nothing changes.
 */
public final class InvalidPaymentTransitionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.invalid_transition");

  /** Only {@link Payment} decides this. */
  InvalidPaymentTransitionException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The payment cannot move from its current status to the one requested.");
  }
}
