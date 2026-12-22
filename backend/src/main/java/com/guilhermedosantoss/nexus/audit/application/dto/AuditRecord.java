package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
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
 */
public record AuditRecord(
    TenantContext context, String action, String resourceType, String resourceId) {

  public AuditRecord {
    Objects.requireNonNull(context, "context");
  }
}
