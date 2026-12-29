package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;

/**
 * Persistence of an organization's plan periods.
 *
 * <p>Tenant-scoped: every call must run inside the tenant transaction of {@code tenantId}, and the
 * implementation refuses otherwise before touching the database.
 */
public interface SubscriptionRepository {

  /**
   * Starts the permanent, open-ended baseline period of {@code plan} for the organization.
   *
   * <p>A second baseline for the same organization is refused by the database's unique index, not
   * by a prior check: two concurrent calls cannot both pass a check, but only one can pass the
   * index.
   */
  void startBaseline(TenantId tenantId, UUID subscriptionId, PlanCode plan);

  /**
   * Starts the period of a paid plan that a payment bought. Called only with the plan state of the
   * organization locked in the same transaction ({@link ProjectQuotaRepository#lockUsage}).
   *
   * <p>A second period for the same payment, a payment of another organization or of none, are
   * refused by the constraints of the table, and the transaction can only be rolled back.
   *
   * @param startsAt first instant of the period
   * @param endsAt first instant after it
   */
  void startPaidPeriod(
      TenantId tenantId,
      UUID subscriptionId,
      PlanCode plan,
      UUID paymentId,
      Instant startsAt,
      Instant endsAt);
}
