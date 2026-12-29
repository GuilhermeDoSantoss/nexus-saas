package com.guilhermedosantoss.nexus.entitlements.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Objects;

/**
 * What the paid plan costs an organization at this moment, as the catalog says ({@code GOV-38}).
 *
 * <p>This is how a price reaches the module that charges it: read by the server, inside the
 * transaction that records the purchase, and never taken from the request.
 *
 * @param price the amount of one payment
 * @param periodDays how many days one payment buys
 * @param offeredAt the instant of the database at which the offer was read, for the deadlines that
 *     the purchase starts counting
 */
public record PlanOffer(Money price, int periodDays, Instant offeredAt) {

  public PlanOffer {
    Objects.requireNonNull(price, "price");
    Objects.requireNonNull(offeredAt, "offeredAt");
  }
}
