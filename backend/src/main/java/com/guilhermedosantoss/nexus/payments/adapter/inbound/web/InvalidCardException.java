package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O cartão não veio cifrado, ou o nome do portador não é um nome ({@code PAY-08}). O detalhe é
 * constante, e não diz qual dos dois: o que foi enviado pode ser um cartão em claro.
 */
final class InvalidCardException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_card");

  InvalidCardException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The card must be encrypted by the page, with the name of its holder: up to 30 letters,"
            + " without digits.");
  }
}
