package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import java.util.Objects;

/**
 * What the provider shows about one charge when it is asked with our credentials ({@link
 * PaymentGateway#findCharge}). This, and not a notification or the browser, is what a payment is
 * decided on (ADR-007, section 6).
 */
public sealed interface ChargeObservation {

  /**
   * The provider knows the charge and says how it is.
   *
   * <p>Every answer names the payment of ours that the charge belongs to, as the provider shows it
   * and not as the caller believed. It is what lets a charge that somebody else pointed at, a
   * person or a notification, be tied to a payment, and what keeps one customer's refusal from
   * closing the payment of another.
   */
  sealed interface Answer extends ChargeObservation {

    /** The payment of ours that the provider shows the charge as belonging to. */
    PaymentId payment();
  }

  /**
   * Money was received. Whether it settles the payment is for the domain to say, after comparing
   * the owner, the charge, the amount and the currency.
   *
   * @param received what the provider shows as received, and for which payment of ours
   */
  record Paid(ReceivedMoney received) implements Answer {

    public Paid {
      Objects.requireNonNull(received, "received");
    }

    @Override
    public PaymentId payment() {
      return received.payment();
    }
  }

  /** Not paid yet: a Pix waits for the payer, or a card is under analysis. */
  record Pending(PaymentId payment) implements Answer {

    public Pending {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /** The provider or the bank refused the charge. */
  record Declined(PaymentId payment) implements Answer {

    public Declined {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /** The provider closed the charge without money, which is also how an unpaid Pix ends there. */
  record Canceled(PaymentId payment) implements Answer {

    public Canceled {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /**
   * Nothing was learned: no answer, an answer that could not be understood, a status that this
   * platform does not know, a charge that the provider does not find, or one that it does not show
   * as belonging to a payment of ours. The payment stays as it is; approval is never presumed.
   */
  record Unknown() implements ChargeObservation {}
}
