package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * When the provider is asked again about a payment, decided at the moment it is being asked ({@code
 * PAY-06}). Nothing comes after a payment about which nothing else can be found out.
 *
 * <p><b>The wait grows with the age of the payment.</b> The next question comes after as long as
 * the payment already exists: at one minute, two, four, eight. Most results arrive in the first
 * minutes, and a payment that has waited for hours will not be decided in the next second. The
 * number of attempts is not limited while there is no outcome, because giving up would leave the
 * organization unable to buy with nobody asking any more: the wait stops growing at one hour, and
 * the alert calls a person long before that.
 *
 * <p><b>Two moments are not left to chance</b>, and shorten the wait that would pass over them:
 *
 * <ul>
 *   <li>when an open Pix can be given as unpaid ({@link Payment#unpaidFrom}), which is when the
 *       organization becomes free to buy again;
 *   <li>the last look at a Pix that ended without money. Its code may have been paid after we gave
 *       it up, and asking is the only way to find that money ({@link
 *       DivergenceReason#LATE_PAYMENT}). A card has no such code: refused or canceled, nobody can
 *       pay it any more.
 * </ul>
 *
 * @param next when to ask again. It holds even if this question is never answered, because it is
 *     written down before asking
 * @param last whether an answer obtained now leaves nothing else to find out, and {@code next} is
 *     only for when there is none
 */
public record PaymentCheck(Instant next, boolean last) {

  /** The shortest wait, also for a payment that has just been created. */
  static final Duration SHORTEST_WAIT = Duration.ofMinutes(1);

  /** The longest wait while the payment has no outcome. */
  static final Duration LONGEST_WAIT = Duration.ofHours(1);

  /**
   * For how long after its deadline a Pix that ended without money is still looked at. A code stops
   * being payable at its deadline, so this is the time for the provider to show money that was
   * already on its way, and not for somebody to pay.
   */
  static final Duration LATE_MONEY_WATCH = Duration.ofHours(24);

  public PaymentCheck {
    Objects.requireNonNull(next, "next");
  }

  /**
   * What comes after the question that is being asked at {@code now}.
   *
   * @param payment the payment as it is now
   * @param createdAt when it was created, at the same clock as {@code now}
   * @return empty when there is nothing to find out, and the provider is not even asked now
   */
  public static Optional<PaymentCheck> after(Payment payment, Instant createdAt, Instant now) {
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(now, "now");
    Duration age = longer(Duration.between(createdAt, now), SHORTEST_WAIT);
    if (!payment.status().isTerminal()) {
      Instant next = now.plus(shorter(age, LONGEST_WAIT));
      return Optional.of(new PaymentCheck(notPassing(payment.unpaidFrom(), now, next), false));
    }
    if (!mayStillReceiveMoney(payment)) {
      return Optional.empty();
    }
    Optional<Instant> lastLook = payment.expiresAt().map(end -> end.plus(LATE_MONEY_WATCH));
    return Optional.of(
        new PaymentCheck(
            notPassing(lastLook, now, now.plus(age)),
            lastLook.filter(moment -> !now.isBefore(moment)).isPresent()));
  }

  /**
   * A Pix that ended without money and that the provider can be asked about. A confirmed payment is
   * not one: what could still happen to it, a reversal, is not automated (ADR-012).
   */
  private static boolean mayStillReceiveMoney(Payment finished) {
    return finished.status() != PaymentStatus.CONFIRMED
        && finished.method().waitsForPayer()
        && finished.providerReference().isPresent();
  }

  /** {@code next}, or {@code moment} when it is still ahead and comes first. */
  private static Instant notPassing(Optional<Instant> moment, Instant now, Instant next) {
    return moment.filter(ahead -> ahead.isAfter(now) && ahead.isBefore(next)).orElse(next);
  }

  private static Duration longer(Duration one, Duration other) {
    return one.compareTo(other) >= 0 ? one : other;
  }

  private static Duration shorter(Duration one, Duration other) {
    return one.compareTo(other) <= 0 ? one : other;
  }
}
