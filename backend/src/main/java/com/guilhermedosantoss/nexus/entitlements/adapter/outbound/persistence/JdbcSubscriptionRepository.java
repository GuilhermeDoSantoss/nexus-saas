package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link SubscriptionRepository} over {@code subscriptions}.
 *
 * <p>Writes only the three columns the runtime role may insert; status and start come from the
 * database defaults, so no caller can backdate a period or start one suspended.
 */
@Component
final class JdbcSubscriptionRepository implements SubscriptionRepository {

  private static final String START_BASELINE =
      """
      insert into public.subscriptions (tenant_id, id, plan_code)
      values (:tenantId, :id, :planCode)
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
}
