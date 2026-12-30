package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PaymentCheckQueue} over {@code payment_checks}, as the runtime role.
 *
 * <p>What is due is asked of the restricted function {@code lookup.payments_to_check} (ADR-013),
 * because the runtime role sees the rows of one organization at a time and the question is about
 * all of them. Everything else is done on the rows of one organization, in its transaction.
 *
 * <p>A row is taken with {@code for update skip locked}: whoever finds it locked goes on to the
 * next payment instead of waiting for a worker that is doing the same thing. The condition on
 * {@code next_check_at} is evaluated again by the database on the locked row, so a check that
 * another worker has just moved is not taken a second time.
 */
@Component
final class JdbcPaymentCheckQueue implements PaymentCheckQueue {

  private static final String DUE =
      "select tenant_id, payment_id from lookup.payments_to_check(:limit)";

  private static final String TAKE =
      """
      select clock_timestamp() as taken_at, located_charge, located_at
        from public.payment_checks
       where tenant_id = :tenantId and payment_id = :paymentId
         and next_check_at <= clock_timestamp()
         for update skip locked
      """;

  private static final String SCHEDULE =
      """
      update public.payment_checks
         set checked_at = :takenAt, next_check_at = :next
       where tenant_id = :tenantId and payment_id = :paymentId
      """;

  private static final String PUT_OFF =
      """
      update public.payment_checks
         set next_check_at = clock_timestamp() + make_interval(secs => :pause)
       where tenant_id = :tenantId and payment_id = :paymentId
         and next_check_at <= clock_timestamp()
      """;

  // A check whose time has come while the questions were being asked is left as it is: whoever
  // wanted it sooner found it due already, and changed nothing that could be seen here.
  private static final String FINISH =
      """
      update public.payment_checks
         set next_check_at = null
       where tenant_id = :tenantId and payment_id = :paymentId
         and next_check_at = :scheduled and next_check_at > clock_timestamp()
      """;

  // A null next_check_at compares as unknown, so a payment with nothing to find out stays that way.
  private static final String BRING_FORWARD =
      """
      with waiting as (
        select tenant_id, payment_id,
               greatest(clock_timestamp(), checked_at + make_interval(secs => :pause)) as sooner
          from public.payment_checks
         where tenant_id = :tenantId and payment_id = :paymentId
           for update skip locked
      )
      update public.payment_checks c
         set next_check_at = w.sooner
        from waiting w
       where c.tenant_id = w.tenant_id and c.payment_id = w.payment_id
         and c.next_check_at > w.sooner
      """;

  // Both functions ignore nulls: without a last check the time is now, and a payment that had
  // nothing left to find out gets its next check back.
  private static final String REOPEN =
      """
      update public.payment_checks
         set next_check_at =
               least(
                 next_check_at,
                 greatest(clock_timestamp(), checked_at + make_interval(secs => :pause)))
       where tenant_id = :tenantId and payment_id = :paymentId
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPaymentCheckQueue(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<DuePayment> due(int limit) {
    return jdbc.sql(DUE)
        .param("limit", limit)
        .query((row, number) ->
            new DuePayment(
                new TenantId(row.getObject("tenant_id", UUID.class)),
                new PaymentId(row.getObject("payment_id", UUID.class))))
        .list();
  }

  @Override
  public Optional<TakenCheck> take(TenantId tenantId, PaymentId paymentId) {
    return on(TAKE, tenantId, paymentId)
        .query((row, number) -> new TakenCheck(instant(row, "taken_at"), located(row)))
        .optional();
  }

  /** The two columns are filled together, by a constraint of the table. */
  private static Optional<LocatedCharge> located(ResultSet row) throws SQLException {
    String charge = row.getString("located_charge");
    return charge == null
        ? Optional.empty()
        : Optional.of(new LocatedCharge(new ProviderReference(charge), instant(row, "located_at")));
  }

  private static Instant instant(ResultSet row, String column) throws SQLException {
    return row.getObject(column, OffsetDateTime.class).toInstant();
  }

  @Override
  public void schedule(
      TenantId tenantId, PaymentId paymentId, Instant takenAt, Optional<Instant> next) {
    on(SCHEDULE, tenantId, paymentId)
        .param("takenAt", takenAt.atOffset(ZoneOffset.UTC))
        .param("next", next.map(instant -> instant.atOffset(ZoneOffset.UTC)).orElse(null))
        .update();
  }

  @Override
  public void putOff(TenantId tenantId, PaymentId paymentId, Duration pause) {
    on(PUT_OFF, tenantId, paymentId).param("pause", pause.toSeconds()).update();
  }

  @Override
  public void finish(TenantId tenantId, PaymentId paymentId, Instant scheduled) {
    on(FINISH, tenantId, paymentId).param("scheduled", scheduled.atOffset(ZoneOffset.UTC)).update();
  }

  @Override
  public void bringForward(TenantId tenantId, PaymentId paymentId, Duration pause) {
    on(BRING_FORWARD, tenantId, paymentId).param("pause", pause.toSeconds()).update();
  }

  @Override
  public void reopen(TenantId tenantId, PaymentId paymentId, Duration pause) {
    on(REOPEN, tenantId, paymentId).param("pause", pause.toSeconds()).update();
  }

  private JdbcClient.StatementSpec on(String statement, TenantId tenantId, PaymentId paymentId) {
    guard.requireActive(tenantId);
    return jdbc.sql(statement)
        .param("tenantId", tenantId.value())
        .param("paymentId", paymentId.value());
  }
}
