package com.guilhermedosantoss.nexus.audit.application.port;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Reads the audit trail (AUD-03), apart from {@link AuditTrail}, which only appends: the read side
 * needs no write and the write side no read. Runs inside the read-only tenant transaction of {@code
 * tenantId}; Row-Level Security keeps every row of another organization out of reach.
 */
public interface AuditTrailQueries {

  /**
   * At most {@code page.rowsToRead()} events of the organization that match {@code filter}, newest
   * first, ties by identifier descending, strictly after {@code page.after()} when present. One
   * statement: the filters are applied before the limit, so a filtered page is never short because
   * unmatched rows were counted. The author's name is left empty for the caller to fill.
   *
   * <p>Financial events ({@link AuditAction#financial()}) are never among them, not even when the
   * filter names one: the answer is then empty, as for anything that did not happen.
   */
  List<AuditEntry> page(TenantId tenantId, AuditFilter filter, PageRequest<AuditCursor> page);
}
