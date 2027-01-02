package com.guilhermedosantoss.nexus.shared.domain.idempotency;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.io.Serial;

/**
 * O cabeçalho {@code Idempotency-Key} está presente, mas não é uma chave aceitável.
 *
 * <p>O código mantém o nome com que foi publicado, de quando a única criação que recebia uma chave
 * era a de uma organização: os clientes o comparam, e um cabeçalho tem um código só.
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
