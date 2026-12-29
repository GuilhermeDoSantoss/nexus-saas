package com.guilhermedosantoss.nexus.payments.domain.payment;

/**
 * The ways of paying that the product accepts ({@code GOV-38}). The credit card is charged at once,
 * in a single amount.
 */
public enum PaymentMethod {
  PIX,
  DEBIT_CARD,
  CREDIT_CARD;

  /**
   * Whether the charge is handed to the payer, who has until a deadline to pay it: only a Pix,
   * whose code exists before anyone pays.
   *
   * <p>A card is different, and the difference is what keeps an organization from paying twice. Its
   * charge is made at the moment it is created, so there is nobody to wait for and no deadline
   * after which it certainly was not paid. A card whose result is unknown stays {@link
   * PaymentStatus#PROCESSING} until the provider is heard, however long that takes.
   */
  public boolean waitsForPayer() {
    return this == PIX;
  }
}
