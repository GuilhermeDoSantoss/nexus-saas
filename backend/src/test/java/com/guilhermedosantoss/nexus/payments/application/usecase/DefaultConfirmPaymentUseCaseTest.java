package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A confirmação de um pagamento (PAY-04) com o agregado real e com dublês que registram o que a
 * loja, o provedor e os outros módulos receberam: a ordem dos passos, que nada fica aberto enquanto
 * o provedor é consultado, e o que cada resposta faz com um pagamento em cada estado. A transação,
 * os locks e a concorrência são provados no PostgreSQL em {@code
 * PaymentConfirmationIntegrationTest}.
 */
class DefaultConfirmPaymentUseCaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private static final Instant DEADLINE = Instant.parse("2026-12-29T15:00:00Z");
  private static final Instant BEFORE_IT = DEADLINE.minusNanos(1000);
  private static final ProviderReference REFERENCE = new ProviderReference("CHARGE-1");
  private static final Money PRICE = Money.brl(4990);

  private final List<String> events = new ArrayList<>();
  private final List<AuditRecord> audited = new ArrayList<>();
  private final List<Settlement.Divergent> divergences = new ArrayList<>();
  private final List<PaymentContradictionLog.Answer> contradictions = new ArrayList<>();
  private final OnePaymentStore store = new OnePaymentStore();
  private ActivateSubscriptionCommand activated;
  private boolean freeToActivate = true;
  private ChargeObservation shown;
  private Instant readAt = BEFORE_IT;
  private Instant lockedAt = BEFORE_IT;
  private Runnable whileAsking = () -> {};
  private Runnable whileWaitingForTheLock = () -> {};

  private final ConfirmPaymentUseCase confirm =
      useCase(Optional.of(new RecordingGateway(PaymentProvider.SIMULATED)));

  // ----------------------------------------------------------------------------- o dinheiro chegou

  /** Tudo o que a confirmação faz fica entre um só começo e um só commit. */
  @Test
  void theProviderIsAskedBetweenTheReadingAndTheOnlyTransactionThatWrites() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(events)
        .containsExactly(
            "begin read",
            "find",
            "commit",
            "ask about CHARGE-1",
            "begin",
            "lock plan state",
            "lock payment",
            "update CONFIRMED",
            "activate",
            "audit payment.confirmed",
            "commit");
  }

  /** O instante é o lido sob o lock, tanto para o pagamento quanto para o período. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void thePeriodIsWhatThePaymentBoughtFromTheInstantOfItsConfirmation(PaymentMethod method) {
    given(method, PaymentStatus.PROCESSING);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(store.payment().confirmedAt()).contains(lockedAt);
    assertThat(activated)
        .isEqualTo(
            new ActivateSubscriptionCommand(CONTEXT, store.payment().id().value(), lockedAt, 30));
    assertThat(divergences).isEmpty();
  }

  /** Ninguém da organização fez nada disso, seja quem for que a tenha começado. */
  @Test
  void everyEventIsOfThePlatformAndOfThePayment() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    freeToActivate = false;
    shown = paid(PRICE);

    confirm();

    assertThat(audited)
        .hasSize(2)
        .allSatisfy(event -> {
          assertThat(event.bySystem()).isTrue();
          assertThat(event.context()).isEqualTo(CONTEXT);
          assertThat(event.resourceId()).isEqualTo(store.payment().id().toString());
        });
  }

  /** Aqui o Pix está em aberto depois do prazo e foi pago: o que conta é o dinheiro. */
  @Test
  void anOpenPixPaidAfterItsDeadlineIsConfirmed() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    lockedAt = DEADLINE.plusSeconds(60);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.ACTIVATED);
  }

  /** A cobrança está em ordem; o que não cabe é um segundo período (GOV-39). */
  @Test
  void aSecondPaymentIsConfirmedAndItsMoneyHasToGoBack() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    freeToActivate = false;
    ReceivedMoney money = money(PRICE);
    shown = new ChargeObservation.Paid(money);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(divergences)
        .containsExactly(new Settlement.Divergent(DivergenceReason.DUPLICATE_PAYMENT, money));
    assertThat(auditedActions())
        .containsExactly("payment.confirmed", "payment.divergence_detected");
  }

  /** A notificação chegou antes da resposta à criação, cuja referência é conhecida desde então. */
  @Test
  void aPaymentHeardOfForTheFirstTimeGoesThroughProcessing() {
    given(PaymentMethod.CREDIT_CARD, PaymentStatus.CREATED);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(events).containsSubsequence("update PROCESSING", "update CONFIRMED", "activate");
  }

  // ------------------------------------------------------------------------ dinheiro que não serve

  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void moneyForAPaymentThatIsOverIsRecordedAndActivatesNothing(PaymentStatus over) {
    given(PaymentMethod.PIX, over);
    ReceivedMoney money = money(PRICE);
    shown = new ChargeObservation.Paid(money);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(store.payment().status()).isEqualTo(over);
    assertThat(activated).isNull();
    assertThat(divergences)
        .containsExactly(new Settlement.Divergent(DivergenceReason.LATE_PAYMENT, money));
    assertThat(auditedActions()).containsExactly("payment.divergence_detected");
    assertThat(events).doesNotContain("update " + over);
  }

  @Test
  void anotherAmountOrCurrencyConfirmsNothing() {
    for (Money wrong :
        List.of(Money.brl(4989), Money.brl(4991), new Money(4990, Currency.getInstance("USD")))) {
      given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
      divergences.clear();
      shown = paid(wrong);

      assertThat(confirm()).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

      assertThat(store.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
      assertThat(activated).isNull();
      assertThat(divergences)
          .extracting(Settlement.Divergent::reason)
          .containsExactly(DivergenceReason.AMOUNT_MISMATCH);
    }
  }

  @Test
  void moneyOfASecondChargeOfTheSamePaymentConfirmsNothing() {
    given(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING);
    shown =
        new ChargeObservation.Paid(
            new ReceivedMoney(store.payment().id(), new ProviderReference("CHARGE-2"), PRICE));

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.PROCESSING);
    assertThat(divergences)
        .extracting(Settlement.Divergent::reason)
        .containsExactly(DivergenceReason.ANOTHER_CHARGE);
  }

  /** O provedor mostra o mesmo dinheiro a cada pergunta. É um evento só, e não um por pergunta. */
  @Test
  void theSameDivergenceIsAnEventOnlyOnce() {
    given(PaymentMethod.PIX, PaymentStatus.EXPIRED);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(auditedActions()).containsExactly("payment.divergence_detected");
  }

  /** Uma referência ligada ao pagamento errado: não se sabe de quem é o dinheiro. */
  @Test
  void moneyOfAnotherPaymentStopsEverything() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = new ChargeObservation.Paid(new ReceivedMoney(PaymentId.generate(), REFERENCE, PRICE));

    assertThatThrownBy(this::confirm).isInstanceOf(IllegalArgumentException.class);

    assertThat(events).as("nothing is locked nor written").last().isEqualTo("ask about CHARGE-1");
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(divergences).isEmpty();
    assertThat(audited).isEmpty();
  }

  // ----------------------------------------------------------------------------- não virá dinheiro

  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aRefusedChargeFreesTheOrganizationToTryAgain(PaymentMethod method) {
    given(method, PaymentStatus.PROCESSING);
    shown = declined();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.DECLINED);
    assertThat(auditedActions()).containsExactly("payment.declined");
    assertThat(activated).isNull();
  }

  /** O provedor tem uma palavra só para os dois casos. Do prazo em diante, expirou. */
  @Test
  void aChargeClosedByTheProviderIsCanceledUntilTheDeadlineAndExpiredFromItOn() {
    shown = canceled();

    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    lockedAt = BEFORE_IT;
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CANCELED);

    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    lockedAt = DEADLINE;
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.EXPIRED);

    given(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING);
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);
    assertThat(store.payment().status())
        .as("a card has no deadline")
        .isEqualTo(PaymentStatus.CANCELED);

    assertThat(auditedActions())
        .containsExactly("payment.canceled", "payment.expired", "payment.canceled");
  }

  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void aPaymentThatIsOverStaysAsItEnded(PaymentStatus over) {
    for (ChargeObservation unpaid : List.of(declined(), canceled())) {
      given(PaymentMethod.PIX, over);
      lockedAt = DEADLINE.plusSeconds(1);
      shown = unpaid;

      assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

      assertThat(store.payment().status()).isEqualTo(over);
      assertThat(audited).isEmpty();
    }
  }

  // ---------------------------------------------------------------------------------- nada se sabe

  /** Nem aprovação, nem recusa, nem transação: não há o que gravar. */
  @Test
  void aChargeThatStillWaitsChangesNothing() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = pending();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(events).containsExactly("begin read", "find", "commit", "ask about CHARGE-1");
  }

  /** Silêncio não é resposta: por mais tarde que seja, o Pix pode ter sido pago. */
  @Test
  void aProviderThatDoesNotAnswerChangesNothingEvenLongAfterTheDeadline() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    itIs(DEADLINE.plus(Duration.ofDays(30)));
    shown = new ChargeObservation.Unknown();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(events).containsExactly("begin read", "find", "commit", "ask about CHARGE-1");
  }

  @Test
  void whatCannotBeAskedAboutIsNotAsked() {
    itIs(DEADLINE.plus(Duration.ofDays(30)));
    given(PaymentMethod.PIX, PaymentStatus.CONFIRMED);
    shown = paid(PRICE);
    assertThat(confirm()).as("already confirmed").isEqualTo(ConfirmationOutcome.UNCHANGED);

    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    assertThat(useCase(Optional.empty()).execute(command()))
        .as("no provider here")
        .isEqualTo(ConfirmationOutcome.NOT_KNOWN);
    assertThat(
            useCase(Optional.of(new RecordingGateway(PaymentProvider.PAGBANK))).execute(command()))
        .as("a payment of another provider")
        .isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(events).doesNotContain("ask about CHARGE-1", "begin");
  }

  // --------------------------------------------------------------------------- ninguém pagou o Pix

  /** O primeiro instante em que um Pix que não aparece como pago é dado como não pago. */
  private static final Instant UNPAID_FROM = DEADLINE.plus(Duration.ofMinutes(2));

  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"AWAITING_PAYMENT", "PROCESSING"})
  void aPixThatTheProviderStillShowsAsUnpaidExpiresAfterTheMargin(PaymentStatus open) {
    shown = pending();

    given(PaymentMethod.PIX, open);
    itIs(UNPAID_FROM.minusNanos(1000));
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);
    assertThat(store.payment().status()).isEqualTo(open);

    itIs(UNPAID_FROM);
    events.clear();
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.EXPIRED);
    assertThat(events)
        .containsExactly(
            "begin read",
            "find",
            "commit",
            "ask about CHARGE-1",
            "begin",
            "lock plan state",
            "lock payment",
            "update EXPIRED",
            "audit payment.expired",
            "commit");
  }

  /** Quem paga pode ter pago entre a pergunta e agora, e a resposta não saberia. */
  @Test
  void anAnswerToAQuestionAskedBeforeTheMarginExpiresNothing() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    readAt = UNPAID_FROM.minusNanos(1000);
    lockedAt = UNPAID_FROM.plusSeconds(60);
    shown = pending();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  /** O código para pagar estava na resposta que se perdeu, então ninguém chegou a tê-lo. */
  @Test
  void aPixThatNobodyCanAskAboutExpiresByTheClock() {
    for (PaymentStatus open : List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING)) {
      givenWithoutReference(PaymentMethod.PIX, open);
      itIs(UNPAID_FROM.minusNanos(1000));
      events.clear();
      assertThat(confirm()).isEqualTo(ConfirmationOutcome.NOT_KNOWN);
      assertThat(events).containsExactly("begin read", "find", "commit");

      itIs(UNPAID_FROM);
      events.clear();
      assertThat(confirm()).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);

      assertThat(store.payment().status()).isEqualTo(PaymentStatus.EXPIRED);
      assertThat(events)
          .doesNotContain("ask about CHARGE-1")
          .endsWith("update EXPIRED", "audit payment.expired", "commit");
      assertThat(events.contains("update PROCESSING"))
          .as("one that never heard from the provider goes through PROCESSING")
          .isEqualTo(open == PaymentStatus.CREATED);
    }
  }

  /** Onde nada mais é vendido, um Pix antigo não pode prender a organização para sempre. */
  @Test
  void aPixThatNobodyCanAskAboutExpiresWithoutAProviderToo() {
    givenWithoutReference(PaymentMethod.PIX, PaymentStatus.PROCESSING);
    itIs(UNPAID_FROM);

    assertThat(useCase(Optional.empty()).execute(command()))
        .isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);
  }

  /** Pode ter sido cobrado: só o provedor ou uma pessoa sabe dizer (ADR-007, seção 3). */
  @ParameterizedTest
  @EnumSource(value = PaymentMethod.class, mode = EnumSource.Mode.EXCLUDE, names = "PIX")
  void noTimeEverClosesACard(PaymentMethod card) {
    itIs(DEADLINE.plus(Duration.ofDays(365)));
    shown = pending();

    given(card, PaymentStatus.PROCESSING);
    assertThat(confirm()).as("under analysis").isEqualTo(ConfirmationOutcome.UNCHANGED);

    for (PaymentStatus open : List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING)) {
      givenWithoutReference(card, open);
      assertThat(confirm()).as("lost answer").isEqualTo(ConfirmationOutcome.NOT_KNOWN);
      assertThat(store.payment().status()).isEqualTo(open);
    }
    assertThat(events).doesNotContain("begin");
  }

  /** A resposta atrasada da criação trouxe o que faltava: agora há o que perguntar. */
  @Test
  void aReferenceLearnedWhileDecidingKeepsThePixOpen() {
    givenWithoutReference(PaymentMethod.PIX, PaymentStatus.PROCESSING);
    itIs(UNPAID_FROM);
    whileWaitingForTheLock = () -> store.put(at(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT));

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(audited).isEmpty();
  }

  @Test
  void aNewDeadlineLearnedWhileAskingIsWaitedFor() {
    given(PaymentMethod.PIX, PaymentStatus.PROCESSING);
    itIs(UNPAID_FROM);
    shown = pending();
    whileAsking =
        () -> store.put(store.payment().awaitPayer(DEADLINE.plusNanos(1000)).orElseThrow());

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  /** A outra resposta era mais nova. Nada é contradito: a nossa só dizia "ainda não". */
  @Test
  void aPixPaidWhileItWasBeingGivenAsUnpaidStaysPaid() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    itIs(UNPAID_FROM);
    shown = pending();
    whileAsking = () -> store.put(at(PaymentMethod.PIX, PaymentStatus.CONFIRMED));

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(audited).isEmpty();
  }

  /** Um Pix que terminou ainda é consultado, e "não pago" é a resposta que encerra a vigília. */
  @Test
  void aPixThatIsOverAndStillUnpaidStaysAsItEnded() {
    given(PaymentMethod.PIX, PaymentStatus.CANCELED);
    itIs(UNPAID_FROM);
    shown = pending();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(events).doesNotContain("begin");
  }

  @Test
  void aPaymentThatTheOrganizationDoesNotHaveIsNotFound() {
    assertThatThrownBy(
            () -> confirm.execute(new ConfirmPaymentCommand(CONTEXT, PaymentId.generate())))
        .isInstanceOf(PaymentNotFoundException.class);
    assertThat(events).doesNotContain("ask about CHARGE-1");
  }

  // ----------------------------------------------------------- a cobrança que uma pessoa localizou

  /** O provedor diz de quem é a cobrança, e só então o pagamento a assume como sua. */
  @Test
  void aLocatedChargeThatWasPaidForThePaymentConfirmsIt() {
    givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.CREATED);
    shown = paid(PRICE);

    assertThat(confirmWith(REFERENCE)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(events)
        .containsExactly(
            "begin read",
            "find",
            "commit",
            "ask about CHARGE-1",
            "begin",
            "lock plan state",
            "lock payment",
            "update PROCESSING",
            "update PROCESSING",
            "update CONFIRMED",
            "activate",
            "audit payment.confirmed",
            "commit");
    assertThat(store.payment().providerReference()).contains(REFERENCE);
  }

  /** Aqui terminou sem dinheiro, e havia algum: a referência e a divergência são guardadas. */
  @Test
  void aLocatedChargeOfAPaymentThatIsOverIsLateMoney() {
    for (PaymentStatus over : List.of(PaymentStatus.DECLINED, PaymentStatus.CANCELED)) {
      divergences.clear();
      givenWithoutReference(PaymentMethod.DEBIT_CARD, over);
      shown = paid(PRICE);

      assertThat(confirmWith(REFERENCE)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

      assertThat(store.payment().status()).isEqualTo(over);
      assertThat(store.payment().providerReference()).contains(REFERENCE);
      assertThat(activated).isNull();
      assertThat(divergences)
          .containsExactly(new Settlement.Divergent(DivergenceReason.LATE_PAYMENT, money(PRICE)));
    }
  }

  /** A referência é deste pagamento, e o valor não é: os dois são fatos. */
  @Test
  void aLocatedChargeOfAnotherAmountIsKeptAndConfirmsNothing() {
    givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING);
    shown = paid(Money.brl(4989));

    assertThat(confirmWith(REFERENCE)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.PROCESSING);
    assertThat(store.payment().providerReference()).contains(REFERENCE);
    assertThat(divergences)
        .extracting(Settlement.Divergent::reason)
        .containsExactly(DivergenceReason.AMOUNT_MISMATCH);
  }

  /** O provedor diz que a cobrança é deste pagamento, então o resto da resposta também é. */
  @Test
  void aLocatedChargeWithoutMoneyIsTiedToThePaymentAndDecidesWhatIsStillOpen() {
    Map<PaymentStatus, ChargeObservation> endings =
        Map.of(
            PaymentStatus.PROCESSING, pending(),
            PaymentStatus.DECLINED, declined(),
            PaymentStatus.CANCELED, canceled());
    for (PaymentStatus open : List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING)) {
      endings.forEach((ending, says) -> {
        givenWithoutReference(PaymentMethod.CREDIT_CARD, open);
        shown = says;

        assertThat(confirmWith(REFERENCE))
            .as(open + " and " + says)
            .isEqualTo(
                ending == PaymentStatus.PROCESSING
                    ? ConfirmationOutcome.UNCHANGED
                    : ConfirmationOutcome.CLOSED_UNPAID);

        assertThat(store.payment().status()).isEqualTo(ending);
        assertThat(store.payment().providerReference()).contains(REFERENCE);
      });
    }
    assertThat(auditedActions())
        .containsExactlyInAnyOrder(
            "payment.declined", "payment.canceled", "payment.declined", "payment.canceled");
  }

  /** Já terminou: vale a pena conhecer a cobrança, e não resta nada a decidir. */
  @Test
  void aLocatedChargeWithoutMoneyOfAPaymentThatIsOverIsOnlyTied() {
    for (ChargeObservation says : List.of(pending(), declined(), canceled())) {
      givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.CANCELED);
      shown = says;

      assertThat(confirmWith(REFERENCE)).isEqualTo(ConfirmationOutcome.UNCHANGED);

      assertThat(store.payment().status()).isEqualTo(PaymentStatus.CANCELED);
      assertThat(store.payment().providerReference()).contains(REFERENCE);
    }
    assertThat(audited).isEmpty();
  }

  /** Um erro de digitação não pode decidir o que acontece com um cliente que pode ter pago. */
  @Test
  void aLocatedChargeOfAnotherPaymentChangesNothing() {
    for (PaymentStatus status :
        List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING, PaymentStatus.CANCELED)) {
      for (ChargeObservation says : ofAnotherPayment()) {
        givenWithoutReference(PaymentMethod.CREDIT_CARD, status);
        shown = says;

        assertThat(confirmWith(REFERENCE))
            .as(status + " and " + says)
            .isEqualTo(ConfirmationOutcome.UNCHANGED);

        assertThat(store.payment().status()).isEqualTo(status);
        assertThat(store.payment().providerReference()).isEmpty();
      }
    }
    assertThat(events).doesNotContain("begin");
  }

  @Test
  void aLocatedChargeThatTheProviderDoesNotAnswerAboutLeavesEverythingUnknown() {
    givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING);
    shown = new ChargeObservation.Unknown();

    assertThat(confirmWith(REFERENCE)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(events).doesNotContain("begin");
  }

  /** O prazo acabou e nada mostra que foi pago, seja lá o que alguém disse sobre a cobrança. */
  @Test
  void anOpenPixExpiresAlsoWhenTheLocatedChargeIsNotItsMoney() {
    List<ChargeObservation> answers = new ArrayList<>(ofAnotherPayment());
    answers.add(new ChargeObservation.Unknown());
    answers.add(pending());
    for (ChargeObservation says : answers) {
      givenWithoutReference(PaymentMethod.PIX, PaymentStatus.CREATED);
      itIs(UNPAID_FROM);
      shown = says;

      assertThat(confirmWith(REFERENCE))
          .as(says.toString())
          .isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);

      assertThat(store.payment().status()).isEqualTo(PaymentStatus.EXPIRED);
      assertThat(store.payment().providerReference())
          .as("known only if the provider said whose charge it is")
          .isEqualTo(says.equals(pending()) ? Optional.of(REFERENCE) : Optional.empty());
    }
  }

  /** O pagamento já tem a cobrança dele, então nem se pergunta sobre a que alguém digitou. */
  @Test
  void aPaymentThatKnowsItsChargeIgnoresTheLocatedOne() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = pending();

    assertThat(confirmWith(new ProviderReference("LOCATED-1")))
        .isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(events).contains("ask about CHARGE-1").doesNotContain("ask about LOCATED-1");
  }

  /**
   * A resposta à criação chegou tarde, com outra cobrança. O pagamento fica com a primeira que
   * conheceu, e o dinheiro da outra é uma segunda cobrança da mesma compra.
   */
  @Test
  void aChargeLearnedWhileTheLocatedOneWasAskedAboutIsKept() {
    givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING);
    ProviderReference locatedCharge = new ProviderReference("LOCATED-1");
    shown =
        new ChargeObservation.Paid(new ReceivedMoney(store.payment().id(), locatedCharge, PRICE));
    whileAsking = () -> store.put(at(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING));

    assertThat(confirmWith(locatedCharge)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.PROCESSING);
    assertThat(store.payment().providerReference()).contains(REFERENCE);
    assertThat(divergences)
        .extracting(Settlement.Divergent::reason)
        .containsExactly(DivergenceReason.ANOTHER_CHARGE);
  }

  // ------------------------------------------------------------ a cobrança que o provedor anunciou

  private static final ProviderReference ANNOUNCED = new ProviderReference("ANNOUNCED-1");

  /** A resposta à criação se perdeu, e é a notificação que traz a cobrança. */
  @Test
  void anAnnouncedChargeIsTheOneAskedAboutAndConfirmsThePaymentThatDidNotKnowIt() {
    givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.CREATED);
    shown = paidWith(ANNOUNCED);

    assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(events).contains("ask about ANNOUNCED-1");
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(store.payment().providerReference()).contains(ANNOUNCED);
  }

  /** Nada mais pergunta sobre um pagamento confirmado, e o provedor não falaria à toa. */
  @Test
  void aConfirmedPaymentIsAskedAboutWhenItsOwnChargeIsAnnounced() {
    Map<ChargeObservation, ConfirmationOutcome> outcomes =
        Map.of(
            pending(),
            ConfirmationOutcome.UNCHANGED,
            declined(),
            ConfirmationOutcome.CONTRADICTED,
            canceled(),
            ConfirmationOutcome.CONTRADICTED,
            new ChargeObservation.Unknown(),
            ConfirmationOutcome.NOT_KNOWN);
    outcomes.forEach((says, outcome) -> {
      given(PaymentMethod.PIX, PaymentStatus.CONFIRMED);
      contradictions.clear();
      shown = says;

      assertThat(confirmAnnounced(REFERENCE)).as(says.toString()).isEqualTo(outcome);
    });
    given(PaymentMethod.PIX, PaymentStatus.CONFIRMED);
    shown = paid(PRICE);
    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(activated).isNull();
    assertThat(divergences).isEmpty();
    assertThat(auditedActions())
        .containsExactly("payment.contradiction_detected", "payment.contradiction_detected");
  }

  /** A criação foi repetida e o provedor fez duas cobranças. O dinheiro das duas é real. */
  @ParameterizedTest
  @EnumSource(value = PaymentStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "CREATED")
  void theMoneyOfASecondChargeIsADivergenceWhateverThePaymentIs(PaymentStatus status) {
    given(PaymentMethod.PIX, status);
    shown = paidWith(ANNOUNCED);

    assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(store.payment().status()).isEqualTo(status);
    assertThat(store.payment().providerReference()).contains(REFERENCE);
    assertThat(activated).isNull();
    assertThat(divergences)
        .extracting(Settlement.Divergent::reason)
        .containsExactly(DivergenceReason.ANOTHER_CHARGE);
  }

  /** O que foi feito dela não diz nada sobre o pagamento, que segue a própria cobrança. */
  @Test
  void aSecondChargeWithoutMoneyDecidesNothing() {
    for (PaymentStatus status : List.of(PaymentStatus.AWAITING_PAYMENT, PaymentStatus.CONFIRMED)) {
      for (ChargeObservation says : List.of(declined(), canceled())) {
        given(PaymentMethod.PIX, status);
        itIs(UNPAID_FROM);
        shown = says;

        assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.UNCHANGED);

        assertThat(store.payment().status()).isEqualTo(status);
        assertThat(store.payment().providerReference()).contains(REFERENCE);
      }
    }
    assertThat(audited).isEmpty();
  }

  /** Ela ainda pode ser paga, e nada mais voltaria a olhar para ela. */
  @Test
  void aSecondChargeThatStillWaitsHasNoAnswerYet() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    itIs(UNPAID_FROM);
    shown = pending();

    assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(store.payment().status())
        .as("the payment follows its own charge, which nobody asked about")
        .isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  /** O provedor acabou de dizer que algo aconteceu: dar o Pix como não pago seria adivinhar. */
  @Test
  void anAnnouncedChargeWithoutAnAnswerNeverExpiresThePix() {
    shown = new ChargeObservation.Unknown();

    givenWithoutReference(PaymentMethod.PIX, PaymentStatus.PROCESSING);
    itIs(UNPAID_FROM);
    assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    given(PaymentMethod.PIX, PaymentStatus.PROCESSING);
    assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);
    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.PROCESSING);
    assertThat(events).doesNotContain("begin");
  }

  /**
   * O mesmo quando a consulta é sobre o próprio pagamento: uma cobrança que o provedor anunciou e
   * sobre a qual não respondeu pode ser a que ninguém aqui conhece. A que uma pessoa localizou
   * continua sendo consultada, e o dinheiro dela conta.
   */
  @Test
  void aPixThatMayHaveAnotherChargeIsNotGivenAsUnpaidByTheClock() {
    for (Optional<ProviderReference> located :
        List.of(Optional.<ProviderReference>empty(), Optional.of(ANNOUNCED))) {
      List<ChargeObservation> answers = new ArrayList<>(ofAnotherPayment());
      answers.add(new ChargeObservation.Unknown());
      for (ChargeObservation says : answers) {
        givenWithoutReference(PaymentMethod.PIX, PaymentStatus.PROCESSING);
        itIs(UNPAID_FROM);
        shown = says;

        assertThat(confirmWhichMayHaveAnotherCharge(located))
            .as(located + " " + says)
            .isEqualTo(ConfirmationOutcome.NOT_KNOWN);

        assertThat(store.payment().status()).isEqualTo(PaymentStatus.PROCESSING);
      }
    }
    shown = paidWith(ANNOUNCED);
    assertThat(confirmWhichMayHaveAnotherCharge(Optional.of(ANNOUNCED)))
        .isEqualTo(ConfirmationOutcome.ACTIVATED);
  }

  /** Ninguém mais voltaria a olhar para ela, e a mensagem diz que algo está acontecendo. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void anAnnouncedChargeStillBeingDecidedIsNotTheLastWordOnAPaymentThatIsOver(PaymentStatus over) {
    shown = pending();

    given(PaymentMethod.PIX, over);
    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);
    assertThat(confirm()).as("in the watch it is").isEqualTo(ConfirmationOutcome.UNCHANGED);

    givenWithoutReference(PaymentMethod.PIX, over);
    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.NOT_KNOWN);

    assertThat(store.payment().status()).isEqualTo(over);
    assertThat(store.payment().providerReference()).as("tied all the same").contains(REFERENCE);
    assertThat(audited).isEmpty();
  }

  /** A mensagem citou o nosso pagamento, e o provedor não o confirma: nada acontece. */
  @Test
  void anAnnouncedChargeOfAnotherPaymentChangesNothing() {
    for (PaymentStatus status :
        List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING, PaymentStatus.EXPIRED)) {
      for (ChargeObservation says : ofAnotherPayment()) {
        givenWithoutReference(PaymentMethod.PIX, status);
        itIs(UNPAID_FROM);
        shown = says;

        assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.UNCHANGED);

        assertThat(store.payment().status()).isEqualTo(status);
        assertThat(store.payment().providerReference()).isEmpty();
      }
    }
    assertThat(events).doesNotContain("begin");
  }

  /** A própria cobrança, anunciada, responde exatamente como em qualquer outra consulta. */
  @Test
  void theOwnChargeOfAnOpenPixAnnouncedAsUnpaidExpiresAfterTheMargin() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    itIs(UNPAID_FROM);
    shown = pending();

    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.EXPIRED);
  }

  // ------------------------------------------------------------ o pagamento mudou nesse meio-tempo

  /** O que decide é o pagamento sob o lock, e não o que foi lido antes da pergunta. */
  @Test
  void aPaymentConfirmedWhileTheProviderAnsweredIsNotConfirmedAgain() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = paid(PRICE);
    whileAsking = () -> store.put(at(PaymentMethod.PIX, PaymentStatus.CONFIRMED));

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(activated).isNull();
    assertThat(audited).isEmpty();
  }

  /**
   * Uma resposta antiga, ou o dinheiro saindo: ninguém sabe qual das duas, então isso é registrado
   * e não decidido. O registro e o evento estão na mesma transação que bloqueou o pagamento, e o
   * pagamento e o plano ficam como estão.
   */
  @ParameterizedTest
  @EnumSource(PaymentContradictionLog.Answer.class)
  void aRefusalOfAConfirmedPaymentIsRecordedAndNothingChanges(
      PaymentContradictionLog.Answer answer) {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    lockedAt = DEADLINE.plusSeconds(1);
    shown =
        switch (answer) {
          case DECLINED -> declined();
          case CANCELED -> canceled();
        };
    whileAsking = () -> store.put(at(PaymentMethod.PIX, PaymentStatus.CONFIRMED));

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.CONTRADICTED);

    assertThat(contradictions).containsExactly(answer);
    assertThat(events)
        .endsWith(
            "begin",
            "lock plan state",
            "lock payment",
            "contradicted " + answer,
            "audit payment.contradiction_detected",
            "commit");
    assertThat(audited)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.bySystem()).isTrue();
          assertThat(event.resourceId()).isEqualTo(store.payment().id().toString());
        });
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(activated).isNull();
  }

  /** O provedor diz o mesmo toda vez que é consultado, e uma pessoa já foi chamada. */
  @Test
  void aContradictionThatAlreadyWaitsForSomebodyIsNotAnotherEvent() {
    given(PaymentMethod.CREDIT_CARD, PaymentStatus.CONFIRMED);
    shown = canceled();
    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.CONTRADICTED);
    audited.clear();

    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(audited).isEmpty();
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
  }

  /**
   * Só a cobrança do próprio pagamento o contradiz. Uma segunda, recusada ou cancelada, não diz
   * nada sobre o dinheiro que o confirmou.
   */
  @Test
  void aSecondChargeThatWasRefusedDoesNotContradictTheConfirmedPayment() {
    for (ChargeObservation refused : List.of(declined(), canceled())) {
      given(PaymentMethod.PIX, PaymentStatus.CONFIRMED);
      shown = refused;

      assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.UNCHANGED);
    }

    assertThat(contradictions).isEmpty();
    assertThat(audited).isEmpty();
  }

  /** Seja qual for o passo que falha, quem chamou fica sabendo e a transação não é confirmada. */
  @Test
  void aFailureOfTheActivationOrOfTheTrailReachesTheCaller() {
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    ActivateSubscriptionUseCase brokenActivation =
        command -> {
          throw failure;
        };
    RecordAuditEventUseCase brokenTrail =
        record -> {
          throw failure;
        };

    for (ConfirmPaymentUseCase broken :
        List.of(useCase(brokenActivation, audited::add), useCase(command -> true, brokenTrail))) {
      given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
      shown = paid(PRICE);

      assertThatThrownBy(() -> broken.execute(command())).isSameAs(failure);
      assertThat(events).last().isEqualTo("rolled back");
      assertThat(audited).isEmpty();
    }
  }

  /**
   * O pagamento está bloqueado, então ninguém mais pode mudá-lo: uma mudança que encontra outra
   * versão é um defeito desta aplicação. Ela nunca pode seguir como se a confirmação tivesse sido
   * gravada.
   */
  @Test
  void aChangeThatWasNotStoredStopsEverything() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = paid(PRICE);
    store.losesChanges = true;

    assertThatIllegalStateException().isThrownBy(this::confirm);

    assertThat(events).last().isEqualTo("rolled back");
    assertThat(activated).isNull();
    assertThat(audited).isEmpty();
  }

  // ------------------------------------------------------------------------------------- os dublês

  private ConfirmationOutcome confirm() {
    return confirm.execute(command());
  }

  private ConfirmationOutcome confirmWith(ProviderReference located) {
    return confirm.execute(
        ConfirmPaymentCommand.aboutItsCharge(
            CONTEXT, store.payment().id(), Optional.of(located), false));
  }

  private ConfirmationOutcome confirmWhichMayHaveAnotherCharge(
      Optional<ProviderReference> located) {
    return confirm.execute(
        ConfirmPaymentCommand.aboutItsCharge(CONTEXT, store.payment().id(), located, true));
  }

  private ConfirmationOutcome confirmAnnounced(ProviderReference charge) {
    return confirm.execute(
        ConfirmPaymentCommand.aboutTheAnnounced(CONTEXT, store.payment().id(), charge));
  }

  private ConfirmPaymentCommand command() {
    return new ConfirmPaymentCommand(CONTEXT, store.payment().id());
  }

  private List<String> auditedActions() {
    return audited.stream().map(record -> record.action().code()).toList();
  }

  private ChargeObservation pending() {
    return new ChargeObservation.Pending(store.id);
  }

  private ChargeObservation declined() {
    return new ChargeObservation.Declined(store.id);
  }

  private ChargeObservation canceled() {
    return new ChargeObservation.Canceled(store.id);
  }

  /** Toda resposta que diz alguma coisa, sobre uma cobrança que se revela de outro pagamento. */
  private static List<ChargeObservation> ofAnotherPayment() {
    PaymentId another = PaymentId.generate();
    return List.of(
        new ChargeObservation.Paid(new ReceivedMoney(another, REFERENCE, PRICE)),
        new ChargeObservation.Pending(another),
        new ChargeObservation.Declined(another),
        new ChargeObservation.Canceled(another));
  }

  private ChargeObservation paidWith(ProviderReference charge) {
    return new ChargeObservation.Paid(new ReceivedMoney(store.payment().id(), charge, PRICE));
  }

  private ChargeObservation paid(Money amount) {
    return new ChargeObservation.Paid(money(amount));
  }

  private ReceivedMoney money(Money amount) {
    return new ReceivedMoney(store.payment().id(), REFERENCE, amount);
  }

  private void given(PaymentMethod method, PaymentStatus status) {
    store.put(at(method, status));
  }

  /** A resposta à criação se perdeu, e ninguém conhece a cobrança. */
  private void givenWithoutReference(PaymentMethod method, PaymentStatus status) {
    store.put(payment(method, status, Optional.empty()));
  }

  /** O relógio do banco, antes de o provedor ser consultado e sob o lock. */
  private void itIs(Instant now) {
    readAt = now;
    lockedAt = now;
  }

  /** O pagamento deste teste, sempre com o mesmo identificador. */
  private Payment at(PaymentMethod method, PaymentStatus status) {
    return payment(method, status, Optional.of(REFERENCE));
  }

  private Payment payment(
      PaymentMethod method, PaymentStatus status, Optional<ProviderReference> reference) {
    return Payment.stored(
        CONTEXT.tenantId(),
        store.id,
        CONTEXT.identityId(),
        new PurchaseTerms(PaidPlan.PRO, PRICE, 30),
        method,
        status,
        method.waitsForPayer() ? Optional.of(DEADLINE) : Optional.empty(),
        reference,
        status == PaymentStatus.CONFIRMED ? Optional.of(BEFORE_IT) : Optional.empty());
  }

  private ConfirmPaymentUseCase useCase(Optional<PaymentGateway> gateway) {
    return useCase(
        gateway,
        command -> {
          events.add("activate");
          activated = freeToActivate ? command : null;
          return freeToActivate;
        },
        record -> {
          events.add("audit " + record.action().code());
          audited.add(record);
        });
  }

  private ConfirmPaymentUseCase useCase(
      ActivateSubscriptionUseCase activation, RecordAuditEventUseCase trail) {
    return useCase(Optional.of(new RecordingGateway(PaymentProvider.SIMULATED)), activation, trail);
  }

  private ConfirmPaymentUseCase useCase(
      Optional<PaymentGateway> gateway,
      ActivateSubscriptionUseCase activation,
      RecordAuditEventUseCase trail) {
    return new DefaultConfirmPaymentUseCase(
        new RecordingRunner(),
        store,
        (tenant, divergence) -> {
          assertThat(tenant).isEqualTo(CONTEXT.tenantId());
          return !divergences.contains(divergence) && divergences.add(divergence);
        },
        (tenant, payment, answer) -> {
          assertThat(tenant).isEqualTo(CONTEXT.tenantId());
          assertThat(payment).isEqualTo(store.payment().id());
          events.add("contradicted " + answer);
          return contradictions.isEmpty() && contradictions.add(answer);
        },
        gateway,
        context -> {
          events.add("lock plan state");
          whileWaitingForTheLock.run();
        },
        activation,
        trail);
  }

  private final class RecordingGateway implements PaymentGateway {

    private final PaymentProvider name;

    private RecordingGateway(PaymentProvider name) {
      this.name = name;
    }

    @Override
    public PaymentEnvironment environment() {
      throw new AssertionError("A confirmation does not depend on the environment");
    }

    @Override
    public PaymentProvider provider() {
      return name;
    }

    @Override
    public Set<PaymentMethod> methods() {
      throw new AssertionError("Confirming a payment never charges anybody");
    }

    @Override
    public boolean needsCard(PaymentMethod method) {
      throw new AssertionError("Confirming a payment never charges anybody");
    }

    @Override
    public Optional<CardAuthenticationSession> openCardAuthentication() {
      throw new AssertionError("Confirming a payment never charges anybody");
    }

    @Override
    public Optional<CardPublicKey> cardPublicKey() {
      throw new AssertionError("Confirming a payment never charges anybody");
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment, Payer payer) {
      throw new AssertionError("Confirming a payment never charges anybody");
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      assertThat(events).last().as("no transaction is open").isEqualTo("commit");
      events.add("ask about " + reference.value());
      whileAsking.run();
      return shown;
    }
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      return run("begin", context, work);
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      return run("begin read", context, work);
    }

    private <T> T run(String begin, TenantContext context, Supplier<T> work) {
      assertThat(context).isEqualTo(CONTEXT);
      events.add(begin);
      try {
        T result = work.get();
        events.add("commit");
        return result;
      } catch (RuntimeException failure) {
        events.add("rolled back");
        throw failure;
      }
    }
  }

  /** Um pagamento, cuja versão avança a cada mudança. */
  private final class OnePaymentStore implements PaymentStore {

    private final PaymentId id = PaymentId.generate();
    private StoredPayment current;
    private boolean losesChanges;

    private Payment payment() {
      return current.payment();
    }

    private void put(Payment changed) {
      current =
          new StoredPayment(
              changed,
              PaymentProvider.SIMULATED,
              PurchaseFingerprint.of(PaidPlan.PRO, changed.method()),
              Optional.empty(),
              current == null ? 0 : current.version() + 1,
              BEFORE_IT,
              BEFORE_IT);
    }

    @Override
    public Optional<StoredPayment> find(TenantId tenantId, PaymentId paymentId) {
      events.add("find");
      assertThat(tenantId).isEqualTo(CONTEXT.tenantId());
      return Optional.ofNullable(current).filter(stored -> paymentId.equals(id));
    }

    @Override
    public Instant now() {
      return readAt;
    }

    @Override
    public Optional<LockedPayment> lock(TenantId tenantId, PaymentId paymentId) {
      events.add("lock payment");
      assertThat(tenantId).isEqualTo(CONTEXT.tenantId());
      assertThat(paymentId).isEqualTo(id);
      return Optional.of(new LockedPayment(current, lockedAt));
    }

    @Override
    public Optional<StoredPayment> update(
        Payment changed, Optional<PixCode> learned, long readVersion) {
      events.add("update " + changed.status());
      assertThat(learned).isEmpty();
      assertThat(readVersion).isEqualTo(current.version());
      if (losesChanges) {
        return Optional.empty();
      }
      put(changed);
      return Optional.of(current);
    }

    @Override
    public Optional<StoredPayment> insert(
        Payment created,
        PaymentProvider provider,
        IdempotencyKey key,
        RequestFingerprint fingerprint) {
      throw new AssertionError("Confirming a payment never creates one");
    }

    @Override
    public Optional<StoredPayment> findByKey(TenantId tenantId, IdempotencyKey key) {
      throw new AssertionError("A confirmation has no key");
    }

    @Override
    public Optional<StoredPayment> findOpen(TenantId tenantId) {
      throw new AssertionError("A confirmation is about one payment");
    }
  }
}
