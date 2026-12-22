package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Records a business event in the audit trail of the organization of the operation ({@code
 * AUD-01}).
 *
 * <p>Must be called inside the tenant transaction of the change it records, as its last write: the
 * event is committed with the change or rolled back with it. Called with no such transaction it
 * fails, before writing anything.
 */
public interface RecordAuditEventUseCase extends UnitUseCase<AuditRecord> {}
