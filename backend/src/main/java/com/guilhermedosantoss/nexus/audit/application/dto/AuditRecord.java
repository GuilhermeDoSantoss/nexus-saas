package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * What a capability asks to record: an action of the closed catalog and the resource it is about,
 * in the tenant context of the operation. The actor is the identity of that context or, for {@link
 * #bySystem}, nobody: never a separate argument, so a caller cannot attribute an action to someone
 * else.
 *
 * <p>Checked on construction (AUD-04): the action comes from {@link AuditAction}, the resource type
 * is the action's own, the identifier has the action's shape (a UUID or a pair of them, never free
 * text), and only a role change carries roles, always both. A record that would put anything else
 * in the trail cannot be built.
 *
 * @param context the organization and identity of the operation being audited
 * @param action the catalog entry, for example {@link AuditAction#ORGANIZATION_PROVISIONED}
 * @param resourceId the resource's identifier, in the action's {@link AuditAction.IdentifierFormat}
 * @param previousRole for a role change, the role the member had; otherwise {@code null}
 * @param newRole for a role change, the role the member received; otherwise {@code null}
 * @param bySystem whether the platform did it by itself, and not the identity of the context, which
 *     then only says in whose organization
 */
public record AuditRecord(
    TenantContext context,
    AuditAction action,
    String resourceId,
    TenantRole previousRole,
    TenantRole newRole,
    boolean bySystem) {

  public AuditRecord {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(action, "action");
    action.requireIdentifier(resourceId);
    // A role change carries both roles; every other action carries none. Half a pair is refused.
    boolean bothRoles = previousRole != null && newRole != null;
    boolean noRoles = previousRole == null && newRole == null;
    if (action.carriesRoles() ? !bothRoles : !noRoles) {
      throw new IllegalArgumentException(
          action.code() + (action.carriesRoles() ? " needs both roles" : " carries no roles"));
    }
  }

  /** A record of an action that is not a role change. */
  public AuditRecord(TenantContext context, AuditAction action, String resourceId) {
    this(context, action, resourceId, null, null, false);
  }

  /**
   * A record of something that no person did: the platform learned it, or decided it, by itself
   * (for example, that the provider received the money of a payment).
   */
  public static AuditRecord bySystem(TenantContext context, AuditAction action, String resourceId) {
    return new AuditRecord(context, action, resourceId, null, null, true);
  }

  /**
   * A role change of the member {@code resourceId}: the event says which role it had and which it
   * received.
   */
  public static AuditRecord roleChange(
      TenantContext context,
      AuditAction action,
      String resourceId,
      TenantRole previousRole,
      TenantRole newRole) {
    return new AuditRecord(
        context,
        action,
        resourceId,
        Objects.requireNonNull(previousRole, "previousRole"),
        Objects.requireNonNull(newRole, "newRole"),
        false);
  }

  /** The kind of resource, always the action's own. */
  public String resourceType() {
    return action.resourceType();
  }
}
