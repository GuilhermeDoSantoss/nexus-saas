package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Nenhum pagamento da organização da rota tem este identificador. A resposta é a mesma quando ele
 * existe em outra organização (o Row-Level Security o esconde), para ninguém conseguir descobrir
 * quais identificadores existem. Respondida como {@code 404}; o detalhe é constante.
 */
public final class PaymentNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.not_found");

  public PaymentNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The payment was not found.");
  }
}
