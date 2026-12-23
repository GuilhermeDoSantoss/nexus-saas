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
 * <p>As in {@link AuditRecord}, the actor is the identity of the context, never an argument.
 *
 * @param context the organization and identity of the operation being audited
 * @param action closed-vocabulary action, for example {@code invitation.revoked_on_authority_loss}
 * @param resourceType the kind of every resource, for example {@code invitation}
 * @param resourceIds the identifiers, in the order the events are written; may be empty
 */
public record AuditRecords(
    TenantContext context, String action, String resourceType, List<String> resourceIds) {

  public AuditRecords {
    Objects.requireNonNull(context, "context");
    resourceIds = List.copyOf(Objects.requireNonNull(resourceIds, "resourceIds"));
  }
}
