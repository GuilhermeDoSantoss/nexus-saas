package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The provider of development and tests (PAY-03): what each scenario answers, that a charge is the
 * same for whoever asks about it later, and that what it returns could never move money.
 */
class SimulatedPaymentGatewayTest {

  private static final Instant NOW = Instant.parse("2026-12-29T14:30:00.123456Z");
  private static final Instant DEADLINE = NOW.plus(Duration.ofMinutes(30));
  private static final Instant WHOLE_SECONDS = Instant.parse("2026-12-29T15:00:00Z");

  @Test
  void aPixWaitsForThePayerWithACodeThatNoBankReads() {
    Payment payment = payment(PaymentMethod.PIX);

    ChargeOutcome.AwaitingPayer waiting =
        (ChargeOutcome.AwaitingPayer) gateway(SimulatedScenario.APPROVED).requestCharge(payment);

    assertThat(waiting.deadline()).isEqualTo(WHOLE_SECONDS);
    assertThat(waiting.code().value())
        .startsWith("PIX SIMULADO - SEM VALOR")
        .endsWith(waiting.reference().value());
    // Every real code begins with the version of its format.
    assertThat(waiting.code().value()).doesNotStartWith("000201");
  }

  /** The real contract gives a card an answer that is not a result yet. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentMethod.class,
      names = {"CREDIT_CARD", "DEBIT_CARD"})
  void anAcceptedCardIsOnlyKnownAfterSomebodyAsks(PaymentMethod method) {
    Payment payment = payment(method);
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.APPROVED);

    ChargeOutcome outcome = gateway.requestCharge(payment);

    ProviderReference reference = ((ChargeOutcome.InProgress) outcome).reference();
    assertThat(gateway.findCharge(reference)).isEqualTo(paid(payment, reference));
  }

  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aDeclinedChargeStaysDeclined(PaymentMethod method) {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.DECLINED);

    Payment payment = payment(method);
    ChargeOutcome outcome = gateway.requestCharge(payment);

    ProviderReference reference = ((ChargeOutcome.Declined) outcome).reference().orElseThrow();
    assertThat(gateway.findCharge(reference))
        .isEqualTo(new ChargeObservation.Declined(payment.id()));
  }

  /** The provider closes a Pix at its deadline, not a moment before; a card has no deadline. */
  @Test
  void aPixThatNobodyPaysIsClosedAtItsDeadline() {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.PENDING);
    Payment pixPayment = payment(PaymentMethod.PIX);
    Payment cardPayment = payment(PaymentMethod.CREDIT_CARD);
    ProviderReference pix =
        ((ChargeOutcome.AwaitingPayer) gateway.requestCharge(pixPayment)).reference();
    ProviderReference card =
        ((ChargeOutcome.InProgress) gateway.requestCharge(cardPayment)).reference();

