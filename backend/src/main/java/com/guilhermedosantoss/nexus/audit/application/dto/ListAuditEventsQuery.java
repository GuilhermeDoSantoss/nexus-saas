package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A page of the organization's audit trail (AUD-03).
 *
 * @param access the caller's resolved access; never built from client input
 * @param filter what to narrow to
 * @param page the position and size, already bound to this organization and filter by the edge
 */
public record ListAuditEventsQuery(
    TenantAccess access, AuditFilter filter, PageRequest<AuditCursor> page) {

  public ListAuditEventsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(filter, "filter");
    Objects.requireNonNull(page, "page");
  }
}
