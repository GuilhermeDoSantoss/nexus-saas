package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.util.Objects;
import java.util.Optional;

/**
 * What the platform takes from a notification of the payment provider ({@code PAY-05}): which
 * charge to ask about, and nothing else.
 *
 * <p>What is missing is on purpose. The status and the amount that the message brings are not
 * evidence (ADR-007, section 6), the data of the payer has no use here ({@code GOV-19}), and there
 * is no organization in it, because the message could name any ({@code FR-PAY-14}).
 *
 * @param charge the charge, as the provider names it
 * @param payment our own identifier, as the provider returned it; empty when the message brings
 *     none, or something that this platform could not have sent
 */
public record PaymentNotification(ProviderReference charge, Optional<PaymentId> payment) {

  public PaymentNotification {
    Objects.requireNonNull(charge, "charge");
    Objects.requireNonNull(payment, "payment");
  }
}
