package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O meio enviado não é um dos três do produto, escrito exatamente assim (PAY-03). O detalhe é
 * constante; o valor recusado nunca é repetido.
 */
final class InvalidPaymentMethodException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_method");

  InvalidPaymentMethodException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The method must be PIX, DEBIT_CARD or CREDIT_CARD.");
  }
}
