package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * What Nexus concluded about a charge, and the transitions between conclusions ({@code GOV-05}). A
 * payment is born {@link #CREATED}, before the provider is called.
 *
 * <pre>
 * CREATED          → AWAITING_PAYMENT, PROCESSING, DECLINED, CANCELED
 * AWAITING_PAYMENT → PROCESSING, CONFIRMED, DECLINED, EXPIRED, CANCELED
 * PROCESSING       → AWAITING_PAYMENT, CONFIRMED, DECLINED, EXPIRED, CANCELED
 * CONFIRMED, DECLINED, EXPIRED, CANCELED → (terminal)
 * </pre>
 *
 * <p>Two absences are deliberate. There is no {@code CREATED → CONFIRMED}: even a card approved in
 * the very answer that created the charge goes through {@link #PROCESSING} and through the check of
 * what the provider shows, so there is a single way to a confirmed payment. There is no {@code
 * CREATED → EXPIRED}: a payment that never heard from the provider has an unknown result, and it
 * says so ({@link #PROCESSING}) before any deadline can close it.
 *
 * <p>The table is the single source of the rule; the names are the ones the API and the database
 * use. Changing it changes when an organization gets what it paid for, so it is fixed by a test of
 * the 49 pairs.
 */
public enum PaymentStatus {
  /** Registered here; the provider has not answered yet. */
  CREATED,
  /** A Pix that exists at the provider and that nobody has paid yet. */
  AWAITING_PAYMENT,
  /** The result is not known: the provider is still working on it, or its answer was lost. */
  PROCESSING,
  /** The provider was asked and showed the exact amount as received. The only one that buys. */
  CONFIRMED,
  /** Refused by the provider or by the bank of the card. */
  DECLINED,
  /** A Pix whose deadline passed without payment. */
  EXPIRED,
  /** Given up by the organization, or canceled at the provider, before being paid. */
  CANCELED;

  private static final Map<PaymentStatus, Set<PaymentStatus>> NEXT =
      new EnumMap<>(PaymentStatus.class);

  static {
    NEXT.put(CREATED, EnumSet.of(AWAITING_PAYMENT, PROCESSING, DECLINED, CANCELED));
    NEXT.put(AWAITING_PAYMENT, EnumSet.of(PROCESSING, CONFIRMED, DECLINED, EXPIRED, CANCELED));
    NEXT.put(PROCESSING, EnumSet.of(AWAITING_PAYMENT, CONFIRMED, DECLINED, EXPIRED, CANCELED));
    NEXT.put(CONFIRMED, EnumSet.noneOf(PaymentStatus.class));
    NEXT.put(DECLINED, EnumSet.noneOf(PaymentStatus.class));
    NEXT.put(EXPIRED, EnumSet.noneOf(PaymentStatus.class));
    NEXT.put(CANCELED, EnumSet.noneOf(PaymentStatus.class));
  }

  /**
   * Whether a payment in this status may move to {@code next}. Staying in the same status is not a
   * transition and is never allowed here; callers treat it as no change.
   */
  public boolean allowsTransitionTo(PaymentStatus next) {
    return NEXT.get(this).contains(next);
  }

  /**
   * Whether no transition leaves this status. While a payment is not terminal it is the one open
   * charge of its organization, and no other may be created beside it.
   */
  public boolean isTerminal() {
    return NEXT.get(this).isEmpty();
  }
}
