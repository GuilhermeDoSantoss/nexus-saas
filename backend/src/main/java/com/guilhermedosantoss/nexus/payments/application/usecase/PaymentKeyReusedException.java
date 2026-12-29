package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The key already started another purchase in this organization, of another plan or with another
 * method. Answering with that payment would tell the client that what it has just asked for was
 * done. Answered as {@code 409}; nothing was charged.
 */
public final class PaymentKeyReusedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("payment.idempotency_key_reused");

  public PaymentKeyReusedException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This Idempotency-Key was already used for a different purchase. Use a new key.");
  }
}
