package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The provider was asked for the charge, and what it answered could not be stored. The payment
 * stays open and blocks another charge, which is the safe side of the doubt.
 *
 * <p>It exists because the general answer to an unavailable database says that nothing was changed,
 * and here that would be false: a charge may exist, and a card may have been charged. Repeating the
 * request with the same key is safe and shows the payment. Answered as {@code 503}; the cause goes
 * to the log with the correlation id.
 */
public final class ChargeResultNotStoredException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.result_not_stored");

  public ChargeResultNotStoredException(RuntimeException cause) {
    super(
        CODE,
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "The charge was requested, but its result could not be stored. Repeat the request with the"
            + " same Idempotency-Key to see the payment.",
        cause);
  }
}
