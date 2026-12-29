package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A request to read one payment of the organization.
 *
 * @param access the resolved access of whoever asks
 * @param paymentId which payment
 */
public record GetPaymentQuery(TenantAccess access, PaymentId paymentId) {

  public GetPaymentQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(paymentId, "paymentId");
  }
}
