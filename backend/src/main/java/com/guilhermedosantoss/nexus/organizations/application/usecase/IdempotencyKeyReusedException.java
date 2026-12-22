package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.io.Serial;

/**
 * The same person sent the same idempotency key with a different name or slug. The first request
 * stands; the second is refused without revealing what the first one created.
 */
public final class IdempotencyKeyReusedException extends NexusException {

  @Serial private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("provisioning.idempotency_key_reused");

  IdempotencyKeyReusedException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This Idempotency-Key was already used for a different request. Use a new key.");
  }
}
