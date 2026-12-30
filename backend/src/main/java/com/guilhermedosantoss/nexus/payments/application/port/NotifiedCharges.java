package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The charges that the provider announced and has not answered about since ({@code
 * payment_notifications}, {@code PAY-05}). They are what the reconciliation still has to ask.
 *
 * <p>Except for the two that find a payment, every method runs inside a tenant transaction of the
 * payment's organization and fails outside one.
 */
public interface NotifiedCharges {

  /**
   * A charge waiting for an answer.
   *
   * @param charge the charge, as the provider announced it
   * @param announcedAt the last time that it did, at the database's clock
   */
  record AnnouncedCharge(ProviderReference charge, Instant announcedAt) {

    public AnnouncedCharge {
      Objects.requireNonNull(charge, "charge");
      Objects.requireNonNull(announcedAt, "announcedAt");
    }
  }

  /**
   * The payment, of any organization, whose charge at {@code provider} is this one. It runs outside
   * any tenant transaction: it is how the organization is found.
   */
  Optional<DuePayment> paymentOf(PaymentProvider provider, ProviderReference charge);

  /**
   * The same for a payment that does not know its charge yet, by our own identifier. A payment made
   * with another provider is not found.
   */
  Optional<DuePayment> paymentOf(PaymentProvider provider, PaymentId paymentId);

  /**
   * Writes down that the provider has something to say about the charge. A repetition finds the
   * charge already there and only makes it wait for an answer again.
   *
   * @param most how many charges of one payment may be waiting. A new one beyond that is not
   *     written; the charge that the payment knows as its own always is
   * @return whether the charge is waiting for an answer now
   */
  boolean announce(TenantId tenantId, PaymentId paymentId, ProviderReference charge, int most);

  /** The charges of the payment waiting for an answer, the oldest first. */
  List<AnnouncedCharge> unanswered(TenantId tenantId, PaymentId paymentId);

  /**
   * The provider answered about the charge. Does nothing when it was announced again after {@code
   * askedAt}: the answer may be older than what the provider then had to say.
   *
   * @param askedAt an instant before the question, at the database's clock
   */
  void answered(TenantId tenantId, PaymentId paymentId, ProviderReference charge, Instant askedAt);
}
