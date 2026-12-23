package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Records one action over several resources as one event per resource, written by a single
 * statement ({@code AUD-01}, {@code GOV-33}).
 *
 * <p>Same contract as {@link RecordAuditEventUseCase}: called inside the tenant transaction of the
 * change it records, as its last write, so the events commit or roll back with it; outside such a
 * transaction it fails before writing. An empty batch writes nothing. Every event is validated as a
 * single one would be, before anything is written.
 */
public interface RecordAuditEventsUseCase extends UnitUseCase<AuditRecords> {}
