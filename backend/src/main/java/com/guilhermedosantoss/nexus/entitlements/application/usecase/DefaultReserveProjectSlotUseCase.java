package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository.LockedUsage;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuota;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * Default {@link ReserveProjectSlotUseCase}, the steps of ADR-006 in order:
 *
 * <ol>
 *   <li>Lock and read the usage counter. Every later step runs while this lock is held, so no other
 *       reservation of the organization can interleave.
 *   <li>Read the plan periods and decide the plan in force at the database clock read after the
 *       lock was acquired (ENT-04): a reservation that waited past the end of a PRO period decides
 *       under FREE, the plan in force when it actually holds the counter.
 *   <li>Refuse when the counter is at or above the plan's limit.
 *   <li>Advance the counter by one.
 * </ol>
 *
 * <p>Fails closed: a missing counter or a missing FREE baseline is an internal error, never a
 * creation without a limit.
 */
public final class DefaultReserveProjectSlotUseCase implements ReserveProjectSlotUseCase {

  private final ProjectQuotaRepository quota;

  public DefaultReserveProjectSlotUseCase(ProjectQuotaRepository quota) {
    this.quota = Objects.requireNonNull(quota, "quota");
  }

  @Override
  public void execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    LockedUsage counter =
        quota
            .lockUsage(context.tenantId())
            .orElseThrow(() -> new IllegalStateException("The organization has no usage counter"));
    PlanPeriod inForce =
        EffectivePlan.at(quota.planPeriods(context.tenantId()), counter.lockedAt());
    new ProjectQuota(counter.activeProjects(), inForce.activeProjectLimit())
        .requireRoomForOneMore();
    quota.addActiveProject(context.tenantId());
  }
}
