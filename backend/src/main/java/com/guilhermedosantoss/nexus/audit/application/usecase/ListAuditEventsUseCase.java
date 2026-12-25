package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * A page of the organization's audit trail for OWNER and ADMIN ({@code AUDIT_READ}, AUD-03,
 * FR-AUD-03), with the current display name of each author when there is one.
 */
public interface ListAuditEventsUseCase
    extends UseCase<ListAuditEventsQuery, KeysetSlice<AuditEntry>> {}
