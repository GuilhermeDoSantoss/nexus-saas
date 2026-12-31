package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O produto aceita este meio, mas o provedor deste ambiente não cobra por ele ({@code PAY-07}). É
 * recusado antes de qualquer coisa ser gravada ou pedida ao provedor: um pagamento por um meio que
 * ninguém processa bloquearia a organização sem nunca poder ser pago.
 */
public final class PaymentMethodUnavailableException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.method_unavailable");

  public PaymentMethodUnavailableException() {
    super(
        CODE,
        ErrorCategory.RULE_VIOLATION,
        "This payment method is not available in this environment. This request charged nothing.");
  }
}
