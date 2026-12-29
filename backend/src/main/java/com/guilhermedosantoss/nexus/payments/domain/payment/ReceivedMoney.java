package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Objects;

/**
 * What the provider showed as received for one charge, when it was asked with our credentials.
 *
 * <p>This is the only evidence that settles a payment ({@link Payment#settle}). It is never built
 * from a notification, from the browser or from the answer to the creation of the charge: a
 * notification only says that it is time to ask.
 *
 * <p>It carries both ends of the link between a charge there and a payment here. Every charge costs
 * the same, so the amount would not tell one customer's money from another's.
 *
 * @param payment our own identifier, as the provider shows it on the charge, and not as the caller
 *     already knew it
 * @param reference the charge the provider answered about
 * @param amount how much it shows as received, in the currency it says
 */
public record ReceivedMoney(PaymentId payment, ProviderReference reference, Money amount) {

  public ReceivedMoney {
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(reference, "reference");
    Objects.requireNonNull(amount, "amount");
  }
}
