package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * O que se vê de cada chamada a um provedor (PAY-03): uma medida por chamada, com o nome de como
 * ela terminou, um aviso para cada uma que deixou dúvida, e a referência de cada cobrança que
 * existe, sem nada que pudesse pagar ou identificar um cliente.
 */
@ExtendWith(OutputCaptureExtension.class)
class ObservedPaymentGatewayTest {

  private static final ProviderReference REFERENCE = new ProviderReference("CHARGE-1");
  private static final String CODE = "codigo que paga";
  private static final Payment PAYMENT =
      Payment.create(
          new TenantId(UUID.randomUUID()),
          new IdentityId(UUID.randomUUID()),
          new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
          PaymentMethod.CREDIT_CARD,
          Optional.empty());

  /**
   * Seis formas de um pedido terminar, seis de uma pergunta, três de se obter a chave e três de se
   * abrir uma autenticação.
   */
  private static final int SERIES = 18;

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

  /** O ambiente que o provedor medido diz ser; o teste do ambiente o troca. */
  private PaymentEnvironment environment = PaymentEnvironment.SANDBOX;

  /** O que o provedor medido responde a quem abre uma autenticação. */
  private Supplier<Optional<CardAuthenticationSession>> session;

  static Stream<Arguments> outcomes() {
    return Stream.of(
        Arguments.of(
            new ChargeOutcome.AwaitingPayer(
                REFERENCE, new PixCode(CODE), Instant.parse("2026-12-29T15:00:00Z")),
            "awaiting_payer",
            ""),
        Arguments.of(new ChargeOutcome.InProgress(REFERENCE), "in_progress", ""),
        Arguments.of(new ChargeOutcome.Declined(Optional.of(REFERENCE)), "declined", ""),
        Arguments.of(new ChargeOutcome.Declined(Optional.empty()), "declined", ""),
        Arguments.of(
            new ChargeOutcome.NotCreated(), "not_created", "No charge was made for payment"),
        Arguments.of(
            new ChargeOutcome.Unknown(), "unknown", "Nobody knows whether the charge of payment"));
  }

  @ParameterizedTest
  @MethodSource("outcomes")
  void aRequestedChargeIsMeasuredByItsOutcome(
      ChargeOutcome outcome, String tag, String warning, CapturedOutput output) {
    ChargeOutcome answer =
        observed(() -> outcome, null).requestCharge(PAYMENT, SyntheticPayer.PAYER);

    assertThat(answer).isSameAs(outcome);
    assertMeasured("request_charge", tag);
    if (warning.isEmpty()) {
      assertThat(output).doesNotContain("WARN");
    } else {
      assertThat(output).contains("WARN", warning, PAYMENT.id().toString());
    }
    assertThat(output).doesNotContain(CODE, PAYMENT.tenantId().toString());
  }

  static Stream<ChargeOutcome> answersThatIdentifyTheCharge() {
    return Stream.of(
        new ChargeOutcome.AwaitingPayer(
            REFERENCE, new PixCode(CODE), Instant.parse("2026-12-29T15:00:00Z")),
        new ChargeOutcome.InProgress(REFERENCE),
        new ChargeOutcome.Declined(Optional.of(REFERENCE)));
  }

  /**
   * Só com a referência do próprio provedor se pode perguntar a ele. Entre esta resposta e a
   * segunda transação, o log é o único lugar que a tem, e a transação pode falhar.
   */
  @ParameterizedTest
  @MethodSource("answersThatIdentifyTheCharge")
  void theReferenceOfAChargeIsInTheLogBeforeAnybodyStoresIt(
      ChargeOutcome outcome, CapturedOutput output) {
    observed(() -> outcome, null).requestCharge(PAYMENT, SyntheticPayer.PAYER);

    assertThat(output)
        .contains("INFO", PAYMENT.id().toString(), REFERENCE.value())
        .doesNotContain(CODE);
  }

  static Stream<Arguments> observations() {
    return Stream.of(
        Arguments.of(
            new ChargeObservation.Paid(new ReceivedMoney(PAYMENT.id(), REFERENCE, Money.brl(4990))),
            "paid"),
        Arguments.of(new ChargeObservation.Pending(PAYMENT.id()), "pending"),
        Arguments.of(new ChargeObservation.Declined(PAYMENT.id()), "declined"),
        Arguments.of(new ChargeObservation.Canceled(PAYMENT.id()), "canceled"),
        Arguments.of(new ChargeObservation.Unknown(), "unknown"));
  }

