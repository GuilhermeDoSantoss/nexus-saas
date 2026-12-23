package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Is {@code principal} linked to {@code tenantId}? ({@code IAM-05}).
 *
 * @param principal the issuer and subject of a validated client credentials token
 * @param tenantId the organization named by the route
 */
public record ServicePrincipalLinkQuery(ServicePrincipal principal, TenantId tenantId) {

  public ServicePrincipalLinkQuery {
    Objects.requireNonNull(principal, "principal");
    Objects.requireNonNull(tenantId, "tenantId");
  }
}
