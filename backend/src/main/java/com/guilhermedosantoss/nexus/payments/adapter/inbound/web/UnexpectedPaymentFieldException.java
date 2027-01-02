package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O corpo tem um campo que uma compra não aceita, ou um cartão numa compra por um meio que não o
 * usa (PAY-03, {@code GOV-19}). O detalhe não diz qual: um nome também pode carregar o que nunca
 * deveria ter sido enviado.
 */
final class UnexpectedPaymentFieldException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("payment.unexpected_field");

  UnexpectedPaymentFieldException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The request has a field that a purchase does not accept. Send only the plan, the"
            + " method, the document of the payer and, when paying by card, the card encrypted by"
            + " the page: never its number, expiry or security code.");
  }
}
