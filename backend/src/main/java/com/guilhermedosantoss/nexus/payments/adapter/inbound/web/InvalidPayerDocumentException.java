package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O documento enviado não é um CPF nem um CNPJ possível ({@code PAY-07}). O detalhe é constante: o
 * que foi enviado é o documento de alguém, ou quase, e nunca é repetido.
 */
final class InvalidPayerDocumentException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("payment.invalid_payer_document");

  InvalidPayerDocumentException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The document of the payer is not a CPF or a CNPJ.");
  }
}
