package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;
import java.util.Optional;

/**
 * The payment that the provider should be asked about ({@code PAY-04}). It carries nothing that a
 * notification or a browser said about the money: what they say is not evidence.
 *
 * @param context the organization of the payment, found through the payment itself and never taken
 *     from the message that started this. The identity in it is not the author of what happens: the
 *     audit trail names the platform
 * @param paymentId the payment
 * @param located the charge that somebody says is the one of this payment, for a payment that does
 *     not know its own. It says what to ask about, and never what happened: only the provider's
 *     answer ties the charge to the payment
 */
public record ConfirmPaymentCommand(
    TenantContext context, PaymentId paymentId, Optional<ProviderReference> located) {

  public ConfirmPaymentCommand {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(located, "located");
  }

  /** The payment knows its charge, or nobody does. */
  public ConfirmPaymentCommand(TenantContext context, PaymentId paymentId) {
    this(context, paymentId, Optional.empty());
  }
}
