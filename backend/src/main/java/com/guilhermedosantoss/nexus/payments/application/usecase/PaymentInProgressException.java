package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A organização tem uma cobrança que ainda pode ser paga, ou que pode já ter sido: uma aberta por
 * outro método, que o provedor não mostra encerrada, ou uma que ele anunciou e pela qual ainda não
 * respondeu (ADR-007, seção 5). Outra poderia cobrar duas vezes, então é recusada até que se saiba.
 * Respondida como {@code 409}; nada foi cobrado por esta requisição.
 */
public final class PaymentInProgressException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.in_progress");

  public PaymentInProgressException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization has a charge that may still be paid, or may already have been. Nothing"
            + " was charged by this request.");
  }
}
