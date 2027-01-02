package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link SubscriptionRepository} sobre {@code subscriptions}.
 *
 * <p>O FREE de base recebe o começo do valor padrão do banco. Um período pago começa no instante
 * registrado como a confirmação do pagamento, então quem chama é que o informa. Nenhum comando
 * grava a situação, e a role de runtime nem poderia: um período nunca nasce suspenso.
 */
@Component
final class JdbcSubscriptionRepository implements SubscriptionRepository {

  private static final String START_BASELINE =
      """
      insert into public.subscriptions (tenant_id, id, plan_code)
      values (:tenantId, :id, :planCode)
      """;

  private static final String START_PAID_PERIOD =
      """
      insert into public.subscriptions
        (tenant_id, id, plan_code, payment_id, starts_at, ends_at)
      values (:tenantId, :id, :planCode, :paymentId, :startsAt, :endsAt)
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcSubscriptionRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public void startBaseline(TenantId tenantId, UUID subscriptionId, PlanCode plan) {
    Objects.requireNonNull(subscriptionId, "subscriptionId");
    Objects.requireNonNull(plan, "plan");
    guard.requireActive(tenantId);
    jdbc.sql(START_BASELINE)
        .param("tenantId", tenantId.value())
        .param("id", subscriptionId)
        .param("planCode", plan.name())
        .update();
  }

  @Override
  public void startPaidPeriod(
      TenantId tenantId,
      UUID subscriptionId,
      PlanCode plan,
      UUID paymentId,
      Instant startsAt,
      Instant endsAt) {
    guard.requireActive(tenantId);
    jdbc.sql(START_PAID_PERIOD)
        .param("tenantId", tenantId.value())
        .param("id", subscriptionId)
        .param("planCode", plan.name())
        .param("paymentId", paymentId)
        .param("startsAt", startsAt.atOffset(ZoneOffset.UTC))
        .param("endsAt", endsAt.atOffset(ZoneOffset.UTC))
        .update();
  }
}
