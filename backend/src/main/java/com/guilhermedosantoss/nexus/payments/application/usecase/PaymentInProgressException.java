package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A organização tem uma cobrança cujo resultado ninguém sabe ainda, ou que mudou enquanto esta
 * requisição a lia (ADR-007, seção 5). Outra poderia cobrar duas vezes, então é recusada até que a
 * primeira tenha um resultado. Respondida como {@code 409}; nada foi cobrado por esta requisição.
 */
public final class PaymentInProgressException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.in_progress");

  public PaymentInProgressException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "Another charge of the organization is still being processed. Wait for its result.");
  }
}
