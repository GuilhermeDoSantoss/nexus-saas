package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/** Monta o modelo de leitura de uma organização a partir do aggregate, num lugar só. */
final class OrganizationViews {

  private OrganizationViews() {}

  static OrganizationDetails details(Organization organization, long version, TenantRole role) {
    return new OrganizationDetails(
        organization.id(),
        organization.name().value(),
        organization.slug().value(),
        organization.status(),
        version,
        role);
  }
}
