package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/** Builds the read model of an organization from the aggregate, in one place. */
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
