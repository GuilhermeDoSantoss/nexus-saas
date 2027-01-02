package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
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
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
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
 * O provedor de desenvolvimento e testes (PAY-03): o que cada cenário responde, que a cobrança é a
 * mesma para quem perguntar por ela depois, e que o que ele devolve nunca poderia mover dinheiro.
 */
class SimulatedPaymentGatewayTest {

  private static final Instant NOW = Instant.parse("2026-12-29T14:30:00.123456Z");
  private static final Instant DEADLINE = NOW.plus(Duration.ofMinutes(30));
  private static final Instant WHOLE_SECONDS = Instant.parse("2026-12-29T15:00:00Z");

  @Test
  void aPixWaitsForThePayerWithACodeThatNoBankReads() {
    Payment payment = payment(PaymentMethod.PIX);

    ChargeOutcome.AwaitingPayer waiting =
        (ChargeOutcome.AwaitingPayer)
            gateway(SimulatedScenario.APPROVED).requestCharge(payment, SyntheticPayer.PAYER);

    assertThat(waiting.deadline()).isEqualTo(WHOLE_SECONDS);
    assertThat(waiting.code().value())
        .startsWith("PIX SIMULADO - SEM VALOR")
        .endsWith(waiting.reference().value());
    // Todo código de verdade começa pela versão do formato.
    assertThat(waiting.code().value()).doesNotStartWith("000201");
  }

  /** O contrato real dá a um cartão uma resposta que ainda não é um resultado. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentMethod.class,
      names = {"CREDIT_CARD", "DEBIT_CARD"})
  void anAcceptedCardIsOnlyKnownAfterSomebodyAsks(PaymentMethod method) {
    Payment payment = payment(method);
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.APPROVED);

    ChargeOutcome outcome = gateway.requestCharge(payment, SyntheticPayer.PAYER);

    ProviderReference reference = ((ChargeOutcome.InProgress) outcome).reference();
    assertThat(gateway.findCharge(reference)).isEqualTo(paid(payment, reference));
  }

  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aDeclinedChargeStaysDeclined(PaymentMethod method) {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.DECLINED);

    Payment payment = payment(method);
    ChargeOutcome outcome = gateway.requestCharge(payment, SyntheticPayer.PAYER);

    ProviderReference reference = ((ChargeOutcome.Declined) outcome).reference().orElseThrow();
    assertThat(gateway.findCharge(reference))
        .isEqualTo(new ChargeObservation.Declined(payment.id()));
  }

  /** O provedor encerra um Pix no prazo dele, nem um instante antes; um cartão não tem prazo. */
  @Test
  void aPixThatNobodyPaysIsClosedAtItsDeadline() {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.PENDING);
    Payment pixPayment = payment(PaymentMethod.PIX);
    Payment cardPayment = payment(PaymentMethod.CREDIT_CARD);
    ProviderReference pix =
        ((ChargeOutcome.AwaitingPayer) gateway.requestCharge(pixPayment, SyntheticPayer.PAYER))
            .reference();
    ProviderReference card =
        ((ChargeOutcome.InProgress) gateway.requestCharge(cardPayment, SyntheticPayer.PAYER))
            .reference();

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
    ChargeOutcome outcome = gateway.requestCharge(payment, SyntheticPayer.PAYER);

