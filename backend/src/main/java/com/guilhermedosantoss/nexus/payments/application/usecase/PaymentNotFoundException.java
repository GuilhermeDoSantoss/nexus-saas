package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * No payment of the organization of the route has this identifier. The same answer when it exists
 * in another organization (Row-Level Security hides it), so that nobody can find out which
 * identifiers exist. Answered as {@code 404}; the detail is constant.
 */
public final class PaymentNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.not_found");

  public PaymentNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The payment was not found.");
  }
}
