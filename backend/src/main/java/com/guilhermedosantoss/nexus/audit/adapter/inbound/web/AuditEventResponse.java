package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * One event of the trail as the browser API shows it (AUD-03). {@code actor.currentDisplayName} is
 * the author's name now, or {@code null} when the author is no longer an active member or has no
 * name (decision D5): the identifier is always there to fall back on, and no historical name
 * exists. {@code previousRole} and {@code newRole} are filled only for role changes. Never an
 * e-mail, a token, a correlation id or free text.
 */
public record AuditEventResponse(
    String id,
    String occurredAt,
    String action,
    String resourceType,
    String resourceId,
    Actor actor,
    String previousRole,
    String newRole) {

  /** Who did it: always the identifier, and the current name when there is one. */
  public record Actor(String identityId, String currentDisplayName) {}

  static AuditEventResponse of(AuditEntry entry) {
    return new AuditEventResponse(
        entry.id().toString(),
        entry.occurredAt().toString(),
        entry.action(),
        entry.resourceType(),
        entry.resourceId(),
        new Actor(entry.actor().toString(), entry.actorCurrentName().orElse(null)),
        entry.previousRole().map(TenantRole::name).orElse(null),
        entry.newRole().map(TenantRole::name).orElse(null));
  }
}
