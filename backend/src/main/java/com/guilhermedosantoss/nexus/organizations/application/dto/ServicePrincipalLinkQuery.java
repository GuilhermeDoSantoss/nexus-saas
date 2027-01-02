package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O {@code principal} está vinculado a {@code tenantId}? ({@code IAM-05}).
 *
 * @param principal o emissor e o subject de um token de client credentials validado
 * @param tenantId a organização que a rota nomeia
 */
public record ServicePrincipalLinkQuery(ServicePrincipal principal, TenantId tenantId) {

  public ServicePrincipalLinkQuery {
    Objects.requireNonNull(principal, "principal");
    Objects.requireNonNull(tenantId, "tenantId");
  }
}
