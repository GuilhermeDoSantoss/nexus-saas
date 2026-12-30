package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.dto.DivergentMoney;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentHistoryQueries;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PaymentHistoryQueries} over {@code payments}, {@code payment_divergences} and {@code
 * payment_treatments}, as the runtime role.
 *
 * <p><b>Three statements for a page, one for an empty one.</b> The payments come first, already
 * ordered and limited by the index of the history; then, for exactly those, what diverged and what
 * went back. One statement for everything would repeat a payment for each combination of the two,
 * and the page would have to be cut after the join instead of by the index.
 *
 * <p>Each statement sees what is committed when it starts. An operator who acts between two of them
 * can make one answer show an open payment beside the treatment that has just closed it; the next
 * reading is right. A list that decides nothing does not justify a stricter isolation.
 *
 * <p><b>What is selected is what the organization is told.</b> The columns that identify a charge
 * at the provider, an operator or a request are not among the privileges of the role on the two
 * last tables, so asking for one of them here would fail instead of leaking it.
 */
@Component
final class JdbcPaymentHistory implements PaymentHistoryQueries {

  private static final String FROM_ORGANIZATION =
      """
      select id, plan_code, method, status, amount_cents, currency, period_days, expires_at,
             confirmed_at, created_at
        from public.payments
       where tenant_id = :tenantId\
      """;

  // Both fragments start with a space: they are appended to the statement above.
  private static final String AFTER_POSITION = " and (created_at, id) < (:createdAt, :id)";

  private static final String NEWEST_FIRST = " order by created_at desc, id desc limit :rows";

  // A divergence has at most one treatment (payment_treatments_one_per_divergence), so the join
  // never repeats it.
  private static final String DIVERGENCES =
      """
      select d.payment_id, d.reason, d.amount_cents, d.currency, d.detected_at, t.outcome,
             t.treated_at
        from public.payment_divergences d
        left join public.payment_treatments t
          on t.tenant_id = d.tenant_id and t.divergence_id = d.id
       where d.tenant_id = :tenantId and d.payment_id in (:payments)
       order by d.detected_at, d.id
      """;

  // The kinds are written, not bound: the partial index payment_treatments_once_per_payment only
  // serves a condition that the planner can read.
  private static final String REVERSALS =
      """
      select payment_id, kind, treated_at
        from public.payment_treatments
       where tenant_id = :tenantId and payment_id in (:payments)
         and kind in ('REFUND', 'CHARGEBACK')
       order by treated_at, kind
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPaymentHistory(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<PaymentHistoryEntry> page(TenantId tenantId, PageRequest<PaymentCursor> page) {
    Objects.requireNonNull(page, "page");
    guard.requireActive(tenantId);
    List<PaymentHistoryEntry> payments = payments(tenantId, page);
    if (payments.isEmpty()) {
      return payments;
    }
    List<UUID> ids = payments.stream().map(payment -> payment.id().value()).toList();
    Map<PaymentId, List<DivergentMoney>> divergences =
        byPayment(DIVERGENCES, tenantId, ids, JdbcPaymentHistory::divergence);
    Map<PaymentId, List<Reversal>> reversals =
        byPayment(REVERSALS, tenantId, ids, JdbcPaymentHistory::reversal);
    return payments.stream()
        .map(payment ->
            payment.with(
                divergences.getOrDefault(payment.id(), List.of()),
                reversals.getOrDefault(payment.id(), List.of())))
        .toList();
  }

  private List<PaymentHistoryEntry> payments(TenantId tenantId, PageRequest<PaymentCursor> page) {
    JdbcClient.StatementSpec statement =
        jdbc.sql(
                FROM_ORGANIZATION + (page.after().isPresent() ? AFTER_POSITION : "") + NEWEST_FIRST)
            .param("tenantId", tenantId.value())
            .param("rows", page.rowsToRead());
    if (page.after().isPresent()) {
      PaymentCursor after = page.after().get();
      statement =
          statement
              .param("createdAt", OffsetDateTime.ofInstant(after.createdAt(), ZoneOffset.UTC))
              .param("id", after.id().value());
    }
    return statement.query((row, number) -> payment(row)).list();
  }

  /** What {@code sql} finds for each payment, in the order of the statement. */
  private <T> Map<PaymentId, List<T>> byPayment(
      String sql, TenantId tenantId, List<UUID> payments, RowMapper<T> found) {
    return jdbc
        .sql(sql)
        .param("tenantId", tenantId.value())
        .param("payments", payments)
        .query((row, number) ->
            Map.entry(
                new PaymentId(row.getObject("payment_id", UUID.class)), found.mapRow(row, number)))
        .list()
        .stream()
        .collect(
            Collectors.groupingBy(
                Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
  }

  private static PaymentHistoryEntry payment(ResultSet row) throws SQLException {
    return new PaymentHistoryEntry(
        new PaymentId(row.getObject("id", UUID.class)),
        PaidPlan.valueOf(row.getString("plan_code")),
        PaymentMethod.valueOf(row.getString("method")),
        PaymentStatus.valueOf(row.getString("status")),
        money(row),
        row.getInt("period_days"),
        instant(row, "expires_at"),
        instant(row, "confirmed_at"),
        instant(row, "created_at").orElseThrow(),
        List.of(),
        List.of());
  }

  private static DivergentMoney divergence(ResultSet row, int number) throws SQLException {
    Optional<Instant> treatedAt = instant(row, "treated_at");
    return new DivergentMoney(
        DivergenceReason.valueOf(row.getString("reason")),
        money(row),
        instant(row, "detected_at").orElseThrow(),
        treatedAt.isEmpty()
            ? Optional.empty()
            : Optional.of(
                new DivergentMoney.Treatment(
                    DivergentMoney.Outcome.valueOf(row.getString("outcome")), treatedAt.get())));
  }

  private static Reversal reversal(ResultSet row, int number) throws SQLException {
    return new Reversal(
        Reversal.Kind.valueOf(row.getString("kind")), instant(row, "treated_at").orElseThrow());
  }

  private static Money money(ResultSet row) throws SQLException {
    return new Money(row.getLong("amount_cents"), Currency.getInstance(row.getString("currency")));
  }

  private static Optional<Instant> instant(ResultSet row, String column) throws SQLException {
    return Optional.ofNullable(row.getObject(column, OffsetDateTime.class))
        .map(OffsetDateTime::toInstant);
  }
}
