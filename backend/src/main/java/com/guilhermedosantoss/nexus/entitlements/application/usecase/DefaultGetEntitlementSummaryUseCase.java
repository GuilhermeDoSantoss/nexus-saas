package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader.Reading;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuota;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link GetEntitlementSummaryUseCase}.
 *
 * <p>The matrix first ({@code PLAN_READ_USAGE}, every role), then one read-only tenant transaction
 * with one statement ({@link PlanUsageReader}). The plan in force and the over-limit state are
 * decided by the same domain rules the reservation uses ({@link EffectivePlan}, {@link
 * ProjectQuota}), so the screen can never disagree with what a creation would do at that instant.
 * The instant is the database's, read with the data; without the quota lock it is a snapshot that a
 * concurrent creation may make old a moment later, which is what a read answers.
 *
 * <p>Fails closed: an organization without a usage counter or without its FREE baseline is an
 * internal error, never an answer without limits.
 */
public final class DefaultGetEntitlementSummaryUseCase implements GetEntitlementSummaryUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PlanUsageReader reader;

  public DefaultGetEntitlementSummaryUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PlanUsageReader reader) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.reader = Objects.requireNonNull(reader, "reader");
  }

  @Override
  public EntitlementSummary execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    guard.require(access, Permission.PLAN_READ_USAGE, ResourceFacts.none());
    Reading reading =
        transactions.read(
            access.context(),
            () ->
                reader
                    .read(access.context().tenantId())
                    .orElseThrow(
                        () -> new IllegalStateException("The organization has no usage counter")));
    PlanPeriod inForce = EffectivePlan.at(reading.periods(), reading.readAt());
    ProjectQuota quota = new ProjectQuota(reading.activeProjects(), inForce.activeProjectLimit());
    boolean paid = inForce.plan() != PlanCode.FREE;
    return new EntitlementSummary(
        inForce.plan(),
        paid ? Optional.of(inForce.startsAt()) : Optional.empty(),
        paid ? Optional.ofNullable(inForce.endsAt()) : Optional.empty(),
        quota.limit(),
        quota.activeProjects(),
        quota.slotsLeft(),
        quota.isOverLimit(),
        reading.readAt());
  }
}
