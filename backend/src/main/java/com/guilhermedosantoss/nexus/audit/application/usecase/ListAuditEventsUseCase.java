package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página da trilha de auditoria da organização para OWNER e ADMIN ({@code AUDIT_READ}, AUD-03,
 * FR-AUD-03), com o nome atual de cada autor, quando há.
 */
public interface ListAuditEventsUseCase
    extends UseCase<ListAuditEventsQuery, KeysetSlice<AuditEntry>> {}
