package com.guilhermedosantoss.nexus.payments.domain.payment;

/** Why money that did arrive does not settle its charge ({@code GOV-39}). */
public enum DivergenceReason {
  /**
   * The charge was already closed here without payment ({@link PaymentStatus#DECLINED}, {@link
   * PaymentStatus#EXPIRED} or {@link PaymentStatus#CANCELED}): for example, a Pix paid after the
   * organization gave it up for a card. Activating a period that nobody is expecting any more could
   * give away, or charge twice for, the same days.
   */
  LATE_PAYMENT,
  /** The amount or the currency received is not the one charged, whether less or more. */
  AMOUNT_MISMATCH,
  /**
   * The provider made a second charge for the same payment, and this money is of the one that the
   * payment does not follow. The creation is repeated with the same idempotency key when its answer
   * is lost, and it is not proven yet that the provider never makes two (ADR-007, section 3).
   */
  ANOTHER_CHARGE,
  /**
   * The charge is in order and is confirmed, but the organization already had a paid period in
   * force. {@link Payment#settle} never answers it, because a payment does not know the plan: the
   * reason is given by the confirmation, when no period could be started.
   */
  DUPLICATE_PAYMENT
}