  @ParameterizedTest
  @MethodSource("observations")
  void aReadingIsMeasuredByWhatWasSeen(
      ChargeObservation observation, String tag, CapturedOutput output) {
    ChargeObservation answer = observed(null, () -> observation).findCharge(REFERENCE);

    assertThat(answer).isSameAs(observation);
    assertMeasured("find_charge", tag);
    if (tag.equals("unknown")) {
      assertThat(output).contains("WARN", "did not say what happened", REFERENCE.value());
    } else {
      assertThat(output).doesNotContain("WARN");
    }
  }

  /** PAY-08: sem a chave não há venda por cartão, e isso precisa aparecer em algum lugar. */
  @Test
  void theKeyOfTheCardsIsMeasured() {
    Optional<CardPublicKey> key = Optional.of(SyntheticCardKey.KEY);
    assertThat(observed(null, null, () -> key).cardPublicKey()).isSameAs(key);
    assertMeasured("find_card_key", "found");

    meters.clear();
    assertThat(observed(null, null, Optional::empty).cardPublicKey()).isEmpty();
    assertMeasured("find_card_key", "unknown");

    meters.clear();
    RuntimeException defect = new IllegalStateException("defect injected");
    assertThatThrownBy(() ->
            observed(
                    null,
                    null,
                    () -> {
                      throw defect;
                    })
                .cardPublicKey())
        .isSameAs(defect);
    assertMeasured("find_card_key", "failed");
  }

  /** PAY-09: sem a sessão não há débito. Ela é uma credencial, e não aparece no log. */
  @Test
  void theOpeningOfAnAuthenticationIsMeasured(CapturedOutput output) {
    Optional<CardAuthenticationSession> opened =
        Optional.of(
            new CardAuthenticationSession(
                "sessao-sintetica", Instant.parse("2027-01-02T15:00:00Z")));
    session = () -> opened;
    assertThat(observed(null, null).openCardAuthentication()).isSameAs(opened);
    assertMeasured("open_card_authentication", "opened");

    meters.clear();
    session = Optional::empty;
    assertThat(observed(null, null).openCardAuthentication()).isEmpty();
    assertMeasured("open_card_authentication", "unknown");

    meters.clear();
    RuntimeException defect = new IllegalStateException("defect injected");
    session =
        () -> {
          throw defect;
        };
    assertThatThrownBy(() -> observed(null, null).openCardAuthentication()).isSameAs(defect);
    assertMeasured("open_card_authentication", "failed");
    assertThat(output).doesNotContain("sessao-sintetica");
  }

  /** O que o provedor precisa receber é ele quem diz, e não quem o mede. */
  @Test
  void theCardThatIsNeededIsTheOneOfTheProviderBehind() {
    PaymentGateway gateway = observed(null, null);

    assertThat(gateway.needsCard(PaymentMethod.CREDIT_CARD)).isTrue();
    assertThat(gateway.needsCard(PaymentMethod.PIX)).isFalse();
    assertThat(gateway.methods()).containsExactly(PaymentMethod.PIX);
  }

  /** Um defeito do gateway é contado e segue para quem chamou. */
  @Test
  void aDefectIsMeasuredReportedAndNotSwallowed(CapturedOutput output) {
    RuntimeException defect = new IllegalStateException("defect injected");

    assertThatThrownBy(() ->
            observed(
                    () -> {
                      throw defect;
                    },
                    null)
                .requestCharge(PAYMENT, SyntheticPayer.PAYER))
        .isSameAs(defect);
    assertMeasured("request_charge", "failed");
    // A cobrança pode ter sido feita antes do defeito, e o pagamento fica em dúvida.
    assertThat(output)
        .contains("WARN", "Nobody knows whether the charge of payment", PAYMENT.id().toString());
  }

  /** O provedor nem é alcançado, e um defeito nosso não é medido como uma das chamadas dele. */
  @Test
  void nothingIsAskedWhileATransactionIsOpen() {
    session =
        () -> {
          throw new AssertionError("An authentication was opened");
        };
    PaymentGateway gateway =
        observed(
            () -> {
              throw new AssertionError("The charge was requested");
            },
            () -> {
              throw new AssertionError("The charge was asked about");
            },
            () -> {
              throw new AssertionError("The key was asked for");
            });
    TransactionSynchronizationManager.setActualTransactionActive(true);
    try {
      assertThatThrownBy(() -> gateway.requestCharge(PAYMENT, SyntheticPayer.PAYER))
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("A transaction is open and the payment provider can take seconds");
      assertThatThrownBy(() -> gateway.findCharge(REFERENCE))
          .isInstanceOf(IllegalStateException.class);
      assertThatThrownBy(gateway::cardPublicKey).isInstanceOf(IllegalStateException.class);
      assertThatThrownBy(gateway::openCardAuthentication).isInstanceOf(IllegalStateException.class);
    } finally {
      TransactionSynchronizationManager.setActualTransactionActive(false);
    }
    assertThat(calls()).isEmpty();
  }

