package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Storage of payments ({@code payments}, {@code PAY-02}).
 *
 * <p>Every method runs inside a tenant transaction of the payment's organization and fails outside
 * one; the writes need the read-write one. The store writes what the domain decided and nothing
 * more. What it adds are the two guarantees that only the database can give, because it sees every
 * concurrent request: the same key never creates two payments, and an organization never has two
 * payments without an outcome.
 *
 * <p>The history of statuses is written by the database with each change. The audit event, which
 * says who asked and through which request, is the caller's, in the same transaction ({@code
 * AUD-02}).
 *
 * <p>The provider is never called while one of these transactions is open (ADR-007, section 3): a
 * payment is inserted and committed, the provider answers, and another transaction updates it.
 */
public interface PaymentStore {

  /**
   * Stores a new payment, unless the key was already used in the organization or the organization
   * already has a payment without an outcome. If another transaction is inserting a payment that
   * conflicts, or finishing the one that is open, waits for it to end.
   *
   * <p>When nothing is stored the transaction is still usable, and the caller looks for the reason
   * with {@link #findByKey} and then {@link #findOpen}. Both can be empty: the payment that was in
   * the way may have finished in between.
   *
   * <p><strong>The answer says nothing about a paid period.</strong> The payment that was in the
   * way may have finished by being confirmed, while this method waited for it. The caller reads the
   * period in force <em>after</em> this method, in the same transaction, and gives up the new
   * payment if there is one; read before, it can be out of date, and the organization that has just
   * paid would be charged again. Reading after is enough: the confirmation and the period are
   * committed together. A repeated key is not a new payment: it is answered with the original.
   *
   * @param created the payment, as {@link Payment#create} returned it
   * @param provider who will be asked for the charge
   * @param key the key of this attempt
   * @param fingerprint what the attempt asks for, to compare with a repetition
   * @return the payment as stored, or empty when nothing was stored
   */
  Optional<StoredPayment> insert(
      Payment created,
      PaymentProvider provider,
      IdempotencyKey key,
      RequestFingerprint fingerprint);

  /** The payment, or empty when no payment of the organization has that identifier. */
  Optional<StoredPayment> find(TenantId tenantId, PaymentId paymentId);

  /**
   * The database's time, which every instant of a payment comes from. The clock of the application
   * is not compared with a deadline that the database wrote.
   */
  Instant now();

  /**
   * The payment, locked until the transaction ends, and the time once it is. Nobody else changes it
   * in the meantime, so what is decided on it is stored without a second reading.
   *
   * <p>The usage counter of the organization is locked before (ADR-006); that also bounds the wait
   * here.
   */
  Optional<LockedPayment> lock(TenantId tenantId, PaymentId paymentId);

  /** The payment that this key created in the organization, whatever its status. */
  Optional<StoredPayment> findByKey(TenantId tenantId, IdempotencyKey key);

  /** The one payment of the organization that has no outcome yet. */
  Optional<StoredPayment> findOpen(TenantId tenantId);

  /**
   * Stores the changed payment only if the stored version is still {@code readVersion}. One call
   * for each change of status: storing only the last of two steps would leave a history that never
   * happened, and the database refuses the ones that the domain does not know.
   *
   * <p>A Pix code that arrives after the payment has already moved is still news: the caller passes
   * the payment as it was read, with the code.
   *
   * <p>The Pix code is erased by the change that finishes the payment, without being asked: from
   * then on nobody should pay it.
   *
   * <p>A charge that already belongs to another payment is refused with an exception, and the
   * transaction can only be rolled back, with everything else that it had stored.
   *
   * @param changed the payment that a method of the domain returned
   * @param learned the Pix code, when the provider has just given it; empty leaves the stored one
   * @param readVersion the version that the change was decided on
   * @return the payment as stored, or empty when the version no longer matched
   */
  Optional<StoredPayment> update(Payment changed, Optional<PixCode> learned, long readVersion);

  /**
   * A payment that nobody else can change now.
   *
   * @param stored the payment, as the last transaction that changed it left it
   * @param lockedAt the database's time, read after the wait for the lock
   */
  record LockedPayment(StoredPayment stored, Instant lockedAt) {

    public LockedPayment {
      Objects.requireNonNull(stored, "stored");
      Objects.requireNonNull(lockedAt, "lockedAt");
    }
  }

  /**
   * A payment as stored.
   *
   * @param payment the payment
   * @param provider who was asked for the charge
   * @param fingerprint what the request that created it asked for
   * @param pixCode the code to pay, while a Pix is open and the provider has given one
   * @param version the version a change must name
   * @param createdAt when it was created, at the database's time
   * @param updatedAt when it last changed, at the database's time
   */
  record StoredPayment(
      Payment payment,
      PaymentProvider provider,
      RequestFingerprint fingerprint,
      Optional<PixCode> pixCode,
      long version,
      Instant createdAt,
      Instant updatedAt) {

    public StoredPayment {
      Objects.requireNonNull(payment, "payment");
      Objects.requireNonNull(provider, "provider");
      Objects.requireNonNull(fingerprint, "fingerprint");
      Objects.requireNonNull(pixCode, "pixCode");
      Objects.requireNonNull(createdAt, "createdAt");
      Objects.requireNonNull(updatedAt, "updatedAt");
    }
  }
}
