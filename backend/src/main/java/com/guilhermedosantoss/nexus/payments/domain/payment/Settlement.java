package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;

/**
 * What received money does to a payment ({@link Payment#settle}). A closed set, so that a caller
 * that switches over it and forgets one of the answers does not compile. It covers a payment that
 * already heard from the provider; before that, settling is refused.
 *
 * <p>A second <em>payment</em>, paid while the plan is already in force, is not one of the answers:
 * that charge is in order and is confirmed. Whether there is already a period is known by {@code
 * entitlements}, when the period is about to be created ({@code GOV-39}); the confirmation then
 * records the money with {@link DivergenceReason#DUPLICATE_PAYMENT}.
 */
public sealed interface Settlement {

  /**
   * The exact amount arrived for an open charge: the payment is now confirmed and buys its period.
   *
   * @param payment the payment, {@link PaymentStatus#CONFIRMED}
   */
  record Confirmed(Payment payment) implements Settlement {
    public Confirmed {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /**
   * The payment had already been confirmed with this money: a repeated notification, or the second
   * of two confirmations that ran at the same time. Nothing changes and nothing is activated again.
   */
  record AlreadyConfirmed() implements Settlement {}

  /**
   * Money arrived and does not fit the charge. The status stays as it is and nothing is activated;
   * the money is recorded with its reason, audited, and treated by a person ({@code GOV-39}).
   *
   * <p>The same money is reported again every time the provider is asked, and its reason may change
   * on the way: an open Pix paid with the wrong amount is late money once it expires. What
   * identifies it is what {@link ReceivedMoney} holds (payment, charge, amount and currency). The
   * caller records it once, with the first reason, and does not audit or alert again.
   *
   * @param reason why it does not fit
   * @param received the money, which is never discarded
   */
  record Divergent(DivergenceReason reason, ReceivedMoney received) implements Settlement {
    public Divergent {
      Objects.requireNonNull(reason, "reason");
      Objects.requireNonNull(received, "received");
    }
  }
}
