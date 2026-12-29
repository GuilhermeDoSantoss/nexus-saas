package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * This environment was started without a payment provider, which is the default: an installation
 * only sells after somebody configures how. Refused before anything is stored, so repeating the
 * request later is safe. Answered as {@code 503}; the rest of the platform works.
 */
public final class PurchasesUnavailableException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.purchases_unavailable");

  public PurchasesUnavailableException() {
    super(
        CODE,
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "Purchases are not available in this environment. This request charged nothing.");
  }
}
