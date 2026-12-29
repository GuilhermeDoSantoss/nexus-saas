package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The payment domain ({@code PAY-01}, {@code GOV-05}, {@code GOV-39}): every one of the 49 pairs of
 * statuses against the documented state machine, what an observation does to a payment in each
 * status and by each method, what a person may give up, and what received money does, including the
 * money that does not fit.
 */
class PaymentRulesTest {

  private static final PaymentId PAYMENT = new PaymentId(UUID.randomUUID());
  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId OWNER = new IdentityId(UUID.randomUUID());
  private static final Money PRICE = Money.brl(4990);
  private static final PurchaseTerms TERMS = new PurchaseTerms(PaidPlan.PRO, PRICE, 30);
  private static final ProviderReference REFERENCE = new ProviderReference("ORDER-1");
  private static final Instant DEADLINE = Instant.parse("2026-12-29T12:30:00Z");
  private static final Instant NOW = Instant.parse("2026-12-29T12:31:00Z");

  // The documented table (state-machines.md, section 2), written out independently of the enum.
  private static final Map<PaymentStatus, Set<PaymentStatus>> DOCUMENTED =
      Map.of(
          PaymentStatus.CREATED,
              EnumSet.of(
                  PaymentStatus.AWAITING_PAYMENT,
                  PaymentStatus.PROCESSING,
                  PaymentStatus.DECLINED,
                  PaymentStatus.CANCELED),
          PaymentStatus.AWAITING_PAYMENT,
              EnumSet.of(
                  PaymentStatus.PROCESSING,
                  PaymentStatus.CONFIRMED,
                  PaymentStatus.DECLINED,
                  PaymentStatus.EXPIRED,
                  PaymentStatus.CANCELED),
          PaymentStatus.PROCESSING,
              EnumSet.of(
                  PaymentStatus.AWAITING_PAYMENT,
                  PaymentStatus.CONFIRMED,
                  PaymentStatus.DECLINED,
                  PaymentStatus.EXPIRED,
                  PaymentStatus.CANCELED),
          PaymentStatus.CONFIRMED, EnumSet.noneOf(PaymentStatus.class),
          PaymentStatus.DECLINED, EnumSet.noneOf(PaymentStatus.class),
          PaymentStatus.EXPIRED, EnumSet.noneOf(PaymentStatus.class),
          PaymentStatus.CANCELED, EnumSet.noneOf(PaymentStatus.class));

  static Stream<Arguments> everyPairOfStatuses() {
    return Stream.of(PaymentStatus.values())
        .flatMap(from -> Stream.of(PaymentStatus.values()).map(to -> Arguments.of(from, to)));
  }

  @ParameterizedTest(name = "{0} → {1}")
  @MethodSource("everyPairOfStatuses")
  void theTableIsTheDocumentedOne(PaymentStatus from, PaymentStatus to) {
    assertThat(from.allowsTransitionTo(to)).isEqualTo(DOCUMENTED.get(from).contains(to));
  }

  /** The four outcomes are terminal and nothing else is. */
  @ParameterizedTest
  @EnumSource(PaymentStatus.class)
  void onlyTheFourOutcomesAreTerminal(PaymentStatus status) {
    assertThat(status.isTerminal())
        .isEqualTo(
            EnumSet.of(
                    PaymentStatus.CONFIRMED,
                    PaymentStatus.DECLINED,
                    PaymentStatus.EXPIRED,
                    PaymentStatus.CANCELED)
                .contains(status));
  }

  /**
   * The pairs whose destination a caller can ask for by name. {@code CREATED} has no method that
   * leads to it, and {@code CONFIRMED} is only reached with money: the tests of {@code settle}
   * below cover it from each of the seven statuses.
   */
  static Stream<Arguments> everyMoveACallerCanAskFor() {
    return everyPairOfStatuses()
        .filter(pair ->
            pair.get()[1] != PaymentStatus.CREATED && pair.get()[1] != PaymentStatus.CONFIRMED);
  }

  /**
   * What the documents say of an observation that changes nothing: the same status again, or
   * anything about a finished payment, except a refusal or a cancellation of money that had been
   * confirmed.
   */
  private static boolean absorbed(PaymentStatus from, PaymentStatus to) {
    boolean moneyLeaving =
        from == PaymentStatus.CONFIRMED
            && EnumSet.of(PaymentStatus.DECLINED, PaymentStatus.CANCELED).contains(to);
    return from == to || (DOCUMENTED.get(from).isEmpty() && !moneyLeaving);
  }

