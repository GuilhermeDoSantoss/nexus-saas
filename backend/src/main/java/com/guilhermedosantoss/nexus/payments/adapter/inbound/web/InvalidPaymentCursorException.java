package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O {@code cursor} não é um que a API emitiu para o histórico de pagamentos desta organização
 * ({@code PAY-10}, FR-API-04): malformado, editado, de outra lista, ou emitido ao listar outra
 * organização. O detalhe é constante; o valor recusado nunca é repetido.
 */
final class InvalidPaymentCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_cursor");

  InvalidPaymentCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