    assertThat(gateway.findCharge(((ChargeOutcome.AwaitingPayer) outcome).reference()))
        .isEqualTo(new ChargeObservation.Canceled(payment.id()));
  }

  /** Uma situação que ninguém conhece nunca é uma aprovação nem uma recusa. */
  @Test
  void anUnrecognizedStatusSaysNothing() {
    SimulatedPaymentGateway gateway = gateway(SimulatedScenario.UNRECOGNIZED);

    ChargeOutcome outcome = gateway.requestCharge(payment(PaymentMethod.PIX), SyntheticPayer.PAYER);

    assertThat(gateway.findCharge(((ChargeOutcome.InProgress) outcome).reference()))
        .isEqualTo(new ChargeObservation.Unknown());
  }

  /**
   * Ficar sem resposta e ficar sem conexão são diferentes: só o segundo garante que nada foi feito.
   */
  @Test
  void noAnswerIsADoubtAndNoConnectionIsNot() {
    Payment payment = payment(PaymentMethod.CREDIT_CARD);

    assertThat(gateway(SimulatedScenario.TIMEOUT).requestCharge(payment, SyntheticPayer.PAYER))
        .isEqualTo(new ChargeOutcome.Unknown());
    assertThat(gateway(SimulatedScenario.UNAVAILABLE).requestCharge(payment, SyntheticPayer.PAYER))
        .isEqualTo(new ChargeOutcome.NotCreated());
  }

  /** Enquanto o provedor não responde, uma cobrança antiga também não tem resposta. */
  @ParameterizedTest
  @EnumSource(
      value = SimulatedScenario.class,
      names = {"TIMEOUT", "UNAVAILABLE"})
  void aProviderThatDoesNotAnswerKnowsNothingAboutAnOldCharge(SimulatedScenario scenario) {
    ChargeOutcome accepted =
        gateway(SimulatedScenario.APPROVED)
            .requestCharge(payment(PaymentMethod.PIX), SyntheticPayer.PAYER);
    ProviderReference reference = ((ChargeOutcome.AwaitingPayer) accepted).reference();

    assertThat(gateway(scenario).findCharge(reference)).isEqualTo(new ChargeObservation.Unknown());
  }

  /**
   * Pedir duas vezes por um pagamento é uma cobrança só, e outra instância a conhece: depois de a
   * aplicação reiniciar.
   */
  @Test
  void theSamePaymentIsTheSameChargeForEveryInstance() {
    Payment payment = payment(PaymentMethod.PIX);
    ChargeOutcome first =
        gateway(SimulatedScenario.APPROVED).requestCharge(payment, SyntheticPayer.PAYER);

    assertThat(gateway(SimulatedScenario.APPROVED).requestCharge(payment, SyntheticPayer.PAYER))
        .isEqualTo(first);
    ProviderReference reference = ((ChargeOutcome.AwaitingPayer) first).reference();
    assertThat(gateway(SimulatedScenario.DECLINED).findCharge(reference))
        .as("how a charge ends is decided when it is made")
        .isEqualTo(paid(payment, reference));
    assertThat(
            gateway(SimulatedScenario.APPROVED)
                .requestCharge(payment(PaymentMethod.PIX), SyntheticPayer.PAYER))
        .isNotEqualTo(first);
  }

  /** O maior valor que a referência consegue escrever ainda cabe no que uma referência pode ter. */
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

  /** Uma referência de outro provedor, ou adulterada, é desconhecida: nunca paga. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "CHAR_1",
        "SIM-PAID-4990-0",
        "SIM-GOOD-4990-0-5f2d7c1e8a4b4c3d9e6f1a2b3c4d5e6f",
        "SIM-PAID-0-0-5f2d7c1e8a4b4c3d9e6f1a2b3c4d5e6f",
        // O terceiro grupo do identificador não seria da versão 4.
        "SIM-PAID-4990-0-5f2d7c1e8a4b1c3d9e6f1a2b3c4d5e6f"
      })
  void aReferenceOfNobodyIsUnknown(String reference) {
    assertThat(gateway(SimulatedScenario.APPROVED).findCharge(new ProviderReference(reference)))
        .isEqualTo(new ChargeObservation.Unknown());
  }

  @Test
  void itsPaymentsAreStoredAsSimulated() {
    assertThat(gateway(SimulatedScenario.APPROVED).provider()).isEqualTo(PaymentProvider.SIMULATED);
    assertThat(gateway(SimulatedScenario.APPROVED).environment())
        .isEqualTo(PaymentEnvironment.SIMULATED);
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
