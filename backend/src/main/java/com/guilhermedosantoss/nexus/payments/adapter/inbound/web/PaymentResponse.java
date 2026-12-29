package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import java.time.Instant;

/**
 * A payment as an OWNER of its organization sees it. There is no reference of the provider, because
 * nobody outside the platform needs it, and nothing of the payer or of a card, because none of it
 * is stored.
 *
 * @param id the server-generated identifier
 * @param plan the plan being bought
 * @param method how it is paid
 * @param status where the payment is; {@code CREATED} and {@code PROCESSING} are waiting for the
 *     provider, {@code AWAITING_PAYMENT} for the payer
 * @param amountCents how much, in whole cents
 * @param currency the currency of the amount, ISO 4217
 * @param periodDays how many days it buys, counted from the confirmation
 * @param pixCode the text to paste in the bank application, which is also what the QR code says;
 *     {@code null} for a card, and after the payment has an outcome; it no longer pays after {@code
 *     expiresAt}
 * @param expiresAt until when the Pix can be paid, ISO 8601 in UTC; {@code null} for a card
 * @param confirmedAt when the money was confirmed, ISO 8601 in UTC; {@code null} until then
 * @param createdAt the database's time of the creation, ISO 8601 in UTC
 */
public record PaymentResponse(
    String id,
    String plan,
    String method,
    String status,
    long amountCents,
    String currency,
    int periodDays,
    String pixCode,
    String expiresAt,
    String confirmedAt,
    String createdAt) {

  static PaymentResponse of(PaymentDetails payment) {
    return new PaymentResponse(
        payment.id().toString(),
        payment.plan().name(),
        payment.method().name(),
        payment.status().name(),
        payment.price().cents(),
        payment.price().currency().getCurrencyCode(),
        payment.periodDays(),
        payment.pixCode().map(PixCode::value).orElse(null),
        payment.expiresAt().map(Instant::toString).orElse(null),
        payment.confirmedAt().map(Instant::toString).orElse(null),
        payment.createdAt().toString());
  }

  /** Whoever has the code can pay with it, so it does not reach a log line. */
  @Override
  public String toString() {
    return "PaymentResponse[id=%s, method=%s, status=%s]".formatted(id, method, status);
  }
}
