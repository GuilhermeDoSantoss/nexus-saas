package com.guilhermedosantoss.nexus.payments.application.dto;

import java.time.Instant;
import java.util.Objects;

/**
 * The money of a payment that bought a period, and that went back to the payer. The payment stays
 * {@code CONFIRMED}, because it was, and its period is suspended if it is still running (ADR-012).
 * A payment can have one of each kind.
 *
 * <p>A payment that was confirmed with another period in force bought nothing, and the return of
 * its money is not here: it is what was done about its divergence ({@link DivergentMoney}).
 *
 * @param kind which way it went back
 * @param recordedAt when an operator recorded it, which can be later than when it happened
 */
public record Reversal(Kind kind, Instant recordedAt) {

  public Reversal {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(recordedAt, "recordedAt");
  }

  /**
   * Which way. The other acts that an operator records about a payment are not of this kind: what
   * was done about a divergence is told with it, and finding the charge of a payment, or that there
   * is none, moves no money.
   */
  public enum Kind {
    /** It was returned to the payer, at the provider. */
    REFUND,
    /** The payer disputed it through their bank. */
    CHARGEBACK
  }
}
