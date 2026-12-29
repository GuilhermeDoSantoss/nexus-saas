package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Objects;

/**
 * What the organization is buying, as the catalog said when the purchase began: which plan, for how
 * much and for how long.
 *
 * <p>A copy, on purpose. A charge that is open when the catalog changes keeps the price that was
 * shown to the person who accepted it, and the period it buys. The values come from the catalog
 * through {@code entitlements}, never from the request.
 *
 * @param plan the plan bought
 * @param price the exact amount to receive, in Brazilian real
 * @param periodDays how many days the payment buys, always positive
 */
public record PurchaseTerms(PaidPlan plan, Money price, int periodDays) {

  public PurchaseTerms {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(price, "price");
    if (!Money.BRL.equals(price.currency())) {
      throw new IllegalArgumentException("The product only charges in Brazilian real");
    }
    if (periodDays <= 0) {
      throw new IllegalArgumentException("A payment buys at least one day");
    }
  }
}
