package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Um pagamento que está na hora de ser perguntado ao provedor ({@code PAY-06}). Vem dos dados da
 * própria plataforma e de nenhum outro lugar: entra-se na organização que ele traz sem conferir
 * quem está pedindo.
 */
public record DuePayment(TenantId tenantId, PaymentId paymentId) {

  public DuePayment {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(paymentId, "paymentId");
  }
}
