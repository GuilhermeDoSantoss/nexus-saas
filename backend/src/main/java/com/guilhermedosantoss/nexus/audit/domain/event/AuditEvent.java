package com.guilhermedosantoss.nexus.audit.domain.event;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One event of the audit trail, before it is stored.
 *
 * <p>Invariants, the same the database checks: the action is lower-case words separated by dots
 * ({@code organization.provisioned}), the resource type one lower-case word, the resource
 * identifier a canonical UUID or a pair of them ({@link AuditShapes}). Checking here first gives
 * the caller a clear programming error instead of a constraint violation in the middle of its
 * transaction; the database checks again because it is the last barrier. The time of the event is
 * not here: the database stamps it, so no caller can backdate one.
 *
 * <p>A role change carries the member's previous and new role ({@code ACC-02}), both or neither,
 * and never the same role twice: two closed values, not free-form metadata, so no personal data can
 * enter through them. Every other event leaves both empty.
 *
 * @param tenantId the organization the event belongs to
 * @param id the event's identifier
 * @param actor the identity that performed the action; empty when the platform did it by itself
 * @param action what happened
 * @param resourceType the kind of resource acted upon
 * @param resourceId which resource
 * @param previousRole the role the member had, for a role change; otherwise {@code null}
 * @param newRole the role the member received, for a role change; otherwise {@code null}
 */
public record AuditEvent(
    TenantId tenantId,
    UUID id,
    Optional<IdentityId> actor,
    String action,
    String resourceType,
    String resourceId,
    TenantRole previousRole,
    TenantRole newRole) {

  public AuditEvent {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(actor, "actor");
    require(action, AuditShapes.isAction(action), "action");
    require(resourceType, AuditShapes.isResourceType(resourceType), "resourceType");
    require(resourceId, AuditShapes.isResourceId(resourceId), "resourceId");
    if ((previousRole == null) != (newRole == null)) {
      throw new IllegalArgumentException("A role change needs both the previous and the new role");
    }
    if (previousRole != null && previousRole == newRole) {
      throw new IllegalArgumentException("A role change must change the role");
    }
  }

  /** An event of a person that is not a role change. */
  public AuditEvent(
      TenantId tenantId,
      UUID id,
      IdentityId actor,
      String action,
      String resourceType,
      String resourceId) {
    this(tenantId, id, Optional.of(actor), action, resourceType, resourceId, null, null);
  }

  // The shapes are AuditShapes', shared with the query filters and mirrored by the constraints.
  private static void require(String value, boolean wellShaped, String name) {
    Objects.requireNonNull(value, name);
    if (!wellShaped) {
      throw new IllegalArgumentException("Invalid audit " + name + ": " + value);
    }
  }
}
