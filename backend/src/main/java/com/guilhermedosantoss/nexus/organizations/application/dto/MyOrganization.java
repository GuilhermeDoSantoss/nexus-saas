package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * One organization of the person's list ({@code ORG-03}, UC-ORG-02): what the future organization
 * switcher shows, and nothing more.
 *
 * <p>The status is returned, not filtered: a suspended organization stays in the list so the person
 * understands why it cannot be opened ({@code GOV-15}). The role is the person's role in that
 * organization only; it authorizes nothing by itself, because every request to the organization is
 * resolved again by the server.
 *
 * @param id the organization's identifier, used in every tenant-scoped route
 * @param name the display name
 * @param slug the unique, immutable handle
 * @param status active or suspended
 * @param role the person's role there
 */
public record MyOrganization(
    TenantId id, String name, String slug, OrganizationStatus status, TenantRole role) {

  /** Rejects an incomplete row. */
  public MyOrganization {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(role, "role");
  }
}
