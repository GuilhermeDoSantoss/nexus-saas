package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Um vínculo ativo entre um service principal e uma organização ({@code IAM-05}).
 *
 * @param tenantId a organização vinculada
 * @param organizationSuspended se essa organização está suspensa ({@code GOV-15})
 */
public record ServicePrincipalLink(TenantId tenantId, boolean organizationSuspended) {

  public ServicePrincipalLink {
    Objects.requireNonNull(tenantId, "tenantId");
  }
}
