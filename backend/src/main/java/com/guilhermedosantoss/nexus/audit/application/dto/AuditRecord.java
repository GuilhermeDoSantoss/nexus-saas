package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * What a capability asks to record: the action and the resource, in the tenant context of the
 * operation. The actor is the identity of that context, never a separate argument, so a caller
 * cannot attribute an action to someone else.
 *
 * @param context the organization and identity of the operation being audited
 * @param action closed-vocabulary action, for example {@code organization.provisioned}
 * @param resourceType the kind of resource, for example {@code organization}
 * @param resourceId the resource's identifier
 * @param previousRole for a role change, the role the member had; otherwise {@code null}
 * @param newRole for a role change, the role the member received; otherwise {@code null}
 */
public record AuditRecord(
    TenantContext context,
    String action,
    String resourceType,
    String resourceId,
    TenantRole previousRole,
    TenantRole newRole) {

  public AuditRecord {
    Objects.requireNonNull(context, "context");
  }

  /** A record of an action that is not a role change. */
  public AuditRecord(TenantContext context, String action, String resourceType, String resourceId) {
    this(context, action, resourceType, resourceId, null, null);
  }

  /**
   * A role change of the member {@code resourceId}: the event says which role it had and which it
   * received.
   */
  public static AuditRecord roleChange(
      TenantContext context,
      String action,
      String resourceType,
      String resourceId,
      TenantRole previousRole,
      TenantRole newRole) {
    return new AuditRecord(
        context,
        action,
        resourceType,
        resourceId,
        Objects.requireNonNull(previousRole, "previousRole"),
        Objects.requireNonNull(newRole, "newRole"));
  }
}
