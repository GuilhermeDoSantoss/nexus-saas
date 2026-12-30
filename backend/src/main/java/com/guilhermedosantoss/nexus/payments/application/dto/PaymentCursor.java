package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import java.time.Instant;
import java.util.Objects;

/**
 * Position in the payment history ({@code PAY-10}, {@code API-02}): the creation time and the
 * identifier of the last payment of the previous page. Neither ever changes, so a payment that is
 * confirmed or refused between two pages keeps its place.
 *
 * <p>A position, never a permission: who may read is decided again on every page.
 *
 * @param createdAt creation time of the last payment shown, at the database's microsecond precision
 * @param id identifier of the last payment shown
 */
public record PaymentCursor(Instant createdAt, PaymentId id) {

  public PaymentCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
