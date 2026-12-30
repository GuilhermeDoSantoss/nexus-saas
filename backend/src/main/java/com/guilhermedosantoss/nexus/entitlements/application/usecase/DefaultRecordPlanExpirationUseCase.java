package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Default {@link RecordPlanExpirationUseCase}: one short transaction of the organization.
 *
 * <p><b>It does not take the quota lock</b> ({@code usage}), unlike everything that depends on the
 * plan in force: nothing is decided here, and a routine must not make a project creation wait. The
 * row of the period is enough to keep two instances, or an operator interrupting the plan at that
 * moment, from both writing its end (ADR-006).
 */
public final class DefaultRecordPlanExpirationUseCase implements RecordPlanExpirationUseCase {

  private final SystemTenantAccess access;
  private final TenantTransactionRunner transactions;
  private final RecordEndedPeriodsUseCase endedPeriods;

  public DefaultRecordPlanExpirationUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      RecordEndedPeriodsUseCase endedPeriods) {
    this.access = Objects.requireNonNull(access, "access");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.endedPeriods = Objects.requireNonNull(endedPeriods, "endedPeriods");
  }

  @Override
  public void execute(TenantId tenantId) {
    Objects.requireNonNull(tenantId, "tenantId");
    TenantContext context = access.contextOf(tenantId);
    transactions.run(context, () -> endedPeriods.execute(context));
  }
}
