package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * When each payment is to be asked about at the provider ({@code payment_checks}, {@code PAY-06}).
 * Every payment has its place here from the moment it exists, given by the database.
 *
 * <p>What keeps two workers, in one instance of the application or in several, from answering the
 * same check is {@link #take} followed by {@link #schedule} in the same transaction, and nothing in
 * memory.
 *
 * <p>Except for {@link #due}, every method runs inside a tenant transaction of the payment's
 * organization and fails outside one.
 */
public interface PaymentCheckQueue {

  /**
   * The payments that are due now, of any organization, the longest wait first. It runs outside any
   * tenant transaction, takes nothing, and may answer the same payment to two workers.
   *
   * @param limit how many at most
   */
  List<DuePayment> due(int limit);

  /**
   * Takes the check of a payment, if it is still due and nobody else is taking it. Never waits.
   * Until the transaction ends the check is the caller's, who then says when the next one is.
   *
   * @return the database's time when it was taken, or empty when there is nothing to take
   */
  Optional<Instant> take(TenantId tenantId, PaymentId paymentId);

  /**
   * Writes down when the payment is asked about again.
   *
   * @param takenAt what {@link #take} answered
   * @param next empty when there is nothing else to find out about the payment
   */
  void schedule(TenantId tenantId, PaymentId paymentId, Instant takenAt, Optional<Instant> next);

  /**
   * The payment is not asked about before {@code pause} has passed, because its check could not be
   * taken. Does nothing when the check is no longer due: another worker has already moved it.
   */
  void putOff(TenantId tenantId, PaymentId paymentId, Duration pause);

  /** There is nothing else to find out about the payment. */
  void finish(TenantId tenantId, PaymentId paymentId);

  /**
   * Somebody is waiting for the payment: its next check comes now, or as soon as {@code pause} has
   * passed since the last one. Never later than it already was, and never for a payment about which
   * there is nothing else to find out. Does nothing, and does not wait, while the check is being
   * taken.
   */
  void bringForward(TenantId tenantId, PaymentId paymentId, Duration pause);
}