  /**
   * O Prometheus compara duas leituras: uma série que nasce junto com a primeira falha já vale um,
   * e o alerta nunca vê essa falha.
   */
  @Test
  void everyOutcomeIsAtZeroBeforeTheFirstCall() {
    observed(null, null);

    assertThat(meters.get(ObservedPaymentGateway.REQUESTS_METER).timers())
        .extracting(
            timer -> timer.getId().getTag("operation"), timer -> timer.getId().getTag("outcome"))
        .containsExactlyInAnyOrder(
            tuple("request_charge", "awaiting_payer"),
            tuple("request_charge", "in_progress"),
            tuple("request_charge", "declined"),
            tuple("request_charge", "not_created"),
            tuple("request_charge", "unknown"),
            tuple("request_charge", "failed"),
            tuple("find_charge", "paid"),
            tuple("find_charge", "pending"),
            tuple("find_charge", "declined"),
            tuple("find_charge", "canceled"),
            tuple("find_charge", "unknown"),
            tuple("find_charge", "failed"),
            tuple("find_card_key", "found"),
            tuple("find_card_key", "unknown"),
            tuple("find_card_key", "failed"),
            tuple("open_card_authentication", "opened"),
            tuple("open_card_authentication", "unknown"),
            tuple("open_card_authentication", "failed"));
    assertThat(calls()).isEmpty();
  }

  @Test
  void theProviderOfThePaymentsIsTheOneBehind() {
    assertThat(observed(null, null).provider()).isEqualTo(PaymentProvider.SIMULATED);
  }

  /**
   * O ambiente também é o do provedor medido, qualquer que seja: é ele que decide o aviso que a
   * tela mostra antes de alguém digitar um cartão. Conferir um valor só deixaria passar um valor
   * fixo.
   */
  @ParameterizedTest
  @EnumSource(PaymentEnvironment.class)
  void theEnvironmentIsTheOneOfTheProviderBehind(PaymentEnvironment behind) {
    environment = behind;

    assertThat(observed(null, null).environment()).isEqualTo(behind);
  }

  /** As séries que já contaram alguma coisa. */
  private List<Timer> calls() {
    return meters.get(ObservedPaymentGateway.REQUESTS_METER).timers().stream()
        .filter(timer -> timer.count() > 0)
        .toList();
  }

  /**
   * Uma chamada em uma das séries que já existiam, e só os três rótulos, nenhum dos quais cresce
   * com os clientes.
   */
  private void assertMeasured(String operation, String outcome) {
    assertThat(meters.getMeters()).hasSize(SERIES);
    assertThat(calls()).hasSize(1);
    Timer timer = calls().getFirst();
    assertThat(timer.count()).isEqualTo(1);
    Meter.Id id = timer.getId();
    assertThat(id.getTags()).hasSize(3);
    assertThat(id.getTag("provider")).isEqualTo("simulated");
    assertThat(id.getTag("operation")).isEqualTo(operation);
    assertThat(id.getTag("outcome")).isEqualTo(outcome);
  }

  private PaymentGateway observed(
      Supplier<ChargeOutcome> outcome, Supplier<ChargeObservation> observation) {
    return observed(outcome, observation, null);
  }

  private PaymentGateway observed(
      Supplier<ChargeOutcome> outcome,
      Supplier<ChargeObservation> observation,
      Supplier<Optional<CardPublicKey>> key) {
    return new ObservedPaymentGateway(
        new PaymentGateway() {
          @Override
          public PaymentEnvironment environment() {
            return environment;
          }

          @Override
          public PaymentProvider provider() {
            return PaymentProvider.SIMULATED;
          }

          @Override
          public Set<PaymentMethod> methods() {
            return Set.of(PaymentMethod.PIX);
          }

          @Override
          public boolean needsCard(PaymentMethod method) {
            return method == PaymentMethod.CREDIT_CARD;
          }

          @Override
          public Optional<CardPublicKey> cardPublicKey() {
            return key.get();
          }

          @Override
          public Optional<CardAuthenticationSession> openCardAuthentication() {
            return session.get();
          }

          @Override
          public ChargeOutcome requestCharge(Payment payment, Payer payer) {
            assertThat(payment).isSameAs(PAYMENT);
            assertThat(payer).isSameAs(SyntheticPayer.PAYER);
            return outcome.get();
          }

          @Override
          public ChargeObservation findCharge(ProviderReference reference) {
            assertThat(reference).isEqualTo(REFERENCE);
            return observation.get();
          }
        },
        meters);
  }
}