  /**
   * The table through the payment itself: an allowed move yields the payment in the new status with
   * the same purchase, an observation that came late or twice is no change, and every other move is
   * refused.
   */
  @ParameterizedTest(name = "{0} → {1}")
  @MethodSource("everyMoveACallerCanAskFor")
  void everyMoveOfAPixFollowsTheTable(PaymentStatus from, PaymentStatus to) {
    Payment payment = pix(from);

    if (absorbed(from, to)) {
      assertThat(move(payment, to)).isEmpty();
    } else if (DOCUMENTED.get(from).contains(to)) {
      Payment moved = move(payment, to).orElseThrow();
      assertThat(moved.status()).isEqualTo(to);
      assertSamePurchase(moved, payment);
      assertThat(moved.providerReference()).contains(REFERENCE);
      assertThat(moved.confirmedAt()).isEmpty();
    } else {
      assertThatThrownBy(() -> move(payment, to))
          .isInstanceOfSatisfying(
              InvalidPaymentTransitionException.class,
              refused -> {
                assertThat(refused.code()).isEqualTo(InvalidPaymentTransitionException.CODE);
                assertThat(refused.category()).isEqualTo(ErrorCategory.CONFLICT);
              });
    }
    assertThat(payment.status()).as("the payment itself never changes").isEqualTo(from);
  }

  @Test
  void aNewPaymentIsRegisteredBeforeTheProviderIsCalled() {
    Payment payment =
        Payment.create(TENANT, OWNER, TERMS, PaymentMethod.PIX, Optional.of(DEADLINE));

    assertThat(payment.status()).isEqualTo(PaymentStatus.CREATED);
    assertThat(payment.tenantId()).isEqualTo(TENANT);
    assertThat(payment.requestedBy()).isEqualTo(OWNER);
    assertThat(payment.terms()).isEqualTo(TERMS);
    assertThat(payment.expiresAt()).contains(DEADLINE);
    assertThat(payment.providerReference()).isEmpty();
    assertThat(payment.confirmedAt()).isEmpty();
    assertThat(payment.id())
        .isNotEqualTo(
            Payment.create(TENANT, OWNER, TERMS, PaymentMethod.PIX, Optional.of(DEADLINE)).id());
  }

  // ---- The differences between a Pix and a card.

  @Test
  void aPixHasADeadlineAndACardHasNone() {
    assertThatThrownBy(
            () -> Payment.create(TENANT, OWNER, TERMS, PaymentMethod.PIX, Optional.empty()))
        .isInstanceOf(IllegalStateException.class);
    for (PaymentMethod card : EnumSet.of(PaymentMethod.DEBIT_CARD, PaymentMethod.CREDIT_CARD)) {
      assertThatThrownBy(() -> Payment.create(TENANT, OWNER, TERMS, card, Optional.of(DEADLINE)))
          .isInstanceOf(IllegalStateException.class);
    }
  }

  /** The five statuses a card can be in, each to every status a caller can ask for. */
  static Stream<Arguments> everyMoveOfACard() {
    return Stream.of(PaymentMethod.DEBIT_CARD, PaymentMethod.CREDIT_CARD)
        .flatMap(card ->
            everyMoveACallerCanAskFor()
                .filter(pair ->
                    pair.get()[0] != PaymentStatus.AWAITING_PAYMENT
                        && pair.get()[0] != PaymentStatus.EXPIRED)
                .map(pair -> Arguments.of(card, pair.get()[0], pair.get()[1])));
  }

  /** The same table for the cards, without the two statuses that only a Pix has. */
  @ParameterizedTest(name = "{0}: {1} → {2}")
  @MethodSource("everyMoveOfACard")
  void everyMoveOfACardFollowsTheTableWithoutWaitingOrExpiring(
      PaymentMethod card, PaymentStatus from, PaymentStatus to) {
    Payment payment = card(card, from);
    boolean onlyAPix = to == PaymentStatus.AWAITING_PAYMENT || to == PaymentStatus.EXPIRED;

    if (absorbed(from, to)) {
      assertThat(move(payment, to)).isEmpty();
    } else if (DOCUMENTED.get(from).contains(to) && !onlyAPix) {
      assertThat(move(payment, to).orElseThrow().status()).isEqualTo(to);
    } else if (DOCUMENTED.get(from).contains(to)) {
      assertThatThrownBy(() -> move(payment, to))
          .as("allowed by the table, and not for a card")
          .isInstanceOf(IllegalStateException.class);
    } else {
      assertThatThrownBy(() -> move(payment, to))
          .isInstanceOf(InvalidPaymentTransitionException.class);
    }
  }

