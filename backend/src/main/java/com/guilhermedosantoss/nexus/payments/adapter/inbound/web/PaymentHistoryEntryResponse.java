package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.DivergentMoney;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import java.time.Instant;
import java.util.List;

/**
 * A payment in the history that an OWNER of its organization reads ({@code PAY-10}). The code of a
 * Pix is not here: a page that goes on with an open payment reads it at its own address. Neither is
 * anything that identifies the charge at the provider, or who treated it.
 *
 * @param id the server-generated identifier, which reads the payment at its own address
 * @param plan the plan that was bought
 * @param method how it is paid
 * @param status where the payment is; the outcome is final, even when its money went back
 * @param amountCents how much was charged, in whole cents
 * @param currency the currency of the amount, ISO 4217
 * @param periodDays how many days were on sale. They start with the confirmation, except for a
 *     payment confirmed with another period in force, which has a {@code DUPLICATE_PAYMENT} among
 *     its divergences and starts none
 * @param createdAt the database's time of the creation, ISO 8601 in UTC
 * @param expiresAt until when the Pix can or could be paid, ISO 8601 in UTC; {@code null} for a
 *     card
 * @param confirmedAt when the money was confirmed, ISO 8601 in UTC; {@code null} when it was not
 * @param divergences money that arrived for this payment and bought nothing, the oldest first, with
 *     its own return when there was one; almost always empty
 * @param reversals money of a payment that bought a period and that went back to the payer, the
 *     oldest first; almost always empty
 */
public record PaymentHistoryEntryResponse(
    String id,
    String plan,
    String method,
    String status,
    long amountCents,
    String currency,
    int periodDays,
    String createdAt,
    String expiresAt,
    String confirmedAt,
    List<PaymentDivergence> divergences,
    List<PaymentReversal> reversals) {

  /**
   * Money that bought nothing ({@code GOV-39}).
   *
   * @param reason why
   * @param amountCents how much arrived, in whole cents of {@code currency}
   * @param currency the currency that the provider said, ISO 4217
   * @param detectedAt when the platform found it, ISO 8601 in UTC
   * @param outcome how it was solved; {@code null} while it waits for somebody
   * @param treatedAt when it was solved, ISO 8601 in UTC; {@code null} while it waits
   */
  public record PaymentDivergence(
      String reason,
      long amountCents,
      String currency,
      String detectedAt,
      String outcome,
      String treatedAt) {

    static PaymentDivergence of(DivergentMoney money) {
      return new PaymentDivergence(
          money.reason().name(),
          money.received().cents(),
          money.received().currency().getCurrencyCode(),
          money.detectedAt().toString(),
          money.treatment().map(treatment -> treatment.outcome().name()).orElse(null),
          money.treatment().map(treatment -> treatment.treatedAt().toString()).orElse(null));
    }
  }

  /**
   * Money that had bought a period and went back.
   *
   * @param kind {@code REFUND} when it was returned at the provider, {@code CHARGEBACK} when the
   *     payer disputed it through their bank
   * @param recordedAt when it was recorded here, ISO 8601 in UTC
   */
  public record PaymentReversal(String kind, String recordedAt) {

    static PaymentReversal of(Reversal reversal) {
      return new PaymentReversal(reversal.kind().name(), reversal.recordedAt().toString());
    }
  }

  static PaymentHistoryEntryResponse of(PaymentHistoryEntry payment) {
    return new PaymentHistoryEntryResponse(
        payment.id().toString(),
        payment.plan().name(),
        payment.method().name(),
        payment.status().name(),
        payment.price().cents(),
        payment.price().currency().getCurrencyCode(),
        payment.periodDays(),
        payment.createdAt().toString(),
        payment.expiresAt().map(Instant::toString).orElse(null),
        payment.confirmedAt().map(Instant::toString).orElse(null),
        payment.divergences().stream().map(PaymentDivergence::of).toList(),
        payment.reversals().stream().map(PaymentReversal::of).toList());
  }
}
