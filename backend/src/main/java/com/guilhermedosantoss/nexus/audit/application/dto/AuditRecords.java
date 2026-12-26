package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.List;
import java.util.Objects;

/**
 * One action over several resources of the same kind in one operation, for example every invitation
 * revoked when its issuer loses the authority to grant it ({@code GOV-33}). Each resource becomes
 * an event of its own, with the same actor, action, time of transaction and correlation identifier;
 * the batch only changes how they are written.
 *
 * <p>As in {@link AuditRecord}, the actor is the identity of the context, never an argument, the
 * action comes from the catalog and every identifier is checked against its shape on construction
 * (AUD-04). A role change is never batched: it needs its own roles.
 *
 * @param context the organization and identity of the operation being audited
 * @param action the catalog entry, for example {@link
 *     AuditAction#INVITATION_REVOKED_ON_AUTHORITY_LOSS}
 * @param resourceIds the identifiers, in the order the events are written; may be empty
 */
public record AuditRecords(TenantContext context, AuditAction action, List<String> resourceIds) {

  public AuditRecords {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(action, "action");
    if (action.carriesRoles()) {
      throw new IllegalArgumentException(action.code() + " needs roles and cannot be batched");
    }
    resourceIds = List.copyOf(Objects.requireNonNull(resourceIds, "resourceIds"));
    resourceIds.forEach(action::requireIdentifier);
  }

  /** The kind of every resource, always the action's own. */
  public String resourceType() {
    return action.resourceType();
  }
}