    SimulatedPaymentGateway before =
        gateway(SimulatedScenario.PENDING, WHOLE_SECONDS.minusMillis(1));
    SimulatedPaymentGateway after = gateway(SimulatedScenario.PENDING, WHOLE_SECONDS);
    assertThat(before.findCharge(pix)).isEqualTo(new ChargeObservation.Pending(pixPayment.id()));
    assertThat(after.findCharge(pix)).isEqualTo(new ChargeObservation.Canceled(pixPayment.id()));
    assertThat(after.findCharge(card)).isEqualTo(new ChargeObservation.Pending(cardPayment.id()));
  }

  @Test
  void aChargeCanBeCanceledAtTheProvider() {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.CANCELED);

    Payment payment = payment(PaymentMethod.PIX);
    ChargeOutcome outcome = gateway.requestCharge(payment);

    assertThat(gateway.findCharge(((ChargeOutcome.AwaitingPayer) outcome).reference()))
        .isEqualTo(new ChargeObservation.Canceled(payment.id()));
  }

  /** A status that nobody knows is never an approval and never a refusal. */
  @Test
  void anUnrecognizedStatusSaysNothing() {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.UNRECOGNIZED);

    ChargeOutcome outcome = gateway.requestCharge(payment(PaymentMethod.PIX));

    assertThat(gateway.findCharge(((ChargeOutcome.InProgress) outcome).reference()))
        .isEqualTo(new ChargeObservation.Unknown());
  }

  /** No answer and no connection are different: only the second is sure that nothing was made. */
  @Test
  void noAnswerIsADoubtAndNoConnectionIsNot() {
    Payment payment = payment(PaymentMethod.CREDIT_CARD);

    assertThat(gateway(SimulatedScenario.TIMEOUT).requestCharge(payment))
        .isEqualTo(new ChargeOutcome.Unknown());
    assertThat(gateway(SimulatedScenario.UNAVAILABLE).requestCharge(payment))
        .isEqualTo(new ChargeOutcome.NotCreated());
  }

  /** While the provider does not answer, an old charge has no answer either. */
  @ParameterizedTest
  @EnumSource(
      value = SimulatedScenario.class,
      names = {"TIMEOUT", "UNAVAILABLE"})
  void aProviderThatDoesNotAnswerKnowsNothingAboutAnOldCharge(SimulatedScenario scenario) {
    ChargeOutcome accepted =
        gateway(SimulatedScenario.APPROVED).requestCharge(payment(PaymentMethod.PIX));
    ProviderReference reference = ((ChargeOutcome.AwaitingPayer) accepted).reference();

    assertThat(gateway(scenario).findCharge(reference)).isEqualTo(new ChargeObservation.Unknown());
  }

  /** Asking twice for one payment is one charge, and another instance knows it: after a restart. */
  @Test
  void theSamePaymentIsTheSameChargeForEveryInstance() {
    Payment payment = payment(PaymentMethod.PIX);
    ChargeOutcome first = gateway(SimulatedScenario.APPROVED).requestCharge(payment);

    assertThat(gateway(SimulatedScenario.APPROVED).requestCharge(payment)).isEqualTo(first);
    ProviderReference reference = ((ChargeOutcome.AwaitingPayer) first).reference();
    assertThat(gateway(SimulatedScenario.DECLINED).findCharge(reference))
        .as("how a charge ends is decided when it is made")
        .isEqualTo(paid(payment, reference));
    assertThat(gateway(SimulatedScenario.APPROVED).requestCharge(payment(PaymentMethod.PIX)))
        .isNotEqualTo(first);
  }

  /** The largest amount that the reference can write still fits what a reference may have. */
  @Test
  void theReferenceOfTheLargestChargeFits() {
    Payment payment = payment(PaymentMethod.PIX, 9_999_999, Instant.ofEpochSecond(9_999_999_999L));

    ProviderReference reference =
        SimulatedCharge.of(payment, SimulatedCharge.Ending.PAID).reference();

    assertThat(reference.value()).hasSizeLessThanOrEqualTo(64);
    assertThat(SimulatedCharge.parse(reference))
        .hasValueSatisfying(charge -> {
          assertThat(charge.payment()).isEqualTo(payment.id());
          assertThat(charge.amount()).isEqualTo(Money.brl(9_999_999));
          assertThat(charge.deadline()).isEqualTo(payment.expiresAt());
        });
  }

  /** A reference of another provider, or a tampered one, is unknown: never paid. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "CHAR_1",
        "SIM-PAID-4990-0",
        "SIM-GOOD-4990-0-5f2d7c1e8a4b4c3d9e6f1a2b3c4d5e6f",
        "SIM-PAID-0-0-5f2d7c1e8a4b4c3d9e6f1a2b3c4d5e6f",
        // The third group of the identifier would not be of version 4.
        "SIM-PAID-4990-0-5f2d7c1e8a4b1c3d9e6f1a2b3c4d5e6f"
      })
  void aReferenceOfNobodyIsUnknown(String reference) {
    assertThat(gateway(SimulatedScenario.APPROVED).findCharge(new ProviderReference(reference)))
        .isEqualTo(new ChargeObservation.Unknown());
  }

  @Test
  void itsPaymentsAreStoredAsSimulated() {
    assertThat(gateway(SimulatedScenario.APPROVED).provider()).isEqualTo(PaymentProvider.SIMULATED);
  }

  private static SimulatedPaymentGateway gateway(SimulatedScenario scenario) {
    return gateway(scenario, NOW);
  }

  private static SimulatedPaymentGateway gateway(SimulatedScenario scenario, Instant now) {
    return new SimulatedPaymentGateway(scenario, Clock.fixed(now, ZoneOffset.UTC));
  }

  private static ChargeObservation paid(Payment payment, ProviderReference reference) {
    return new ChargeObservation.Paid(
        new ReceivedMoney(payment.id(), reference, payment.terms().price()));
  }

  private static Payment payment(PaymentMethod method) {
    return payment(method, 4990, DEADLINE);
  }

  private static Payment payment(PaymentMethod method, long cents, Instant deadline) {
    return Payment.create(
        new TenantId(UUID.randomUUID()),
        new IdentityId(UUID.randomUUID()),
        new PurchaseTerms(PaidPlan.PRO, Money.brl(cents), 30),
        method,
        method == PaymentMethod.PIX ? Optional.of(deadline) : Optional.empty());
  }
}
