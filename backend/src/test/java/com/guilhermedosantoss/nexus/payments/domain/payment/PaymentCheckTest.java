package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * When the provider is asked again (PAY-06): the wait that grows with the payment, the two moments
 * that it does not pass over, and the payments that are not asked about any more.
 */
class PaymentCheckTest {

  private static final Instant CREATED_AT = Instant.parse("2026-12-29T12:00:00Z");
  private static final Instant DEADLINE = Instant.parse("2026-12-29T12:30:00Z");
  private static final ProviderReference REFERENCE = new ProviderReference("ORDER-1");

  /** The whole life of a Pix that nobody pays, from the first check to the last look. */
  @Test
  void aPixThatNobodyPaysIsAskedAboutAFewTimesAndThenForgotten() {
    List<String> asked = new ArrayList<>();
    PaymentStatus status = PaymentStatus.AWAITING_PAYMENT;
    Instant now = CREATED_AT.plusSeconds(60);
    PaymentCheck check;
    do {
      asked.add(now.toString());
      check = checkOf(PaymentMethod.PIX, status, now).orElseThrow();
      if (!now.isBefore(DEADLINE.plusSeconds(120))) {
        status = PaymentStatus.EXPIRED;
      }
      now = check.next();
    } while (!check.last());

    assertThat(asked)
        .containsExactly(
            "2026-12-29T12:01:00Z",
            "2026-12-29T12:02:00Z",
            "2026-12-29T12:04:00Z",
            "2026-12-29T12:08:00Z",
            "2026-12-29T12:16:00Z",
            // Two minutes after the deadline: it expires, and the organization can buy again.
            "2026-12-29T12:32:00Z",
            // From here on only money that was late can be found.
            "2026-12-29T13:04:00Z",
            "2026-12-29T14:08:00Z",
            "2026-12-29T16:16:00Z",
            "2026-12-29T20:32:00Z",
            "2026-12-30T05:04:00Z",
            "2026-12-30T12:30:00Z");
  }

  /** No outcome means that somebody cannot buy, so it is asked about for as long as it takes. */
  @ParameterizedTest
  @CsvSource({
    "PT0S,   PT1M",
    "PT59S,  PT1M",
    "PT1M,   PT1M",
    "PT61S,  PT61S",
    "PT59M,  PT59M",
    "PT1H,   PT1H",
    "PT61M,  PT1H",
    "PT720H, PT1H"
  })
  void aCardWithoutOutcomeIsAskedAboutForEverAtMostOnceAnHour(Duration age, Duration wait) {
    for (PaymentStatus open : List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING)) {
      Instant now = CREATED_AT.plus(age);

      assertThat(checkOf(PaymentMethod.CREDIT_CARD, open, now))
          .contains(new PaymentCheck(now.plus(wait), false));
    }
  }

  /** The database may tell a time before the one it wrote, if its clock is corrected. */
  @Test
  void aClockThatWentBackStillWaitsAMinute() {
    Instant now = CREATED_AT.minusSeconds(3600);

    assertThat(checkOf(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING, now))
        .contains(new PaymentCheck(now.plusSeconds(60), false));
  }

  /** The organization waits for this moment to buy again, so the doubling does not pass over it. */
  @Test
  void anOpenPixIsAskedAboutAsSoonAsItCanBeGivenAsUnpaid() {
    Instant unpaidFrom = DEADLINE.plus(Payment.UNPAID_MARGIN);

    assertThat(next(PaymentStatus.AWAITING_PAYMENT, CREATED_AT.plusSeconds(20 * 60)))
        .isEqualTo(unpaidFrom);
    assertThat(next(PaymentStatus.AWAITING_PAYMENT, unpaidFrom.minusSeconds(1)))
        .isEqualTo(unpaidFrom);
    assertThat(next(PaymentStatus.AWAITING_PAYMENT, unpaidFrom))
        .as("already there and the provider did not answer: the wait goes on growing")
        .isEqualTo(unpaidFrom.plus(Duration.ofMinutes(32)));
  }

  /** A Pix given up may still be paid until its deadline, and the provider may show it later. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void aPixThatEndedWithoutMoneyIsWatchedForADayAfterItsDeadline(PaymentStatus over) {
    Instant lastLook = DEADLINE.plus(Duration.ofHours(24));

    assertThat(checkOf(PaymentMethod.PIX, over, CREATED_AT.plusSeconds(300)))
        .contains(new PaymentCheck(CREATED_AT.plusSeconds(600), false));
    assertThat(checkOf(PaymentMethod.PIX, over, lastLook.minusSeconds(1)))
        .contains(new PaymentCheck(lastLook, false));
    assertThat(checkOf(PaymentMethod.PIX, over, lastLook))
        .as("an answer now is enough; without one it is asked about again, later")
        .contains(new PaymentCheck(lastLook.plus(Duration.between(CREATED_AT, lastLook)), true));
  }

  @Test
  void whatCannotChangeAnyMoreIsNotAskedAbout() {
    Instant now = CREATED_AT.plusSeconds(300);
    for (PaymentMethod method : PaymentMethod.values()) {
      assertThat(checkOf(method, PaymentStatus.CONFIRMED, now)).as("paid by " + method).isEmpty();
    }
    for (PaymentStatus over : List.of(PaymentStatus.DECLINED, PaymentStatus.CANCELED)) {
      assertThat(checkOf(PaymentMethod.CREDIT_CARD, over, now)).as("a card " + over).isEmpty();
      assertThat(
              PaymentCheck.after(
                  payment(PaymentMethod.PIX, over, Optional.empty()), CREATED_AT, now))
          .as("a Pix that nobody can be asked about")
          .isEmpty();
    }
  }

  private static Instant next(PaymentStatus status, Instant now) {
    return checkOf(PaymentMethod.PIX, status, now).orElseThrow().next();
  }

  private static Optional<PaymentCheck> checkOf(
      PaymentMethod method, PaymentStatus status, Instant now) {
    return PaymentCheck.after(payment(method, status, Optional.of(REFERENCE)), CREATED_AT, now);
  }

  private static Payment payment(
      PaymentMethod method, PaymentStatus status, Optional<ProviderReference> reference) {
    return Payment.stored(
        new TenantId(UUID.randomUUID()),
        PaymentId.generate(),
        new IdentityId(UUID.randomUUID()),
        new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
        method,
        status,
        method.waitsForPayer() ? Optional.of(DEADLINE) : Optional.empty(),
        reference,
        status == PaymentStatus.CONFIRMED ? Optional.of(CREATED_AT) : Optional.empty());
  }
}
