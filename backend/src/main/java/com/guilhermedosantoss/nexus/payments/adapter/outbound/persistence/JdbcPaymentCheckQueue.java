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
 * {@link PaymentCheckQueue} sobre {@code payment_checks}, como a role de runtime.
 *
 * <p>O que está na hora é perguntado à função restrita {@code lookup.payments_to_check} (ADR-013),
 * porque a role de runtime vê as linhas de uma organização por vez, e a pergunta é sobre todas. O
 * resto é feito nas linhas de uma organização, na transação dela.
 *
 * <p>Uma linha é pega com {@code for update skip locked}: quem a acha trancada vai para o próximo
 * pagamento, em vez de esperar um worker que está fazendo a mesma coisa. A condição sobre {@code
 * next_check_at} é avaliada de novo pelo banco na linha trancada, então uma consulta que outro
 * worker acabou de mover não é pega uma segunda vez.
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

  // Uma consulta cuja hora chegou enquanto as perguntas eram feitas fica como está: quem a queria
  // antes já a achou na hora, e não mudou nada que se pudesse ver aqui.
  private static final String FINISH =
      """
      update public.payment_checks
         set next_check_at = null
       where tenant_id = :tenantId and payment_id = :paymentId
         and next_check_at = :scheduled and next_check_at > clock_timestamp()
      """;

  // Um next_check_at nulo se compara como desconhecido, então um pagamento sem nada a descobrir
  // continua assim.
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

  // As duas funções ignoram nulos: sem uma última consulta, a hora é agora, e um pagamento que não
  // tinha mais nada a descobrir ganha a próxima consulta de volta.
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

  /** As duas colunas são preenchidas juntas, por uma constraint da tabela. */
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
