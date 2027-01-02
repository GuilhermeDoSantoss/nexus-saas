package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * O provedor simulado, com o que um teste fizer enquanto ele responde: outro cenário para a próxima
 * compra, outra resposta para a próxima pergunta, ou algo que acontece nesse meio-tempo. Também
 * pode responder em nome de outro provedor, para o que só existe lá.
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

  /** O que as próximas compras, e as perguntas respondidas pelo provedor simulado, encontram. */
  public void follow(SimulatedScenario scenario) {
    this.scenario = scenario;
  }

  public void whenAsked(Function<ProviderReference, ChargeObservation> answer) {
    this.answer = answer;
  }

  /**
   * O que acontece depois de a cobrança existir no provedor, e antes de a plataforma saber dela.
   */
  public void beforeAnsweringACreation(Consumer<ChargeOutcome> meanwhile) {
    this.beforeAnswering = meanwhile;
  }

  /**
   * Como {@link #whenAsked}, para uma resposta que mostra a cobrança como do pagamento para o qual
   * foi feita.
   */
  public void whenAskedAbout(Function<PaymentId, ChargeObservation> answer) {
    whenAsked(reference -> answer.apply(paymentOf(reference)));
  }

  /** Uma cobrança simulada leva o pagamento na própria referência, no fim. */
  private static PaymentId paymentOf(ProviderReference reference) {
    String hex = reference.value().substring(reference.value().lastIndexOf('-') + 1);
    return PaymentId.parse(hex.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"))
        .orElseThrow();
  }

  /** A resposta que o provedor simulado dá por conta própria. */
  public ChargeObservation simulated(ProviderReference reference) {
    return gateway().findCharge(reference);
  }

  private PaymentGateway gateway() {
    return new SimulatedPaymentGateway(scenario, Clock.systemUTC());
  }

  @Override
  public PaymentEnvironment environment() {
    return gateway().environment();
  }

  @Override
  public PaymentProvider provider() {
    return name;
  }

  @Override
  public Set<PaymentMethod> methods() {
    return gateway().methods();
  }

  @Override
  public boolean needsCard(PaymentMethod method) {
    return gateway().needsCard(method);
  }

  @Override
  public Optional<CardPublicKey> cardPublicKey() {
    return gateway().cardPublicKey();
  }

  @Override
  public Optional<CardAuthenticationSession> openCardAuthentication() {
    return gateway().openCardAuthentication();
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment, Payer payer) {
    ChargeOutcome outcome = gateway().requestCharge(payment, payer);
    beforeAnswering.accept(outcome);
    return outcome;
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    return answer.apply(reference);
  }
}
