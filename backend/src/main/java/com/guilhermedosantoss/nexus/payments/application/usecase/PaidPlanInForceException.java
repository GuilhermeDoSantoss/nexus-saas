package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A organização já tem um período pago em vigor, e o produto não vende renovação antecipada
 * (ADR-012, FR-PAY-09). Respondida como {@code 409}, antes de qualquer chamada ao provedor.
 */
public final class PaidPlanInForceException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.plan_already_in_force");

  public PaidPlanInForceException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization already has a paid plan in force. Nothing was charged.");
  }
}
