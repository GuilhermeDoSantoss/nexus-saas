package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The organization's audit trail, browser API (AUD-03, FR-AUD-03, Blueprint BP-API-06).
 *
 * <p>{@code GET /app/api/v1/organizations/{tenantId}/audit?action=&resourceType=&resourceId=&from=
 * &to=&limit=50&cursor=}: newest first, ties by identifier, OWNER and ADMIN only ({@code
 * AUDIT_READ}); an ADMIN sees events about OWNERs too (decision D7). Filters are exact and combine
 * with AND (decision D6): {@code action} and {@code resourceType} in the trail's closed shapes,
 * {@code resourceId} as recorded, {@code from} inclusive and {@code to} exclusive as ISO-8601
 * instants. Answers: {@code 200 {items, nextCursor}}; {@code 400 audit.invalid_filter} or {@code
 * audit.invalid_cursor}; {@code 403} for MANAGER, MEMBER and VIEWER; {@code 401} without a session;
 * {@code 404 tenant.not_found}; {@code 403 tenant.suspended}. Never cached.
 *
 * <p>Read-only: the trail is append-only and nothing here changes it. Not exposed on the
 * integration API.
 */
public interface AuditAPI {

  String AUDIT_PATH = "/app/api/v1/organizations/{tenantId}/audit";

  @GetMapping(path = AUDIT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<AuditPageResponse> list(
      TenantAccess access,
      @RequestParam(name = "action", required = false) String action,
      @RequestParam(name = "resourceType", required = false) String resourceType,
      @RequestParam(name = "resourceId", required = false) String resourceId,
      @RequestParam(name = "from", required = false) String from,
      @RequestParam(name = "to", required = false) String to,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);
}
