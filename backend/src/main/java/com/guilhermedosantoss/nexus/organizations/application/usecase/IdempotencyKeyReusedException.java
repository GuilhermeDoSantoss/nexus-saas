package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.io.Serial;

/**
 * A mesma pessoa enviou a mesma chave de idempotência com outro nome ou slug. A primeira requisição
 * vale; a segunda é recusada sem revelar o que a primeira criou.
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
