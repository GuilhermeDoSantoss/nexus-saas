package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * One organization as its members read it ({@code ORG-03}): the same projection as the list, plus
 * the version that a change must name (optimistic concurrency).
 *
 * @param id the organization's identifier
 * @param name the display name
 * @param slug the unique, immutable handle
 * @param status the organization's status (always active when read through a resolved access)
 * @param version the stored version, the concurrency token of the next change
 * @param role the caller's role in the organization, as resolved for this request
 */
public record OrganizationDetails(
    TenantId id,
    String name,
    String slug,
    OrganizationStatus status,
    long version,
    TenantRole role) {

  /** Rejects an incomplete result. */
  public OrganizationDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(role, "role");
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
  }
}
