package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Default {@link ActivateSubscriptionUseCase}.
 *
 * <p>Whether a period is in force is the same rule of the quota and of the plan page ({@link
 * EffectivePlan}), at the instant of the confirmation: the three can never disagree about it.
 *
 * <p>The audit event names the period and not the payment: every OWNER and ADMIN reads it in the
 * general trail, where nothing financial appears.
 */
public final class DefaultActivateSubscriptionUseCase implements ActivateSubscriptionUseCase {

  private final ProjectQuotaRepository quota;
  private final SubscriptionRepository subscriptions;
  private final RecordAuditEventUseCase audit;

  public DefaultActivateSubscriptionUseCase(
      ProjectQuotaRepository quota,
      SubscriptionRepository subscriptions,
      RecordAuditEventUseCase audit) {
    this.quota = Objects.requireNonNull(quota, "quota");
    this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public Boolean execute(ActivateSubscriptionCommand command) {
    Objects.requireNonNull(command, "command");
    TenantId tenantId = command.context().tenantId();
    Instant startsAt = command.confirmedAt();
    PlanPeriod inForce = EffectivePlan.at(quota.planPeriods(tenantId), startsAt);
    if (inForce.plan() != PlanCode.FREE) {
      return false;
    }
    UUID subscriptionId = UUID.randomUUID();
    subscriptions.startPaidPeriod(
        tenantId,
        subscriptionId,
        PlanCode.PRO,
        command.paymentId(),
        startsAt,
        // Days of 24 hours, and not calendar days: the period lasts the same wherever the
        // organization is, and whatever its clocks do in the meantime.
        startsAt.plus(Duration.ofDays(command.periodDays())));
    audit.execute(
        AuditRecord.bySystem(
            command.context(), AuditAction.SUBSCRIPTION_ACTIVATED, subscriptionId.toString()));
    return true;
  }
}
