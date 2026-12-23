package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * What a resolved integration request may act on ({@code IAM-05}): the organization of the route,
 * confirmed against the active link of the service principal, and the principal itself.
 *
 * <p>No role and no person. What the principal may do is decided by the scope the security chain
 * already required for the operation; this value only says in which organization. It is not a
 * {@link TenantAccess} on purpose: nothing written for people (permission matrix, member
 * administration, audit of an actor) accepts it, so a machine cannot become an OWNER or an ADMIN.
 *
 * @param tenantId the organization of the route, linked to the principal
 * @param principal the service principal of the validated token
 */
public record IntegrationAccess(TenantId tenantId, ServicePrincipal principal) {

  public IntegrationAccess {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(principal, "principal");
  }
}
