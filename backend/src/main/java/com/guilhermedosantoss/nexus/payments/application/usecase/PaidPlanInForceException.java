package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The organization already has a paid period in force, and the product sells no renewal in advance
 * (ADR-012, FR-PAY-09). Answered as {@code 409}, before any call to the provider.
 */
public final class PaidPlanInForceException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.plan_already_in_force");

  public PaidPlanInForceException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization already has a paid plan in force. Nothing was charged.");
  }
}
