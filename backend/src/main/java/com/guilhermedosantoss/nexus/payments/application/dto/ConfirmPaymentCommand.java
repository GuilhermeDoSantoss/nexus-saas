package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * The payment that the provider should be asked about ({@code PAY-04}). It carries nothing that a
 * notification or a browser said about the money: what they say is not evidence.
 *
 * @param context the organization of the payment, found through the payment itself and never taken
 *     from the message that started this. The identity in it is not the author of what happens: the
 *     audit trail names the platform
 * @param paymentId the payment
 */
public record ConfirmPaymentCommand(TenantContext context, PaymentId paymentId) {

  public ConfirmPaymentCommand {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(paymentId, "paymentId");
  }
}