  /**
   * An unknown result of a card is not closed by the passing of time, nor by the organization,
   * which would then be free to start another charge: this one could have been paid.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentMethod.class,
      names = {"DEBIT_CARD", "CREDIT_CARD"})
  void anUnknownCardIsClosedNeitherByTimeNorByAWish(PaymentMethod card) {
    Payment unknown = card(card, PaymentStatus.PROCESSING);

    assertThatThrownBy(() -> unknown.awaitPayer(DEADLINE))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> unknown.expire(Instant.MAX)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(unknown::giveUp).isInstanceOf(InvalidPaymentTransitionException.class);
    assertThatThrownBy(() -> card(card, PaymentStatus.AWAITING_PAYMENT))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> card(card, PaymentStatus.EXPIRED))
        .isInstanceOf(IllegalStateException.class);
  }

  /** The rest of the life of a card is the same, down to the confirmation. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentMethod.class,
      names = {"DEBIT_CARD", "CREDIT_CARD"})
  void aCardIsProcessedAndThenConfirmedOrRefused(PaymentMethod card) {
    Payment created = Payment.create(TENANT, OWNER, TERMS, card, Optional.empty());
    Payment processing =
        created.identifyAs(REFERENCE).orElseThrow().startProcessing().orElseThrow();

    assertThat(processing.decline().orElseThrow().status()).isEqualTo(PaymentStatus.DECLINED);
    assertThat(processing.cancelVerified().orElseThrow().status())
        .isEqualTo(PaymentStatus.CANCELED);
    assertThat(processing.settle(new ReceivedMoney(created.id(), REFERENCE, PRICE), NOW))
        .isInstanceOf(Settlement.Confirmed.class);
  }

  /** Until the deadline the payer can still pay; from that instant on, the wait may end. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"AWAITING_PAYMENT", "PROCESSING"})
  void aPixOnlyExpiresFromItsDeadlineOn(PaymentStatus open) {
    Payment payment = pix(open);

    assertThatThrownBy(() -> payment.expire(DEADLINE.minusNanos(1)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(payment.expire(DEADLINE).orElseThrow().status()).isEqualTo(PaymentStatus.EXPIRED);
  }

  /**
   * The deadline that counts is the one of the provider. With the one asked for, the organization
   * would be free to start another charge while the code of this one could still be paid.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CREATED", "AWAITING_PAYMENT", "PROCESSING"})
  void theDeadlineOfTheProviderReplacesTheOneAskedFor(PaymentStatus open) {
    Instant atTheProvider = DEADLINE.plus(Duration.ofHours(24));

    Payment waiting = pix(open).awaitPayer(atTheProvider).orElseThrow();

    assertThat(waiting.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(waiting.expiresAt()).contains(atTheProvider);
    assertThat(waiting.providerReference()).contains(REFERENCE);
    assertThat(waiting.awaitPayer(atTheProvider)).isEmpty();
    assertThatThrownBy(() -> waiting.expire(DEADLINE)).isInstanceOf(IllegalStateException.class);
    assertThat(waiting.expire(atTheProvider)).isPresent();
  }

  // ---- What a person may give up.

  /**
   * Only a charge that is certainly not paid yet: the rest is closed by what the provider shows.
   */
  @ParameterizedTest
  @EnumSource(PaymentStatus.class)
  void onlyAPixThatWaitsForThePayerCanBeGivenUp(PaymentStatus status) {
    Payment payment = pix(status);

    if (status == PaymentStatus.AWAITING_PAYMENT) {
      Payment givenUp = payment.giveUp().orElseThrow();
      assertThat(givenUp.status()).isEqualTo(PaymentStatus.CANCELED);
      assertThat(givenUp.providerReference()).contains(REFERENCE);
      assertSamePurchase(givenUp, payment);
    } else if (status == PaymentStatus.CANCELED) {
      assertThat(payment.giveUp()).isEmpty();
    } else {
      assertThatThrownBy(payment::giveUp).isInstanceOf(InvalidPaymentTransitionException.class);
    }
  }

  // ---- The reference at the provider.

