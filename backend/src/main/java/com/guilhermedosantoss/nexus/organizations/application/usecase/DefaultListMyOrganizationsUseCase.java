package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationsOfPrincipalLookup;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.util.List;
import java.util.Objects;

/**
 * Default {@link ListMyOrganizationsUseCase}: one call to the restricted lookup with the issuer and
 * subject the login validated. No tenant transaction, because no tenant is chosen yet; no
 * permission matrix, because no organization is acted upon: the lookup itself returns only this
 * principal's memberships.
 */
public final class DefaultListMyOrganizationsUseCase implements ListMyOrganizationsUseCase {

  private final OrganizationsOfPrincipalLookup lookup;

  public DefaultListMyOrganizationsUseCase(OrganizationsOfPrincipalLookup lookup) {
    this.lookup = Objects.requireNonNull(lookup, "lookup");
  }

  @Override
  public List<MyOrganization> execute(AuthenticatedIdentity person) {
    Objects.requireNonNull(person, "person");
    return List.copyOf(lookup.organizationsOf(person.issuer(), person.subject()));
  }
}
