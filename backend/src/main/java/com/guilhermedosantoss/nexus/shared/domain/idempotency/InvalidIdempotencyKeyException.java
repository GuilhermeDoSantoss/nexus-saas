package com.guilhermedosantoss.nexus.shared.domain.idempotency;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.io.Serial;

/**
 * The {@code Idempotency-Key} header is present but is not an acceptable key.
 *
 * <p>The code keeps the name it was published with, when the only creation that took a key was the
 * provisioning of an organization: clients match on it, and one header has one code.
 */
public final class InvalidIdempotencyKeyException extends NexusException {

  @Serial private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("provisioning.invalid_idempotency_key");

  InvalidIdempotencyKeyException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The Idempotency-Key header must have 16 to 128 letters, digits, '-' or '_'.");
  }
}
