package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Um pedido para ler um pagamento da organização.
 *
 * @param access o acesso já resolvido de quem pede
 * @param paymentId qual pagamento
 */
public record GetPaymentQuery(TenantAccess access, PaymentId paymentId) {

  public GetPaymentQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(paymentId, "paymentId");
  }
}
