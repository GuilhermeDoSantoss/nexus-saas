package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.time.Clock;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The simulated provider, with whatever a test does while it answers: another scenario for the next
 * purchase, another answer to the next question, or something that happens in the meantime. It can
 * also answer in the name of another provider, for what only exists there.
 */
public final class ControlledPaymentGateway implements PaymentGateway {

  private final PaymentProvider name;
  private volatile SimulatedScenario scenario = SimulatedScenario.APPROVED;
  private volatile Function<ProviderReference, ChargeObservation> answer = this::simulated;
  private volatile Consumer<ChargeOutcome> beforeAnswering = outcome -> {};

  public ControlledPaymentGateway() {
    this(PaymentProvider.SIMULATED);
  }

  public ControlledPaymentGateway(PaymentProvider name) {
    this.name = name;
  }

  /** What the next purchases, and the questions answered by the simulated provider, find. */
  public void follow(SimulatedScenario scenario) {
    this.scenario = scenario;
  }

  public void whenAsked(Function<ProviderReference, ChargeObservation> answer) {
    this.answer = answer;
  }

  /** What happens after the charge exists at the provider, and before the platform hears of it. */
  public void beforeAnsweringACreation(Consumer<ChargeOutcome> meanwhile) {
    this.beforeAnswering = meanwhile;
  }

  /**
   * Like {@link #whenAsked}, for an answer that shows the charge as of the payment it was made for.
   */
  public void whenAskedAbout(Function<PaymentId, ChargeObservation> answer) {
    whenAsked(reference -> answer.apply(paymentOf(reference)));
  }

  /** A simulated charge carries the payment in its own reference, at the end. */
  private static PaymentId paymentOf(ProviderReference reference) {
    String hex = reference.value().substring(reference.value().lastIndexOf('-') + 1);
    return PaymentId.parse(hex.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"))
        .orElseThrow();
  }

  /** The answer that the simulated provider gives by itself. */
  public ChargeObservation simulated(ProviderReference reference) {
    return gateway().findCharge(reference);
  }

  private PaymentGateway gateway() {
    return new SimulatedPaymentGateway(scenario, Clock.systemUTC());
  }

  @Override
  public PaymentProvider provider() {
    return name;
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment) {
    ChargeOutcome outcome = gateway().requestCharge(payment);
    beforeAnswering.accept(outcome);
    return outcome;
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    return answer.apply(reference);
  }
}
