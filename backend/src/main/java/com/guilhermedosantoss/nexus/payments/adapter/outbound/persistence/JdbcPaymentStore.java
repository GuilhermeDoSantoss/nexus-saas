package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PaymentStore} over {@code payments} ({@code PAY-02}), as the runtime role.
 *
 * <p>Every statement names the organization and runs under the {@code payments_tenant_isolation}
 * policy. The insert names only what was bought and how, so a payment is born {@code CREATED} at
 * version 0; the update writes only what the life of a charge changes. The version, the change time
 * and the history of statuses are written by the triggers of the table.
 *
 * <p>Plans, methods, statuses and providers are stored as the names of their constants. Renaming a
 * constant changes what is written and what can be read, and needs a migration of the stored rows
 * and of the constraint that lists them.
 */
@Component
final class JdbcPaymentStore implements PaymentStore {

  private static final String COLUMNS =
      "tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency, method, status,"
          + " provider, provider_reference, payload_hash, pix_code, expires_at, confirmed_at,"
          + " created_at, updated_at, version";

  // No conflict target: both the key and the open payment may be in the way, and a statement names
  // at most one of them. Any other unique violation is impossible for a row that has a random
  // identifier and no reference yet.
  private static final String INSERT =
      """
      insert into public.payments
        (tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency, method,
         provider, idempotency_key, payload_hash, expires_at)
      values (:tenantId, :id, :requestedBy, :plan, :periodDays, :cents, :currency, :method,
         :provider, :key, :fingerprint, :expiresAt)
      on conflict do nothing
      returning\s\
      """
          + COLUMNS;

  private static final String SELECT = "select " + COLUMNS + " from public.payments";

  private static final String FIND = SELECT + " where tenant_id = :tenantId and id = :id";

  private static final String LOCK = FIND + " for update";

  // Not now(), which is the start of the transaction (decision D1).
  private static final String CLOCK = "select clock_timestamp()";

  private static final String FIND_BY_KEY =
      SELECT + " where tenant_id = :tenantId and idempotency_key = :key";

  // The statuses come from the domain and are written into the statement, not bound: the partial
  // index payments_one_open_per_organization only serves a condition that the planner can read.
  private static final String FIND_OPEN =
      SELECT
          + " where tenant_id = :tenantId and status in ("
          + Arrays.stream(PaymentStatus.values())
              .filter(status -> !status.isTerminal())
              .map(status -> "'" + status.name() + "'")
              .collect(Collectors.joining(", "))
          + ")";

