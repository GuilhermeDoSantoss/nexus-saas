package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * A payment that is due to be asked about at the provider ({@code PAY-06}). It comes from the
 * platform's own data and from nowhere else: the organization in it is entered without checking who
 * is asking.
 */
public record DuePayment(TenantId tenantId, PaymentId paymentId) {

  public DuePayment {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(paymentId, "paymentId");
  }
}
