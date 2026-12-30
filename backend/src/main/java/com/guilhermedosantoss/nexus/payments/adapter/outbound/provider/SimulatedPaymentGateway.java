package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedCharge.Ending;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * The provider of development and of the automated tests ({@code PAY-03}, ADR-007): deterministic,
 * without network and without money. It proves how this platform reacts to each thing that a
 * provider can do; <strong>it proves nothing about PagBank</strong>, whose contract is verified in
 * its own sandbox.
 *
 * <p><b>It approves charges that nobody paid</b>, so it can never run where customers are. The
 * configuration that creates it refuses to start the application at a public address ({@code
 * PaymentsConfiguration}), and every payment it answers for is stored as {@code SIMULATED}.
 *
 * <p>The answer is a function of the payment, of the scenario and of the clock. There is no state,
 * so concurrent calls for the same payment are the same charge.
 */
public final class SimulatedPaymentGateway implements PaymentGateway {

  private final SimulatedScenario scenario;
  private final Clock clock;

  public SimulatedPaymentGateway(SimulatedScenario scenario, Clock clock) {
    this.scenario = Objects.requireNonNull(scenario, "scenario");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public PaymentProvider provider() {
    return PaymentProvider.SIMULATED;
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment) {
    Objects.requireNonNull(payment, "payment");
    return switch (scenario) {
      case APPROVED -> accepted(SimulatedCharge.of(payment, Ending.PAID));
      case PENDING -> accepted(SimulatedCharge.of(payment, Ending.OPEN));
      case CANCELED -> accepted(SimulatedCharge.of(payment, Ending.VOID));
      case UNRECOGNIZED ->
          new ChargeOutcome.InProgress(SimulatedCharge.of(payment, Ending.ODDS).reference());
      case DECLINED ->
          new ChargeOutcome.Declined(
              Optional.of(SimulatedCharge.of(payment, Ending.DENY).reference()));
      case TIMEOUT -> new ChargeOutcome.Unknown();
      case UNAVAILABLE -> new ChargeOutcome.NotCreated();
    };
  }

  /** A Pix waits for the payer; a card is only known after somebody asks. */
  private static ChargeOutcome accepted(SimulatedCharge charge) {
    ProviderReference reference = charge.reference();
    return charge
        .deadline()
        .<ChargeOutcome>map(
            deadline -> new ChargeOutcome.AwaitingPayer(reference, pixCode(reference), deadline))
        .orElseGet(() -> new ChargeOutcome.InProgress(reference));
  }

  /** Deliberately not a Pix code: a bank application refuses to read it, so nobody can pay it. */
  private static PixCode pixCode(ProviderReference reference) {
    return new PixCode("PIX SIMULADO - SEM VALOR - " + reference.value());
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    Objects.requireNonNull(reference, "reference");
    if (scenario == SimulatedScenario.TIMEOUT || scenario == SimulatedScenario.UNAVAILABLE) {
      return new ChargeObservation.Unknown();
    }
    return SimulatedCharge.parse(reference)
        .map(this::observe)
        .orElseGet(ChargeObservation.Unknown::new);
  }

  private ChargeObservation observe(SimulatedCharge charge) {
    return switch (charge.ending()) {
      case PAID ->
          new ChargeObservation.Paid(
              new ReceivedMoney(charge.payment(), charge.reference(), charge.amount()));
      case OPEN -> unpaid(charge);
      case VOID -> new ChargeObservation.Canceled(charge.payment());
      case DENY -> new ChargeObservation.Declined(charge.payment());
      case ODDS -> new ChargeObservation.Unknown();
    };
  }

  private ChargeObservation unpaid(SimulatedCharge charge) {
    Instant now = clock.instant();
    boolean closed = charge.deadline().filter(deadline -> !now.isBefore(deadline)).isPresent();
    return closed
        ? new ChargeObservation.Canceled(charge.payment())
        : new ChargeObservation.Pending(charge.payment());
  }
}
