package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import java.util.List;

/**
 * The organizations where one authenticated principal holds an active membership ({@code ORG-03},
 * UC-ORG-02), read before any tenant context exists.
 *
 * <p>Crossing organizations is only allowed through the restricted lookup function {@code
 * lookup.organizations_of_principal} (ADR-013): the runtime role cannot read {@code tenants} or
 * {@code memberships} outside the tenant of a transaction. One statement answers for all the
 * organizations at once, so the cost does not grow with a query per organization.
 */
public interface OrganizationsOfPrincipalLookup {

  /**
   * The active memberships of exactly this principal, with organization name, slug and status, in
   * slug order; empty for a principal without memberships. Revoked memberships are never returned.
   *
   * @param issuer issuer of the authenticated principal, as validated at login
   * @param subject subject of the authenticated principal, as validated at login
   */
  List<MyOrganization> organizationsOf(String issuer, String subject);
}
