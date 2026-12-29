package com.guilhermedosantoss.nexus.entitlements.domain.plan;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.util.Objects;

/**
 * What one payment of a paid plan costs and how long it lasts ({@code GOV-38}).
 *
 * <p>One payment buys one period: there is no renewal, no instalment and no proportional amount, so
 * a price and a number of days say everything. Like the limit of a plan, the values are only ever
 * restored from the catalog: this is what makes the backend, and never the browser, the one that
 * says how much is charged.
 *
 * @param price the amount of one payment
 * @param periodDays how many days it pays for, always positive
 */
public record PaidTerms(Money price, int periodDays) {

  public PaidTerms {
    Objects.requireNonNull(price, "price");
    if (periodDays <= 0) {
      throw new IllegalArgumentException("A payment buys at least one day");
    }
  }
}
