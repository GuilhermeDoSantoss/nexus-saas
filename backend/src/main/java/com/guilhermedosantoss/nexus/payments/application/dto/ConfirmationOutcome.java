package com.guilhermedosantoss.nexus.payments.application.dto;

/** What asking the provider about a payment changed here ({@code PAY-04}). */
public enum ConfirmationOutcome {
  /** The payment is confirmed and the PRO period that it bought has begun. */
  ACTIVATED,
  /**
   * The payment is confirmed, and bought nothing: the organization already had a period in force.
   * The money is recorded as a divergence and has to go back ({@code GOV-39}).
   */
  CONFIRMED_WITHOUT_PERIOD,
  /** Money arrived that does not settle the payment. Recorded now, for a person to treat. */
  DIVERGENCE_RECORDED,
  /**
   * No money will come: the provider shows it, or the time to pay a Pix is over and nothing shows
   * it as paid. The payment is finished, and the plan is as is.
   */
  CLOSED_UNPAID,
  /**
   * There is an answer, and nothing new in it: the charge still waits, or what the provider shows
   * was already recorded.
   */
  UNCHANGED,
  /**
   * There is no answer: the provider gave none, or there is nothing to ask it by, or it is still
   * deciding a charge that nobody would look at again (a second one of the payment, or the one of a
   * payment that already ended). What happened to the money is as unknown as before, and somebody
   * has to ask again.
   */
  NOT_KNOWN,
  /**
   * The provider shows as refused or canceled a payment that is confirmed here. It is either the
   * answer to an older question or the money leaving, and the two cannot be told apart. Nothing
   * changes and nothing is recorded: it is written to the log where it is found, because a reversal
   * is treated by a person (ADR-012).
   */
  CONTRADICTED
}
