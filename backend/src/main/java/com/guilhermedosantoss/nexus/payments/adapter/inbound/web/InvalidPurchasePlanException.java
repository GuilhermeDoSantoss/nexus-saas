package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O plano enviado não é um que se venda, escrito exatamente assim (PAY-03). FREE é um plano, mas
 * ninguém o compra. O detalhe é constante; o valor recusado nunca é repetido.
 */
final class InvalidPurchasePlanException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_plan");

  InvalidPurchasePlanException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The plan must be PRO.");
  }
}
