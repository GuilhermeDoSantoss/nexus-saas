package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Money that the provider received and that bought nothing ({@code GOV-39}), as the organization is
 * told about it. It did not settle its payment, or it did and a period was already in force ({@link
 * DivergenceReason#DUPLICATE_PAYMENT}): that payment is confirmed and started no period.
 *
 * @param reason why it bought nothing
 * @param received how much arrived, in the currency that the provider said
 * @param detectedAt when the platform found it, which can be later than when it was paid
 * @param treatment what a person did about it; empty while it waits for somebody
 */
public record DivergentMoney(
    DivergenceReason reason, Money received, Instant detectedAt, Optional<Treatment> treatment) {

  public DivergentMoney {
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(received, "received");
    Objects.requireNonNull(detectedAt, "detectedAt");
    Objects.requireNonNull(treatment, "treatment");
  }

  /** What an operator of the platform stated after solving it. The platform moves no money. */
  public enum Outcome {
    /** The money was returned to the payer, at the provider. */
    MONEY_RETURNED,
    /** There was none to return: for example, the provider had already returned it. */
    NOTHING_TO_RETURN
  }

  /**
   * The end of a divergence. By whom and under which request is of the platform's operation, and is
   * not told here.
   */
  public record Treatment(Outcome outcome, Instant treatedAt) {

    public Treatment {
      Objects.requireNonNull(outcome, "outcome");
      Objects.requireNonNull(treatedAt, "treatedAt");
    }
  }
}
