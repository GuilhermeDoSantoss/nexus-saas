package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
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
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Confirming a payment (PAY-04) with the real aggregate and recording stand-ins for the store, the
 * provider and the other modules: the order of the steps, that nothing is open while the provider
 * is asked, and what each answer does to a payment in each status. The transaction, the locks and
 * the concurrency are proven against PostgreSQL in {@code PaymentConfirmationIntegrationTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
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

  // -------------------------------------------------------------------------------- the money came

  /** Everything that the confirmation does is between one begin and one commit. */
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

  /** The instant is the one read under the lock, for the payment and for the period alike. */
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

  /** Nobody of the organization did any of this, whoever started it. */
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

  /** The Pix is open here past its deadline and was paid: the money is what counts. */
  @Test
  void anOpenPixPaidAfterItsDeadlineIsConfirmed() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    lockedAt = DEADLINE.plusSeconds(60);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.ACTIVATED);
  }

  /** The charge is in order; what does not fit is a second period (GOV-39). */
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

  /** The notification came before the answer to the creation, whose reference is known since. */
  @Test
  void aPaymentHeardOfForTheFirstTimeGoesThroughProcessing() {
    given(PaymentMethod.CREDIT_CARD, PaymentStatus.CREATED);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(events).containsSubsequence("update PROCESSING", "update CONFIRMED", "activate");
  }

  // ----------------------------------------------------------------------- money that does not fit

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

  /** The provider shows the same money at every question. It is one event, not one for each. */
  @Test
  void theSameDivergenceIsAnEventOnlyOnce() {
    given(PaymentMethod.PIX, PaymentStatus.EXPIRED);
    shown = paid(PRICE);

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(auditedActions()).containsExactly("payment.divergence_detected");
  }

  /** A reference bound to the wrong payment: it is not known whose money it is. */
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

  // ---------------------------------------------------------------------------- no money will come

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

  /** The provider has one word for both. From the deadline on, it expired. */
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

  // ------------------------------------------------------------------------------ nothing is known

  /** No approval, no refusal and no transaction: there is nothing to write. */
  @Test
  void aChargeThatStillWaitsChangesNothing() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = pending();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(events).containsExactly("begin read", "find", "commit", "ask about CHARGE-1");
  }

  /** Silence is not an answer: however late it is, the Pix may have been paid. */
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

  // --------------------------------------------------------------------------- nobody paid the Pix

  /** The first instant at which a Pix that is not shown as paid is given as unpaid. */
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

  /** The payer may have paid between the question and now, and the answer would not know it. */
  @Test
  void anAnswerToAQuestionAskedBeforeTheMarginExpiresNothing() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    readAt = UNPAID_FROM.minusNanos(1000);
    lockedAt = UNPAID_FROM.plusSeconds(60);
    shown = pending();

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  /** The code to pay was in the answer that was lost, so nobody ever had it. */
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

  /** Where nothing is sold any more, an old Pix must not hold the organization for ever. */
  @Test
  void aPixThatNobodyCanAskAboutExpiresWithoutAProviderToo() {
    givenWithoutReference(PaymentMethod.PIX, PaymentStatus.PROCESSING);
    itIs(UNPAID_FROM);

    assertThat(useCase(Optional.empty()).execute(command()))
        .isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);
  }

  /** It may have been charged: only the provider or a person can tell (ADR-007, section 3). */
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

  /** The late answer to the creation brought what was missing: now there is what to ask. */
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

  /** The other answer was newer. Nothing is contradicted: ours only said "not yet". */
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

  /** A Pix that is over is still asked about, and "not paid" is the answer that ends the watch. */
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

  // ------------------------------------------------------------ the charge that a person located

  /** The provider says whose charge it is, and only then does the payment take it as its own. */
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

  /** It ended here without money, and there was some: the reference and the divergence are kept. */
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

  /** The reference is of this payment, and the amount is not: both are facts. */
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

  /** The provider says that the charge is of this payment, so the rest of the answer is too. */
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

  /** It is already over: the charge is worth knowing, and there is nothing left to decide. */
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

  /** A typing mistake must not decide what happens to a customer who may have paid. */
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

  /** Its time is over and nothing shows that it was paid, whoever said what about its charge. */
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

  /** The payment has its charge, so what somebody typed is not even asked about. */
  @Test
  void aPaymentThatKnowsItsChargeIgnoresTheLocatedOne() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = pending();

    assertThat(confirmWith(new ProviderReference("LOCATED-1")))
        .isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(events).contains("ask about CHARGE-1").doesNotContain("ask about LOCATED-1");
  }

  /**
   * The answer to the creation arrived late, with another charge. The payment keeps the first one
   * that it learned, and the money of the other is a second charge of the same purchase.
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

  // ------------------------------------------------------- the charge that the provider announced

  private static final ProviderReference ANNOUNCED = new ProviderReference("ANNOUNCED-1");

  /** The answer to the creation was lost, and the notification is what brings the charge. */
  @Test
  void anAnnouncedChargeIsTheOneAskedAboutAndConfirmsThePaymentThatDidNotKnowIt() {
    givenWithoutReference(PaymentMethod.CREDIT_CARD, PaymentStatus.CREATED);
    shown = paidWith(ANNOUNCED);

    assertThat(confirmAnnounced(ANNOUNCED)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(events).contains("ask about ANNOUNCED-1");
    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(store.payment().providerReference()).contains(ANNOUNCED);
  }

  /** Nothing else asks about a confirmed payment, and the provider would not speak for nothing. */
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
      shown = says;

      assertThat(confirmAnnounced(REFERENCE)).as(says.toString()).isEqualTo(outcome);
    });
    given(PaymentMethod.PIX, PaymentStatus.CONFIRMED);
    shown = paid(PRICE);
    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(activated).isNull();
    assertThat(divergences).isEmpty();
    assertThat(audited).isEmpty();
  }

  /** The creation was repeated and the provider made two charges. The money of both is real. */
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

  /** What became of it says nothing about the payment, which follows its own charge. */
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

  /** It may still be paid, and nothing else would look at it again. */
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

  /** The provider just said that something happened: giving the Pix as unpaid would be a guess. */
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
   * The same when it is the payment itself that is asked about: a charge that the provider
   * announced and did not answer about may be the one that nobody here knows. What a person located
   * is still asked about, and its money counts.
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

  /** Nobody else would look at it again, and the message says that something is happening. */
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

  /** The message named our payment, and the provider does not confirm it: nothing follows. */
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

  /** Its own charge, announced, answers exactly like in any other check. */
  @Test
  void theOwnChargeOfAnOpenPixAnnouncedAsUnpaidExpiresAfterTheMargin() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    itIs(UNPAID_FROM);
    shown = pending();

    assertThat(confirmAnnounced(REFERENCE)).isEqualTo(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(store.payment().status()).isEqualTo(PaymentStatus.EXPIRED);
  }

  // ------------------------------------------------------------- the payment moved in the meantime

  /** What decides is the payment under the lock, and not the one that was read before asking. */
  @Test
  void aPaymentConfirmedWhileTheProviderAnsweredIsNotConfirmedAgain() {
    given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
    shown = paid(PRICE);
    whileAsking = () -> store.put(at(PaymentMethod.PIX, PaymentStatus.CONFIRMED));

    assertThat(confirm()).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(activated).isNull();
    assertThat(audited).isEmpty();
  }

  /** An older answer, or the money leaving: nobody knows which, so it is said and not decided. */
  @Test
  void aRefusalOfAConfirmedPaymentIsReportedAndNothingChanges(CapturedOutput output) {
    for (ChargeObservation leaving : List.of(declined(), canceled())) {
      given(PaymentMethod.PIX, PaymentStatus.AWAITING_PAYMENT);
      lockedAt = DEADLINE.plusSeconds(1);
      shown = leaving;
      whileAsking = () -> store.put(at(PaymentMethod.PIX, PaymentStatus.CONFIRMED));

      assertThat(confirm()).isEqualTo(ConfirmationOutcome.CONTRADICTED);

      assertThat(store.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
      assertThat(audited).isEmpty();
    }
    assertThat(
            output.getAll().lines().filter(line -> line.contains(store.payment().id().toString())))
        .hasSize(2)
        .allSatisfy(line ->
            assertThat(line)
                .contains(" WARN ")
                .contains("is confirmed here and refused or canceled at the provider"));
  }

  /** Whichever step fails, the caller hears of it and the transaction does not commit. */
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
   * The payment is locked, so nobody else can change it: a change that finds another version is a
   * defect of this application. It must never go on as if the confirmation had been stored.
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

  // --------------------------------------------------------------------------------- the stand-ins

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

  /** Every answer that says something, about a charge that turns out to be of another payment. */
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

  /** The answer to the creation was lost, and nobody knows the charge. */
  private void givenWithoutReference(PaymentMethod method, PaymentStatus status) {
    store.put(payment(method, status, Optional.empty()));
  }

  /** The database's clock, before the provider is asked and under the lock. */
  private void itIs(Instant now) {
    readAt = now;
    lockedAt = now;
  }

  /** The payment of this test, always with the same identifier. */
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
    public PaymentProvider provider() {
      return name;
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment) {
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

  /** One payment, whose version moves with every change. */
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
