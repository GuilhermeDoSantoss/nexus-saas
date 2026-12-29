package com.guilhermedosantoss.nexus.shared.domain.money;

import java.util.Currency;
import java.util.Objects;

/**
 * A positive amount of money, in whole cents of one currency.
 *
 * <p><b>Why an integer number of cents.</b> A binary fraction cannot hold 49.90 exactly, and an
 * amount that is almost the price is not the price: what was charged and what was received are
 * compared for equality, never with a tolerance. No constructor takes a {@code float}, a {@code
 * double} or a text to be parsed.
 *
 * <p><b>Why never zero.</b> Nothing in the product charges, pays or returns nothing. A plan that
 * costs nothing has no price, instead of a price of zero, so a charge of zero cannot be built by
 * accident.
 *
 * <p><b>Why the currency is part of the value.</b> The product only charges in Brazilian real
 * ({@link #brl}), but the amount that a provider reports is its word, not ours. Holding its
 * currency makes 4990 cents of anything else a different amount, which the comparison refuses,
 * instead of an amount that looks right.
 *
 * @param cents how many cents, always positive
 * @param currency the currency they are cents of
 */
public record Money(long cents, Currency currency) {

  /** The only currency the product charges in. */
  public static final Currency BRL = Currency.getInstance("BRL");

  public Money {
    Objects.requireNonNull(currency, "currency");
    if (cents <= 0) {
      throw new IllegalArgumentException("An amount of money is a positive number of cents");
    }
  }

  /** So many cents of Brazilian real. */
  public static Money brl(long cents) {
    return new Money(cents, BRL);
  }
}
