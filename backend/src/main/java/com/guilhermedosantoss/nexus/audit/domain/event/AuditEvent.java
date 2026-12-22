package com.guilhermedosantoss.nexus.audit.domain.event;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One event of the audit trail, before it is stored.
 *
 * <p>Invariants, the same the database checks: the action is lower-case words separated by dots
 * ({@code organization.provisioned}), the resource type one lower-case word, the resource
 * identifier a bounded token without spaces. Checking here first gives the caller a clear
 * programming error instead of a constraint violation in the middle of its transaction; the
 * database checks again because it is the last barrier. The time of the event is not here: the
 * database stamps it, so no caller can backdate one.
 *
 * @param tenantId the organization the event belongs to
 * @param id the event's identifier
 * @param actor the identity that performed the action
 * @param action what happened
 * @param resourceType the kind of resource acted upon
 * @param resourceId which resource
 */
public record AuditEvent(
    TenantId tenantId,
    UUID id,
    IdentityId actor,
    String action,
    String resourceType,
    String resourceId) {

  private static final Pattern ACTION = Pattern.compile("[a-z][a-z_]*(\\.[a-z][a-z_]*)+");
  private static final Pattern RESOURCE_TYPE = Pattern.compile("[a-z][a-z_]*");
  private static final Pattern RESOURCE_ID = Pattern.compile("[A-Za-z0-9._:-]+");
  private static final int MAX_NAME = 64;
  private static final int MAX_RESOURCE_ID = 128;

  public AuditEvent {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(actor, "actor");
    require(action, ACTION, MAX_NAME, "action");
    require(resourceType, RESOURCE_TYPE, MAX_NAME, "resourceType");
    require(resourceId, RESOURCE_ID, MAX_RESOURCE_ID, "resourceId");
  }

  private static void require(String value, Pattern shape, int maxLength, String name) {
    Objects.requireNonNull(value, name);
    if (value.length() > maxLength || !shape.matcher(value).matches()) {
      throw new IllegalArgumentException("Invalid audit " + name + ": " + value);
    }
  }
}
