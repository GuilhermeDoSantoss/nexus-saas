package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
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
   * A check that belongs to the caller until the transaction ends.
   *
   * @param at the database's time when it was taken
   * @param located the charge that a person said is the one of the payment, if any
   */
  record TakenCheck(Instant at, Optional<LocatedCharge> located) {

    public TakenCheck {
      Objects.requireNonNull(at, "at");
      Objects.requireNonNull(located, "located");
    }
  }

  /**
   * What a platform operator found at the provider: the charge of a payment whose answer was lost,
   * or something new in the one that the payment already knows ({@code GOV-39}). A claim, and no
   * more than that: a mistyped one is as possible as a right one, so nothing about the payment
   * changes before the provider confirms whose charge it is.
   *
   * @param charge the charge, as the operator typed it
   * @param at when it was said; a later claim replaces it
   */
  record LocatedCharge(ProviderReference charge, Instant at) {

    public LocatedCharge {
      Objects.requireNonNull(charge, "charge");
      Objects.requireNonNull(at, "at");
    }
  }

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
   * @return empty when there is nothing to take
   */
  Optional<TakenCheck> take(TenantId tenantId, PaymentId paymentId);

  /**
   * Writes down when the payment is asked about again.
   *
   * @param takenAt when the check was taken ({@link TakenCheck#at})
   * @param next empty when there is nothing else to find out about the payment
   */
  void schedule(TenantId tenantId, PaymentId paymentId, Instant takenAt, Optional<Instant> next);

  /**
   * The payment is not asked about before {@code pause} has passed, because its check could not be
   * taken. Does nothing when the check is no longer due: another worker has already moved it.
   */
  void putOff(TenantId tenantId, PaymentId paymentId, Duration pause);

  /**
   * There is nothing else to find out about the payment. Does nothing when its check is no longer
   * the one that the caller wrote down: somebody asked for another in the meantime, because there
   * is something new to find out. Does nothing either when the time of that check has already come:
   * whoever had something new found the payment due, and had nothing to change.
   *
   * @param scheduled the next check, as the caller wrote it with {@link #schedule}
   */
  void finish(TenantId tenantId, PaymentId paymentId, Instant scheduled);

  /**
   * Somebody is waiting for the payment: its next check comes now, or as soon as {@code pause} has
   * passed since the last one. Never later than it already was, and never for a payment about which
   * there is nothing else to find out. Does nothing, and does not wait, while the check is being
   * taken.
   */
  void bringForward(TenantId tenantId, PaymentId paymentId, Duration pause);

  /**
   * There is something new to find out about the payment, even if there was nothing left: its next
   * check comes now, or as soon as {@code pause} has passed since the last one. Never later than it
   * already was.
   *
   * <p>Unlike {@link #bringForward}, it waits while the check is being taken. Whoever is taking it
   * decided what to ask before this was known, and will not ask again soon on its own.
   */
  void reopen(TenantId tenantId, PaymentId paymentId, Duration pause);
}