  /** Nobody can pay a charge that does not exist at the provider. */
  @Test
  void aPixOnlyWaitsForThePayerOnceItHasAReference() {
    Payment created =
        Payment.create(TENANT, OWNER, TERMS, PaymentMethod.PIX, Optional.of(DEADLINE));

    assertThatThrownBy(() -> created.awaitPayer(DEADLINE))
        .isInstanceOf(IllegalStateException.class);

    Payment waiting =
        created.identifyAs(REFERENCE).orElseThrow().awaitPayer(DEADLINE).orElseThrow();
    assertThat(waiting.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(waiting.providerReference()).contains(REFERENCE);
  }

  /**
   * The answer to the creation was lost and the reference arrives later, in whatever status the
   * payment is by then. It changes nothing else, is learned once and is never replaced.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CREATED", "PROCESSING", "DECLINED", "EXPIRED", "CANCELED"})
  void theReferenceIsLearnedOnceInAnyStatus(PaymentStatus status) {
    Payment unidentified = pix(status, Optional.empty());

    Payment identified = unidentified.identifyAs(REFERENCE).orElseThrow();

    assertThat(identified.providerReference()).contains(REFERENCE);
    assertThat(identified.status()).isEqualTo(status);
    assertSamePurchase(identified, unidentified);
    assertThat(identified.identifyAs(REFERENCE)).isEmpty();
    assertThatThrownBy(() -> identified.identifyAs(new ProviderReference("ORDER-2")))
        .isInstanceOf(IllegalStateException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", " ", "ORDER 1", "ORDER/1", "../ORDER", "ORDER\n1", "ORDER?x=1", "ÓRDEM"})
  void aReferenceIsSafeInAPathAndInALog(String outside) {
    assertThatThrownBy(() -> new ProviderReference(outside))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Not the identifier of a charge at the provider");
  }

  @Test
  void aReferenceHasAtMostSixtyFourCharacters() {
    assertThat(new ProviderReference("A".repeat(64)).value()).hasSize(64);
    assertThatThrownBy(() -> new ProviderReference("A".repeat(65)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // ---- What received money does.

  /** The exact amount, for a charge that is open here: the one way to a confirmed payment. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"AWAITING_PAYMENT", "PROCESSING"})
  void theExactAmountConfirmsAnOpenPayment(PaymentStatus open) {
    Payment payment = pix(open);

    // NOW is after the deadline: the provider accepted the money, so it is not refused here.
    Settlement settlement = payment.settle(received(PRICE), NOW);

    assertThat(settlement)
        .isInstanceOfSatisfying(
            Settlement.Confirmed.class,
            confirmed -> {
              assertThat(confirmed.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
              assertThat(confirmed.payment().confirmedAt()).contains(NOW);
              assertThat(confirmed.payment().providerReference()).contains(REFERENCE);
              assertSamePurchase(confirmed.payment(), payment);
            });
    assertThat(payment.status()).isEqualTo(open);
  }

  /** The second of two confirmations: nothing to write, nothing to activate. */
  @Test
  void theSameMoneyAgainChangesNothing() {
    Payment confirmed = pix(PaymentStatus.CONFIRMED);

    assertThat(confirmed.settle(received(PRICE), NOW.plus(Duration.ofDays(1))))
        .isEqualTo(new Settlement.AlreadyConfirmed());
    assertThat(confirmed.confirmedAt()).contains(NOW);
  }

  static Stream<Money> otherAmounts() {
    return Stream.of(
        Money.brl(4989),
        Money.brl(4991),
        Money.brl(1),
        Money.brl(499000),
        new Money(4990, Currency.getInstance("USD")));
  }

  /**
   * One cent less, one cent more, or the right number in another currency: not confirmed, and the
   * money is handed back to be recorded. A payment already confirmed notices it too.
   */
  @ParameterizedTest
  @MethodSource("otherAmounts")
  void anotherAmountNeverConfirmsAndIsNeverLost(Money amount) {
    for (PaymentStatus status :
        EnumSet.of(
            PaymentStatus.AWAITING_PAYMENT, PaymentStatus.PROCESSING, PaymentStatus.CONFIRMED)) {
      assertThat(pix(status).settle(received(amount), NOW))
          .as(status.name())
          .isEqualTo(new Settlement.Divergent(DivergenceReason.AMOUNT_MISMATCH, received(amount)));
    }
  }

  /**
   * The creation was repeated and the provider made two charges for the same payment. The money of
   * the one that the payment does not follow is reported in every status, even with the exact
   * price.
   */
  @ParameterizedTest
  @EnumSource(PaymentStatus.class)
  void moneyOfASecondChargeOfTheSamePaymentIsNeverLost(PaymentStatus status) {
    ReceivedMoney second = new ReceivedMoney(PAYMENT, new ProviderReference("ORDER-2"), PRICE);

    assertThat(pix(status).settle(second, NOW))
        .isEqualTo(new Settlement.Divergent(DivergenceReason.ANOTHER_CHARGE, second));
  }

  /** Money for a charge closed here without payment is late, whatever the amount. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void moneyForAClosedPaymentIsLateAndIsNeverLost(PaymentStatus closed) {
    for (Money amount : new Money[] {PRICE, Money.brl(4989)}) {
      assertThat(pix(closed).settle(received(amount), NOW))
          .isEqualTo(new Settlement.Divergent(DivergenceReason.LATE_PAYMENT, received(amount)));
    }
  }

  /**
   * There is no shortcut from a payment that never heard from the provider: the caller registers
   * that first, and then the money, right or wrong, is treated as in any other open payment.
   */
  @Test
  void aPaymentThatNeverHeardFromTheProviderIsNotConfirmed() {
    assertThatThrownBy(() -> pix(PaymentStatus.CREATED).settle(received(PRICE), NOW))
        .isInstanceOf(InvalidPaymentTransitionException.class);
  }

  /**
   * Every charge costs the same, so the amount cannot tell whose money it is: the charge has to
   * show this payment, even when its reference is the one written here. A payment whose reference
   * is not known is not settled either.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"PROCESSING", "EXPIRED"})
  void moneyOfAnotherPaymentIsRefused(PaymentStatus status) {
    ReceivedMoney ofAnother = new ReceivedMoney(PaymentId.generate(), REFERENCE, PRICE);

    assertThatThrownBy(() -> pix(status).settle(ofAnother, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> pix(status, Optional.empty()).settle(received(PRICE), NOW))
        .isInstanceOf(IllegalStateException.class);
  }

  // ---- What is stored is checked again, and what is bought is well formed.

  @Test
  void aStoredPaymentThatBreaksAnInvariantIsNotRestored() {
    assertThatThrownBy(() -> pix(PaymentStatus.AWAITING_PAYMENT, Optional.empty()))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> pix(PaymentStatus.CONFIRMED, Optional.empty()))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> storedPix(PaymentStatus.CONFIRMED, Optional.empty()))
        .as("confirmed at no instant")
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> storedPix(PaymentStatus.CANCELED, Optional.of(NOW)))
        .as("an instant of confirmation without a confirmation")
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aPurchaseIsInRealAndBuysAtLeastOneDay() {
    assertThatThrownBy(
            () -> new PurchaseTerms(PaidPlan.PRO, new Money(4990, Currency.getInstance("USD")), 30))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PurchaseTerms(PaidPlan.PRO, PRICE, 0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aPaymentIdentifierIsARandomUuid() {
    assertThat(PaymentId.generate().value().version()).isEqualTo(4);
    assertThatThrownBy(() -> new PaymentId(new UUID(0L, 0L)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Optional<Payment> move(Payment payment, PaymentStatus to) {
    return switch (to) {
      case AWAITING_PAYMENT -> payment.awaitPayer(DEADLINE);
      case PROCESSING -> payment.startProcessing();
      case DECLINED -> payment.decline();
      case EXPIRED -> payment.expire(NOW);
      case CANCELED -> payment.cancelVerified();
      case CREATED, CONFIRMED -> throw new AssertionError("no method moves a payment to " + to);
    };
  }

  private static void assertSamePurchase(Payment after, Payment before) {
    assertThat(after.id()).isEqualTo(before.id());
    assertThat(after.tenantId()).isEqualTo(before.tenantId());
    assertThat(after.requestedBy()).isEqualTo(before.requestedBy());
    assertThat(after.terms()).isEqualTo(before.terms());
    assertThat(after.method()).isEqualTo(before.method());
    assertThat(after.expiresAt()).isEqualTo(before.expiresAt());
  }

  private static ReceivedMoney received(Money amount) {
    return new ReceivedMoney(PAYMENT, REFERENCE, amount);
  }

  private static Payment pix(PaymentStatus status) {
    return pix(status, Optional.of(REFERENCE));
  }

  private static Payment pix(PaymentStatus status, Optional<ProviderReference> reference) {
    return stored(PaymentMethod.PIX, status, Optional.of(DEADLINE), reference, instantOf(status));
  }

  private static Payment storedPix(PaymentStatus status, Optional<Instant> confirmedAt) {
    return stored(
        PaymentMethod.PIX, status, Optional.of(DEADLINE), Optional.of(REFERENCE), confirmedAt);
  }

  private static Payment card(PaymentMethod card, PaymentStatus status) {
    return stored(card, status, Optional.empty(), Optional.of(REFERENCE), instantOf(status));
  }

  private static Optional<Instant> instantOf(PaymentStatus status) {
    return status == PaymentStatus.CONFIRMED ? Optional.of(NOW) : Optional.empty();
  }

  private static Payment stored(
      PaymentMethod method,
      PaymentStatus status,
      Optional<Instant> expiresAt,
      Optional<ProviderReference> reference,
      Optional<Instant> confirmedAt) {
    return Payment.stored(
        TENANT, PAYMENT, OWNER, TERMS, method, status, expiresAt, reference, confirmedAt);
  }
}
