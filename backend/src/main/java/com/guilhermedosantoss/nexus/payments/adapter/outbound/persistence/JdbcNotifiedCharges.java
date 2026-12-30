package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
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
 * {@link NotifiedCharges} sobre {@code payment_notifications}, com a role de runtime.
 *
 * <p>O pagamento é encontrado pelas duas funções restritas da notificação (ADR-013): a organização
 * é justamente o que se procura, então ainda não há transação dela, e sem uma a role de runtime não
 * enxerga pagamento nenhum. Todo o resto é feito sobre as linhas de uma única organização.
 */
@Component
final class JdbcNotifiedCharges implements NotifiedCharges {

  private static final String BY_CHARGE =
      "select tenant_id, payment_id from lookup.payment_of_charge(:provider, :charge)";

  private static final String BY_IDENTIFIER =
      "select tenant_id, payment_id from lookup.payment_by_identifier(:provider, :paymentId)";

  // O insert só propõe a cobrança quando há lugar para ela, quando ela já está aqui, ou quando o
  // pagamento a conhece como sua. Duas mensagens no mesmo instante podem achar, as duas, o último
  // lugar: o limite contém o trabalho da reconciliação e não é uma regra sobre o dinheiro, então
  // uma a mais não vale um lock.
  private static final String ANNOUNCE =
      """
      insert into public.payment_notifications as n (tenant_id, payment_id, provider_reference)
      select p.tenant_id, p.id, :charge
        from public.payments p
       where p.tenant_id = :tenantId and p.id = :paymentId
         and (p.provider_reference = :charge
              or exists (
                   select 1 from public.payment_notifications known
                    where known.tenant_id = p.tenant_id and known.payment_id = p.id
                      and known.provider_reference = :charge)
              or (select count(*) from public.payment_notifications waiting
                   where waiting.tenant_id = p.tenant_id and waiting.payment_id = p.id
                     and waiting.answered_at is null) < :most)
      on conflict (tenant_id, payment_id, provider_reference)
        do update set received_at = clock_timestamp(), answered_at = null
      """;

  private static final String UNANSWERED =
      """
      select provider_reference, received_at
        from public.payment_notifications
       where tenant_id = :tenantId and payment_id = :paymentId
         and answered_at is null
       order by received_at, provider_reference
      """;

  private static final String UNSETTLED =
      """
      select n.provider_reference, n.received_at
        from public.payment_notifications n
        join public.payments p on p.tenant_id = n.tenant_id and p.id = n.payment_id
       where n.tenant_id = :tenantId and n.answered_at is null
         and (n.provider_reference is distinct from p.provider_reference or p.status = 'EXPIRED')
       order by n.received_at, n.provider_reference
      """;

  private static final String ANSWERED =
      """
      update public.payment_notifications
         set answered_at = clock_timestamp()
       where tenant_id = :tenantId and payment_id = :paymentId and provider_reference = :charge
         and answered_at is null and received_at <= :askedAt
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcNotifiedCharges(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Optional<DuePayment> paymentOf(PaymentProvider provider, ProviderReference charge) {
    return found(jdbc.sql(BY_CHARGE).param("charge", charge.value()), provider);
  }

  @Override
  public Optional<DuePayment> paymentOf(PaymentProvider provider, PaymentId paymentId) {
    return found(jdbc.sql(BY_IDENTIFIER).param("paymentId", paymentId.value()), provider);
  }

  private static Optional<DuePayment> found(
      JdbcClient.StatementSpec lookup, PaymentProvider provider) {
    return lookup
        .param("provider", provider.name())
        .query((row, number) ->
            new DuePayment(
                new TenantId(row.getObject("tenant_id", UUID.class)),
                new PaymentId(row.getObject("payment_id", UUID.class))))
        .optional();
  }

  @Override
  public boolean announce(
      TenantId tenantId, PaymentId paymentId, ProviderReference charge, int most) {
    return on(ANNOUNCE, tenantId, paymentId)
            .param("charge", charge.value())
            .param("most", most)
            .update()
        == 1;
  }

  @Override
  public List<AnnouncedCharge> unanswered(TenantId tenantId, PaymentId paymentId) {
    return announced(on(UNANSWERED, tenantId, paymentId));
  }

  @Override
  public List<AnnouncedCharge> unsettled(TenantId tenantId) {
    guard.requireActive(tenantId);
    return announced(jdbc.sql(UNSETTLED).param("tenantId", tenantId.value()));
  }

  private static List<AnnouncedCharge> announced(JdbcClient.StatementSpec waiting) {
    return waiting
        .query((row, number) ->
            new AnnouncedCharge(
                new ProviderReference(row.getString("provider_reference")),
                row.getObject("received_at", OffsetDateTime.class).toInstant()))
        .list();
  }

  @Override
  public void answered(
      TenantId tenantId, PaymentId paymentId, ProviderReference charge, Instant askedAt) {
    on(ANSWERED, tenantId, paymentId)
        .param("charge", charge.value())
        .param("askedAt", askedAt.atOffset(ZoneOffset.UTC))
        .update();
  }

  private JdbcClient.StatementSpec on(String statement, TenantId tenantId, PaymentId paymentId) {
    guard.requireActive(tenantId);
    return jdbc.sql(statement)
        .param("tenantId", tenantId.value())
        .param("paymentId", paymentId.value());
  }
}
