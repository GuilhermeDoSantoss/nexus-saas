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
 * <p>The two charges below only say what to ask about, and never what happened: the provider's
 * answer is what ties a charge to the payment.
 *
 * @param context the organization of the payment, found through the payment itself and never taken
 *     from the message that started this. The identity in it is not the author of what happens: the
 *     audit trail names the platform
 * @param paymentId the payment
 * @param located the charge that a person says is the one of this payment, for a payment that does
 *     not know its own; ignored by one that does
 * @param notified a charge that the provider itself announced ({@code PAY-05}). It is asked about
 *     whatever the payment already knows: a second charge of the same payment is somebody's money
 *     too, and one that is confirmed here may have changed there
 * @param mayHaveAnotherCharge whether the provider announced a charge that may be the one of this
 *     payment, and did not answer about it. The time to pay a Pix does not decide anything then:
 *     its money may be there
 */
public record ConfirmPaymentCommand(
    TenantContext context,
    PaymentId paymentId,
    Optional<ProviderReference> located,
    Optional<ProviderReference> notified,
    boolean mayHaveAnotherCharge) {

  public ConfirmPaymentCommand {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(located, "located");
    Objects.requireNonNull(notified, "notified");
  }

  /** The payment knows its charge, or nobody does. */
  public ConfirmPaymentCommand(TenantContext context, PaymentId paymentId) {
    this(context, paymentId, Optional.empty(), Optional.empty(), false);
  }

  /** The charge of the payment, which may only be known by what a person said. */
  public static ConfirmPaymentCommand aboutItsCharge(
      TenantContext context,
      PaymentId paymentId,
      Optional<ProviderReference> located,
      boolean mayHaveAnotherCharge) {
    return new ConfirmPaymentCommand(
        context, paymentId, located, Optional.empty(), mayHaveAnotherCharge);
  }

  /** The charge that the provider announced. */
  public static ConfirmPaymentCommand aboutTheAnnounced(
      TenantContext context, PaymentId paymentId, ProviderReference charge) {
    return new ConfirmPaymentCommand(
        context, paymentId, Optional.empty(), Optional.of(charge), false);
  }
}
