package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Uma mudança de status que o pagamento não aceita ({@link PaymentStatus}, {@code GOV-05}):
 * desistir de uma cobrança que não está esperando quem paga, recusar ou cancelar um pagamento
 * confirmado, ou concluir qualquer coisa sobre dinheiro ou prazo antes de ouvir o provedor.
 * Respondida como {@code 409 Conflict}. Nada muda.
 */
public final class InvalidPaymentTransitionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.invalid_transition");

  /** Só {@link Payment} decide isto. */
  InvalidPaymentTransitionException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The payment cannot move from its current status to the one requested.");
  }
}
