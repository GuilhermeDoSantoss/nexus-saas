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
  /** The provider shows that no money will come: the payment is finished, and the plan is as is. */
  CLOSED_UNPAID,
  /**
   * Nothing new: the provider knows nothing yet or did not answer, or what it shows was already
   * recorded.
   */
  UNCHANGED,
  /**
   * The provider shows as refused or canceled a payment that is confirmed here. It is either the
   * answer to an older question or the money leaving, and the two cannot be told apart. Nothing
   * changes and nothing is recorded: whoever asked reports it, because a reversal is treated by a
   * person (ADR-012).
   */
  CONTRADICTED
}
