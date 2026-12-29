package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * How a request for a charge ended, seen from here ({@link PaymentGateway#requestCharge}).
 *
 * <p>Sealed, so that a new way of ending does not compile until every caller has decided what it
 * does to the payment. The distinction that matters most is between {@link NotCreated} and {@link
 * Unknown}: the first is a proof that no charge exists, and frees the organization to try again;
 * the second is a doubt, and a doubt about money never does.
 *
 * <p>None of them says that the charge was paid. A card approved on the spot is {@link InProgress}:
 * the confirmation comes only from asking the provider about the charge afterwards ({@link
 * PaymentGateway#findCharge}), with the amount in hand.
 */
public sealed interface ChargeOutcome {

  /**
   * How the provider names the charge, when the answer says so. It is the only thing that the
   * provider can be asked about the charge with, so no answer that brings it may lose it.
   */
  default Optional<ProviderReference> chargeReference() {
    return switch (this) {
      case AwaitingPayer waiting -> Optional.of(waiting.reference());
      case InProgress progress -> Optional.of(progress.reference());
      case Declined declined -> declined.reference();
      case NotCreated none -> Optional.empty();
      case Unknown doubt -> Optional.empty();
    };
  }

  /**
   * The Pix exists at the provider and waits for the payer.
   *
   * @param reference the charge, as the provider names it
   * @param code the text that the payer pays
   * @param deadline until when the provider accepts it, which may differ from what was asked
   */
  record AwaitingPayer(ProviderReference reference, PixCode code, Instant deadline)
      implements ChargeOutcome {

    public AwaitingPayer {
      Objects.requireNonNull(reference, "reference");
      Objects.requireNonNull(code, "code");
      Objects.requireNonNull(deadline, "deadline");
    }
  }

  /**
   * The provider has the charge, and its result is still to be verified: a card, under analysis or
   * already approved, or a status that this platform does not know.
   *
   * @param reference the charge, as the provider names it
   */
  record InProgress(ProviderReference reference) implements ChargeOutcome {

    public InProgress {
      Objects.requireNonNull(reference, "reference");
    }
  }

  /**
   * The provider or the bank refused. Nothing was charged.
   *
   * @param reference the refused charge, when the provider made one to refuse it
   */
  record Declined(Optional<ProviderReference> reference) implements ChargeOutcome {

    public Declined {
      Objects.requireNonNull(reference, "reference");
    }
  }

  /**
   * It is proven that the provider made no charge: the request never left, or was refused before
   * being processed. Never used for a guess: see {@link Unknown}.
   */
  record NotCreated() implements ChargeOutcome {}

  /**
   * Nobody here knows whether the charge exists: the answer did not come in time, was lost, or
   * could not be understood. It may have been made, and a card may even have been charged.
   */
  record Unknown() implements ChargeOutcome {}
}
