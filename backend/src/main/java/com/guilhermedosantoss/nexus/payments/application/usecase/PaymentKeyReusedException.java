package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A chave já começou outra compra nesta organização, de outro plano ou com outro meio. Responder
 * com aquele pagamento diria ao cliente que o que ele acabou de pedir foi feito. Respondida como
 * {@code 409}; nada foi cobrado.
 */
public final class PaymentKeyReusedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("payment.idempotency_key_reused");

  public PaymentKeyReusedException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This Idempotency-Key was already used for a different purchase. Use a new key.");
  }
}
