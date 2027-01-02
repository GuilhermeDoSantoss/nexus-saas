package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Uma página da trilha de auditoria (AUD-03): {@code {"items": [...], "nextCursor": "..."}}; {@code
 * nextCursor} é {@code null} na última página.
 */
public record AuditPageResponse(List<AuditEventResponse> items, String nextCursor) {

  static AuditPageResponse of(KeysetSlice<AuditEntry> page, TenantId tenantId, AuditFilter filter) {
    return new AuditPageResponse(
        page.items().stream().map(AuditEventResponse::of).toList(),
        page.continueAfter(entry -> new AuditCursor(entry.occurredAt(), entry.id()))
            .map(cursor -> AuditCursorCodec.encode(cursor, tenantId, filter))
            .orElse(null));
  }
}
