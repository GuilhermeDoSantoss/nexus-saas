package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import java.util.Objects;

/**
 * What the provider shows about one charge when it is asked with our credentials ({@link
 * PaymentGateway#findCharge}). This, and not a notification or the browser, is what a payment is
 * decided on (ADR-007, section 6).
 */
public sealed interface ChargeObservation {

  /**
   * Money was received. Whether it settles the payment is for the domain to say, after comparing
   * the owner, the charge, the amount and the currency.
   *
   * @param received what the provider shows as received, and for which payment of ours
   */
  record Paid(ReceivedMoney received) implements ChargeObservation {

    public Paid {
      Objects.requireNonNull(received, "received");
    }
  }

  /** Not paid yet: a Pix waits for the payer, or a card is under analysis. */
  record Pending() implements ChargeObservation {}

  /** The provider or the bank refused the charge. */
  record Declined() implements ChargeObservation {}

  /** The provider closed the charge without money, which is also how an unpaid Pix ends there. */
  record Canceled() implements ChargeObservation {}

  /**
   * Nothing was learned: no answer, an answer that could not be understood, a status that this
   * platform does not know, or a charge that the provider does not find. The payment stays as it
   * is; approval is never presumed.
   */
  record Unknown() implements ChargeObservation {}
}
