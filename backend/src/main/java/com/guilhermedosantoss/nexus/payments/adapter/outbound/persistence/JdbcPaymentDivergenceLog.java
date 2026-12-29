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
 * {@link PaymentDivergenceLog} over {@code payment_divergences}, as the runtime role.
 *
 * <p>Whether the divergence is new is decided by the unique constraint, with {@code on conflict do
 * nothing}, and told by the number of rows written: two transactions that see the same money at the
 * same time record it once, and the role needs no {@code SELECT} on the table.
 *
 * <p>A new divergence is also a warning in the log, once it is committed, with our identifier of
 * the payment and the reason: it is money that somebody has to return or to explain. How much it
 * is, and of whom, stays in the database.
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

  JdbcPaymentDivergenceLog(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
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
      AfterCommit.run(() ->
          LOG.warn(
              "Payment {} received money that somebody has to look at: {}",
              received.payment(),
              divergence.reason()));
    }
    return isNew;
  }
}
