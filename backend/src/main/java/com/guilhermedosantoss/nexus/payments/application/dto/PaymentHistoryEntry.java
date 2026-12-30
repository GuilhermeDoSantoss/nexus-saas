package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A payment in the history of its organization ({@code PAY-10}, FR-PAY-11): what was bought, how,
 * for how much, when and how it ended, with what happened to its money afterwards.
 *
 * <p><b>Why the status is not enough.</b> The outcome of a payment is final, and money does not
 * always respect it. A Pix paid after its deadline stays {@code EXPIRED}; a payment that was
 * returned, or that was confirmed with another period in force and started none, stays {@code
 * CONFIRMED}. {@code divergences} and {@code reversals} say so. Both are empty for almost every
 * payment.
 *
 * <p><b>What it leaves out.</b> The code of a Pix, which pays: whoever wants to go on with an open
 * payment reads that one payment ({@link PaymentDetails}). The reference at the provider, who asked
 * for the payment, the idempotency key, and the operator and the request behind a treatment, which
 * only the platform needs. Nothing of a payer or of a card is stored to begin with ({@code
 * GOV-19}).
 *
 * @param id our identifier, the one that the payment is read by
 * @param plan what was bought
 * @param method how it is paid
 * @param status where the payment is
 * @param price how much, as the catalog said when it was created
 * @param periodDays how many days were on sale; whether they started is not for this number to say
 * @param expiresAt until when a Pix can or could be paid; empty for a card
 * @param confirmedAt when the money was confirmed; empty when it was not
 * @param createdAt when it was created
 * @param divergences money that arrived for this payment and bought nothing, the oldest first
 * @param reversals money of the period that this payment bought and that went back, the oldest
 *     first
 */
public record PaymentHistoryEntry(
    PaymentId id,
    PaidPlan plan,
    PaymentMethod method,
    PaymentStatus status,
    Money price,
    int periodDays,
    Optional<Instant> expiresAt,
    Optional<Instant> confirmedAt,
    Instant createdAt,
    List<DivergentMoney> divergences,
    List<Reversal> reversals) {

  public PaymentHistoryEntry {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(price, "price");
    Objects.requireNonNull(expiresAt, "expiresAt");
    Objects.requireNonNull(confirmedAt, "confirmedAt");
    Objects.requireNonNull(createdAt, "createdAt");
    divergences = List.copyOf(Objects.requireNonNull(divergences, "divergences"));
    reversals = List.copyOf(Objects.requireNonNull(reversals, "reversals"));
  }

  /** This payment with what happened to its money, which is read after the page is known. */
  public PaymentHistoryEntry with(List<DivergentMoney> divergences, List<Reversal> reversals) {
    return new PaymentHistoryEntry(
        id,
        plan,
        method,
        status,
        price,
        periodDays,
        expiresAt,
        confirmedAt,
        createdAt,
        divergences,
        reversals);
  }

  /** Where the page after this payment starts. */
  public PaymentCursor position() {
    return new PaymentCursor(createdAt, id);
  }
}
