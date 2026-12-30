package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * When the provider is asked again about a payment, decided at the moment it is being asked ({@code
 * PAY-06}). Nothing comes after a payment about which nothing else can be found out.
 *
 * <p><b>The wait grows with the age of the question.</b> The next one comes after as long as there
 * has been something to ask: at one minute, two, four, eight. For almost every payment that is
 * since it was created. For one whose charge a person located later, it is since then. Most results
 * arrive in the first minutes, and what has waited for hours will not be decided in the next
 * second.
 *
 * <p><b>It stops growing at one hour.</b> While there is no outcome the number of attempts is not
 * limited, because giving up would leave the organization unable to buy with nobody asking any
 * more; the alert calls a person long before that. The alert of the checks that fail also counts on
 * this limit: it looks a few hours back, and two failures of one payment have to fit in there.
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
 * <p><b>A finished payment whose charge a person located</b> is watched the same way, counted from
 * that moment: the answer that would have named the charge was lost, or the money was seen at the
 * provider after our last look ({@code GOV-39}).
 *
 * <p><b>When the last look has no answer</b>, the payment is asked about again until there is one,
 * and each wait is then as long as the time already spent: a day, two, four. Nothing is lost to a
 * provider that was away, and a charge that it does not know, mistyped, costs almost nothing.
 *
 * @param next when to ask again. It holds even if this question is never answered, because it is
 *     written down before asking
 * @param last whether an answer obtained now leaves nothing else to find out, and {@code next} is
 *     only for when there is none
 */
public record PaymentCheck(Instant next, boolean last) {

  /** The shortest wait, also for a payment that has just been created. */
  static final Duration SHORTEST_WAIT = Duration.ofMinutes(1);

  /** The longest wait until the last look. */
  static final Duration LONGEST_WAIT = Duration.ofHours(1);

  /**
   * For how long after its deadline a Pix that ended without money is still looked at. A code stops
   * being payable at its deadline, so this is the time for the provider to show money that was
   * already on its way, and not for somebody to pay. A charge located by a person has the same time
   * from the moment it was located, for a provider that is out of reach just then.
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
   * @param locatedAt when a person last said that the charge of the payment is to be looked at, at
   *     the same clock
   * @return empty when there is nothing to find out, and the provider is not even asked now
   */
  public static Optional<PaymentCheck> after(
      Payment payment, Instant createdAt, Optional<Instant> locatedAt, Instant now) {
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(locatedAt, "locatedAt");
    Objects.requireNonNull(now, "now");
    Duration age = longer(Duration.between(locatedAt.orElse(createdAt), now), SHORTEST_WAIT);
    Instant next = now.plus(shorter(age, LONGEST_WAIT));
    if (!payment.status().isTerminal()) {
      return Optional.of(new PaymentCheck(notPassing(payment.unpaidFrom(), now, next), false));
    }
    return watchedFrom(payment, locatedAt)
        .map(start -> start.plus(LATE_MONEY_WATCH))
        .map(lastLook ->
            now.isBefore(lastLook)
                ? new PaymentCheck(notPassing(Optional.of(lastLook), now, next), false)
                : new PaymentCheck(now.plus(age), true));
  }

  /**
   * From when the money of a payment that ended without it is watched for; empty when it cannot
   * appear any more, or there is no charge to ask about. Of the deadline of the payer and what a
   * person said, the later counts: looking again never shortens the watch. A confirmed payment is
   * not watched: what could still happen to it, a reversal, is not automated (ADR-012).
   */
  private static Optional<Instant> watchedFrom(Payment finished, Optional<Instant> located) {
    if (finished.status() == PaymentStatus.CONFIRMED) {
      return Optional.empty();
    }
    Optional<Instant> deadline =
        finished.providerReference().flatMap(charge -> finished.expiresAt());
    return Stream.concat(deadline.stream(), located.stream()).max(Comparator.naturalOrder());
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
