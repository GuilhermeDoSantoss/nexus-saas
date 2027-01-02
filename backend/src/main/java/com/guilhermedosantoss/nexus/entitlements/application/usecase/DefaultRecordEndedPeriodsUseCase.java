package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;
import java.util.UUID;

/**
 * O {@link RecordEndedPeriodsUseCase} padrão. A marca no período e o evento na trilha são
 * confirmados juntos, então nunca há um sem o outro.
 *
 * <p>O evento é da plataforma e nomeia o período, nunca o pagamento: todo OWNER e ADMIN o lê na
 * trilha geral, onde nada financeiro aparece. O instante dele, como em todo evento, é o começo da
 * transação que o gravou, e não o fim do período.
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
