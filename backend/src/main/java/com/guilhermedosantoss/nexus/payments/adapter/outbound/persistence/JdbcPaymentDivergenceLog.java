package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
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
 * {@link PaymentDivergenceLog} sobre {@code payment_divergences}, com a role de runtime.
 *
 * <p>Quem decide se a divergência é nova é a restrição de unicidade, com {@code on conflict do
 * nothing}, e quem conta isso é o número de linhas gravadas: duas transações que veem o mesmo
 * dinheiro ao mesmo tempo o registram uma vez só, sem ler a tabela.
 *
 * <p>Depois de gravada, uma divergência nova também é um aviso no log, com o nosso identificador do
 * pagamento e o motivo, e uma contagem ({@link PaymentOutcomeMeters}): é dinheiro que alguém
 * precisa devolver ou explicar. Quanto é, e de quem, fica no banco.
 */
@Component
final class JdbcPaymentDivergenceLog implements PaymentDivergenceLog {

  private static final Logger LOG = LoggerFactory.getLogger(JdbcPaymentDivergenceLog.class);

  private static final String REGISTER =
      """
      insert into public.payment_divergences
        (tenant_id, id, payment_id, provider_reference, amount_cents, currency, reason)
      values (:tenantId, :id, :paymentId, :reference, :cents, :currency, :reason)
      on conflict do nothing
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;
  private final PaymentOutcomeMeters outcomes;

  JdbcPaymentDivergenceLog(
      JdbcClient jdbc, TenantTransactionGuard guard, PaymentOutcomeMeters outcomes) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
    this.outcomes = Objects.requireNonNull(outcomes, "outcomes");
  }

  @Override
  public boolean register(TenantId tenantId, Settlement.Divergent divergence) {
    Objects.requireNonNull(divergence, "divergence");
    guard.requireActive(tenantId);
    ReceivedMoney received = divergence.received();
    int inserted =
        jdbc.sql(REGISTER)
            .param("tenantId", tenantId.value())
            .param("id", UUID.randomUUID())
            .param("paymentId", received.payment().value())
            .param("reference", received.reference().value())
            .param("cents", received.amount().cents())
            .param("currency", received.amount().currency().getCurrencyCode())
            .param("reason", divergence.reason().name())
            .update();
    boolean isNew = inserted == 1;
    if (isNew) {
      AfterCommit.run(() -> {
        LOG.warn(
            "Payment {} received money that somebody has to look at: {}",
            received.payment(),
            divergence.reason());
        outcomes.recordDivergence(divergence.reason());
      });
    }
    return isNew;
  }
}
