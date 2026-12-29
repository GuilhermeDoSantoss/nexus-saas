package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A payment as its organization may see it. It leaves out what only the platform needs: the
 * reference at the provider, which provider it is and the version. There is nothing of the payer to
 * leave out, because nothing of the payer is stored ({@code GOV-19}).
 *
 * @param id our identifier, the one that the payment is read by
 * @param plan what is being bought
 * @param method how it is paid
 * @param status where the payment is
 * @param price how much, as the catalog said when it was created
 * @param periodDays how many days it buys, counted from the confirmation
 * @param pixCode the code to pay, while a Pix has no outcome; it no longer pays after {@code
 *     expiresAt}
 * @param expiresAt until when a Pix can be paid; empty for a card
 * @param confirmedAt when the money was confirmed; empty until then
 * @param createdAt when it was created
 */
public record PaymentDetails(
    PaymentId id,
    PaidPlan plan,
    PaymentMethod method,
    PaymentStatus status,
    Money price,
    int periodDays,
    Optional<PixCode> pixCode,
    Optional<Instant> expiresAt,
    Optional<Instant> confirmedAt,
    Instant createdAt) {

  public PaymentDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(price, "price");
    Objects.requireNonNull(pixCode, "pixCode");
    Objects.requireNonNull(expiresAt, "expiresAt");
    Objects.requireNonNull(confirmedAt, "confirmedAt");
    Objects.requireNonNull(createdAt, "createdAt");
  }

  /**
   * Whether the provider still has to say something before anybody can act: the charge was not
   * answered yet, or its result is unknown. A Pix that waits for the payer is not in this case,
   * because the next step is the payer's.
   */
  public boolean resultPending() {
    return status == PaymentStatus.CREATED || status == PaymentStatus.PROCESSING;
  }
}
