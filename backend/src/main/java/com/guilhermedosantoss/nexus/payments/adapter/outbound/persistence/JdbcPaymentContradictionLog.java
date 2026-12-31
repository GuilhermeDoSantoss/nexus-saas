package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.AfterCommit;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PaymentContradictionLog} sobre {@code payment_contradictions}, com a role de runtime.
 *
 * <p>Um só comando decide se a contradição é nova e a grava. Nenhuma restrição do banco poderia
 * decidir isso, porque depende de um tratamento, que está em outra tabela; o que protege a decisão
 * de uma corrida é o lock do pagamento, que quem chama já tem e que as funções do operador também
 * pedem.
 *
 * <p>A condição de "esperando por alguém" é a mesma das funções {@code
 * lookup.untreated_contradictions}, {@code lookup.payments_to_treat} e {@code
 * dismiss_payment_contradiction}: mudar uma exige mudar as quatro.
 *
 * <p>Uma contradição nova também é um aviso no log, depois de gravada, com o nosso identificador do
 * pagamento e a resposta do provedor, e nada sobre o dinheiro nem sobre quem pagou.
 */
@Component
final class JdbcPaymentContradictionLog implements PaymentContradictionLog {

  private static final Logger LOG = LoggerFactory.getLogger(JdbcPaymentContradictionLog.class);

  private static final String REGISTER =
      """
      insert into public.payment_contradictions (tenant_id, id, payment_id, answer)
      select :tenantId, :id, :paymentId, :answer
       where not exists (
               select 1
                 from public.payment_treatments t
                where t.tenant_id = :tenantId and t.payment_id = :paymentId
                  and t.kind in ('REFUND', 'CHARGEBACK'))
         and not exists (
               select 1
                 from public.payment_divergences d
                 join public.payment_treatments t
                   on t.tenant_id = d.tenant_id and t.divergence_id = d.id
                where d.tenant_id = :tenantId and d.payment_id = :paymentId
                  and d.reason = 'DUPLICATE_PAYMENT')
         and not exists (
               select 1
                 from public.payment_contradictions c
                where c.tenant_id = :tenantId and c.payment_id = :paymentId
                  and not exists (
                        select 1
                          from public.payment_treatments t
                         where t.tenant_id = c.tenant_id and t.contradiction_id = c.id))
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPaymentContradictionLog(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public boolean register(TenantId tenantId, PaymentId paymentId, Answer answer) {
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(answer, "answer");
    guard.requireActive(tenantId);
    int inserted =
        jdbc.sql(REGISTER)
            .param("tenantId", tenantId.value())
            .param("id", UUID.randomUUID())
            .param("paymentId", paymentId.value())
            .param("answer", answer.name())
            .update();
    boolean isNew = inserted == 1;
    if (isNew) {
      AfterCommit.run(() ->
          LOG.warn(
              "Payment {} is confirmed here and the provider now shows it as {}",
              paymentId,
              answer));
    }
    return isNew;
  }
}
