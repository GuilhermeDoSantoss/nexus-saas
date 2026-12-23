package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * An active link between a service principal and an organization ({@code IAM-05}).
 *
 * @param tenantId the linked organization
 * @param organizationSuspended whether that organization is suspended ({@code GOV-15})
 */
public record ServicePrincipalLink(TenantId tenantId, boolean organizationSuspended) {

  public ServicePrincipalLink {
    Objects.requireNonNull(tenantId, "tenantId");
  }
}
