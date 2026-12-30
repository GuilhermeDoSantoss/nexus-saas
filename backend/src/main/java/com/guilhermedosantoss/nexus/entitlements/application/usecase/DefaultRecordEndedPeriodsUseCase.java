package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;
import java.util.UUID;

/**
 * Default {@link RecordEndedPeriodsUseCase}. The mark on the period and the event in the trail are
 * committed together, so there is never one without the other.
 *
 * <p>The event is of the platform and names the period, never the payment: every OWNER and ADMIN
 * reads it in the general trail, where nothing financial appears. Its instant, as in every event,
 * is the start of the transaction that wrote it, and not the end of the period.
 */
public final class DefaultRecordEndedPeriodsUseCase implements RecordEndedPeriodsUseCase {

  private final PlanExpirationRecords expirations;
  private final RecordAuditEventUseCase audit;

  public DefaultRecordEndedPeriodsUseCase(
      PlanExpirationRecords expirations, RecordAuditEventUseCase audit) {
    this.expirations = Objects.requireNonNull(expirations, "expirations");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public void execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    for (UUID period : expirations.record(context.tenantId())) {
      audit.execute(
          AuditRecord.bySystem(context, AuditAction.SUBSCRIPTION_EXPIRED, period.toString()));
    }
  }
}