  private static final String UPDATE =
      """
      update public.payments
         set status = :status, provider_reference = :reference, expires_at = :expiresAt,
             confirmed_at = :confirmedAt,
             pix_code = case when :finished then null else coalesce(:pixCode, pix_code) end
       where tenant_id = :tenantId and id = :id and version = :version
      returning\s\
      """
          + COLUMNS;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPaymentStore(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Optional<StoredPayment> insert(
      Payment created,
      PaymentProvider provider,
      IdempotencyKey key,
      RequestFingerprint fingerprint) {
    if (created.status() != PaymentStatus.CREATED || created.providerReference().isPresent()) {
      // The insert names neither column, so storing it would silently forget what is known.
      throw new IllegalArgumentException("Only a payment that was just created is inserted");
    }
    guard.requireActive(created.tenantId());
    return waiting(
        jdbc.sql(INSERT)
            .param("tenantId", created.tenantId().value())
            .param("id", created.id().value())
            .param("requestedBy", created.requestedBy().value())
            .param("plan", created.terms().plan().name())
            .param("periodDays", created.terms().periodDays())
            .param("cents", created.terms().price().cents())
            .param("currency", created.terms().price().currency().getCurrencyCode())
            .param("method", created.method().name())
            .param("provider", provider.name())
            .param("key", key.value())
            .param("fingerprint", fingerprint.value())
            .param("expiresAt", utc(created.expiresAt())));
  }

  @Override
  public Optional<StoredPayment> find(TenantId tenantId, PaymentId paymentId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("id", paymentId.value())
        .query(JdbcPaymentStore::toStored)
        .optional();
  }

  @Override
  public Instant now() {
    return jdbc.sql(CLOCK).query(OffsetDateTime.class).single().toInstant();
  }

  @Override
  public Optional<LockedPayment> lock(TenantId tenantId, PaymentId paymentId) {
    guard.requireActive(tenantId);
    // The clock is read in a statement of its own, after the lock: inside the locking statement it
    // could be computed before the wait.
    return waiting(
            jdbc.sql(LOCK).param("tenantId", tenantId.value()).param("id", paymentId.value()))
        .map(stored -> new LockedPayment(stored, now()));
  }

  @Override
  public Optional<StoredPayment> findByKey(TenantId tenantId, IdempotencyKey key) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND_BY_KEY)
        .param("tenantId", tenantId.value())
        .param("key", key.value())
        .query(JdbcPaymentStore::toStored)
        .optional();
  }

  @Override
  public Optional<StoredPayment> findOpen(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND_OPEN)
        .param("tenantId", tenantId.value())
        .query(JdbcPaymentStore::toStored)
        .optional();
  }

  @Override
  public Optional<StoredPayment> update(
      Payment changed, Optional<PixCode> learned, long readVersion) {
    guard.requireActive(changed.tenantId());
    return waiting(
        jdbc.sql(UPDATE)
            .param("tenantId", changed.tenantId().value())
            .param("id", changed.id().value())
            .param("version", readVersion)
            .param("status", changed.status().name())
            .param(
                "reference", changed.providerReference().map(ProviderReference::value).orElse(null))
            .param("expiresAt", utc(changed.expiresAt()))
            .param("confirmedAt", utc(changed.confirmedAt()))
            .param("finished", changed.status().isTerminal())
            .param("pixCode", learned.map(PixCode::value).orElse(null)));
  }

  /**
   * The lock and both writes can wait for another transaction of the same payment or organization.
   * The store does not bound the wait, but a caller that already did, by locking the usage counter
   * first (ADR-006), must see the same transient failure here as in the other modules.
   */
  private static Optional<StoredPayment> waiting(JdbcClient.StatementSpec statement) {
    try {
      return statement.query(JdbcPaymentStore::toStored).optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A payment of the organization");
    }
  }

  /**
   * The columns already passed the constraints of the table, which repeat the invariants of the
   * aggregate. The constructors check them again, so a row that no longer fits (a constant that was
   * renamed, a constraint that was dropped) fails here instead of being read as something else.
   */
  private static StoredPayment toStored(ResultSet row, int number) throws SQLException {
    Payment payment =
        Payment.stored(
            new TenantId(row.getObject("tenant_id", UUID.class)),
            new PaymentId(row.getObject("id", UUID.class)),
            new IdentityId(row.getObject("requested_by", UUID.class)),
            new PurchaseTerms(
                PaidPlan.valueOf(row.getString("plan_code")),
                new Money(
                    row.getLong("amount_cents"), Currency.getInstance(row.getString("currency"))),
                row.getInt("period_days")),
            PaymentMethod.valueOf(row.getString("method")),
            PaymentStatus.valueOf(row.getString("status")),
            instant(row, "expires_at"),
            Optional.ofNullable(row.getString("provider_reference")).map(ProviderReference::new),
            instant(row, "confirmed_at"));
    return new StoredPayment(
        payment,
        PaymentProvider.valueOf(row.getString("provider")),
        new RequestFingerprint(row.getString("payload_hash")),
        Optional.ofNullable(row.getString("pix_code")).map(PixCode::new),
        row.getLong("version"),
        instant(row, "created_at").orElseThrow(),
        instant(row, "updated_at").orElseThrow());
  }

  private static Optional<Instant> instant(ResultSet row, String column) throws SQLException {
    return Optional.ofNullable(row.getObject(column, OffsetDateTime.class))
        .map(OffsetDateTime::toInstant);
  }

  private static OffsetDateTime utc(Optional<Instant> instant) {
    return instant.map(value -> value.atOffset(ZoneOffset.UTC)).orElse(null);
  }
}
