package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A charge of the simulated provider, written whole in its own reference: how it ends, how much, of
 * which payment and until when.
 *
 * <p>Why there is no list of charges in memory: the payment outlives the process, and after a
 * restart a list would have forgotten the charges that open payments are waiting for. Written in
 * the reference, a charge is the same for every instance and forever, and asking twice for the same
 * payment gives the same charge without any lock.
 *
 * <p>The form is {@code SIM-<ending>-<cents>-<deadline in seconds>-<payment without hyphens>}, at
 * most 64 characters, which is what a reference may have. A card has no deadline and writes zero.
 *
 * @param ending how it ends, for whoever asks about it later
 * @param payment the payment of ours that it charges
 * @param amount how much it charges
 * @param deadline until when it can be paid; empty for a card
 */
record SimulatedCharge(Ending ending, PaymentId payment, Money amount, Optional<Instant> deadline) {

  /** How a charge of the simulated provider ends. Four letters each: the reference is short. */
  enum Ending {
    /** Shown as paid from the first time that somebody asks. */
    PAID,
    /** Refused. */
    DENY,
    /** Nobody pays it. */
    OPEN,
    /** Canceled at the provider. */
    VOID,
    /** In a status that this platform does not know. */
    ODDS
  }

  private static final Pattern REFERENCE =
      Pattern.compile("SIM-([A-Z]{4})-([1-9][0-9]{0,6})-([0-9]{1,10})-([0-9a-f]{32})");

  static SimulatedCharge of(Payment payment, Ending ending) {
    return new SimulatedCharge(
        ending,
        payment.id(),
        payment.terms().price(),
        // Whole seconds, as the real contract writes a deadline.
        payment.expiresAt().map(instant -> Instant.ofEpochSecond(instant.getEpochSecond())));
  }

  ProviderReference reference() {
    return new ProviderReference(
        "SIM-%s-%d-%d-%s"
            .formatted(
                ending,
                amount.cents(),
                deadline.map(Instant::getEpochSecond).orElse(0L),
                payment.toString().replace("-", "")));
  }

  /** The charge that the reference names, or empty when it is not one of this provider. */
  static Optional<SimulatedCharge> parse(ProviderReference reference) {
    Matcher parts = REFERENCE.matcher(reference.value());
    if (!parts.matches()) {
      return Optional.empty();
    }
    String payment = parts.group(4);
    long deadline = Long.parseLong(parts.group(3));
    try {
      return Optional.of(
          new SimulatedCharge(
              Ending.valueOf(parts.group(1)),
              new PaymentId(
                  new UUID(
                      Long.parseUnsignedLong(payment, 0, 16, 16),
                      Long.parseUnsignedLong(payment, 16, 32, 16))),
              Money.brl(Long.parseLong(parts.group(2))),
              deadline == 0 ? Optional.empty() : Optional.of(Instant.ofEpochSecond(deadline))));
    } catch (IllegalArgumentException notOurs) {
      // An ending that does not exist, or an identifier that no payment could have.
      return Optional.empty();
    }
  }
}
