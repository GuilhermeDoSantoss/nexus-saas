package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.time.Clock;
import java.util.function.Function;

/**
 * The simulated provider, with whatever a test does while it answers: another scenario for the next
 * purchase, another answer to the next question, or something that happens in the meantime.
 */
public final class ControlledPaymentGateway implements PaymentGateway {

  private volatile SimulatedScenario scenario = SimulatedScenario.APPROVED;
  private volatile Function<ProviderReference, ChargeObservation> answer = this::simulated;

  /** What the next purchases, and the questions answered by the simulated provider, find. */
  public void follow(SimulatedScenario scenario) {
    this.scenario = scenario;
  }

  public void whenAsked(Function<ProviderReference, ChargeObservation> answer) {
    this.answer = answer;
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
    return PaymentProvider.SIMULATED;
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment) {
    return gateway().requestCharge(payment);
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    return answer.apply(reference);
  }
}
