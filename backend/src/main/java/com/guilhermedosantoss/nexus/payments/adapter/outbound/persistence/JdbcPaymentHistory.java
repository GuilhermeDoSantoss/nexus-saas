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
 * {@link PaymentHistoryQueries} sobre {@code payments}, {@code payment_divergences} e {@code
 * payment_treatments}, como a role de runtime.
 *
 * <p><b>Três instruções para uma página, uma para a vazia.</b> Os pagamentos vêm primeiro, já
 * ordenados e limitados pelo índice do histórico; depois, exatamente para eles, o que divergiu e o
 * que voltou. Uma instrução só para tudo repetiria um pagamento para cada combinação dos dois, e a
 * página teria de ser cortada depois do join, e não pelo índice.
 *
 * <p>Cada instrução vê o que está confirmado quando ela começa. Um operador que age entre duas
 * delas pode fazer uma resposta mostrar um pagamento em aberto ao lado do tratamento que acabou de
 * fechá-lo; a leitura seguinte está certa. Uma lista que não decide nada não justifica um
 * isolamento mais estrito.
 *
 * <p><b>O que se seleciona é o que a organização fica sabendo.</b> As colunas que identificam uma
 * cobrança no provedor, um operador ou um chamado não estão entre os privilégios da role nas duas
 * últimas tabelas, então pedir uma delas aqui falharia em vez de vazar.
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

  // Os dois trechos começam com um espaço: são acrescentados à instrução acima.
  private static final String AFTER_POSITION = " and (created_at, id) < (:createdAt, :id)";

  private static final String NEWEST_FIRST = " order by created_at desc, id desc limit :rows";

  // Uma divergência tem no máximo um tratamento (payment_treatments_one_per_divergence), então o
  // join nunca a repete.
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

  // Os tipos são escritos, e não passados como parâmetro: o índice parcial
  // payment_treatments_once_per_payment só serve a uma condição que o planejador consegue ler.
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

  /** O que {@code sql} acha para cada pagamento, na ordem da instrução. */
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
