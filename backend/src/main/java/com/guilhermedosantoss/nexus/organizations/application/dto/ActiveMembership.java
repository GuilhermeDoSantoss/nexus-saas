package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * An active membership of one principal in one organization, read before any tenant context exists.
 *
 * <p>Only active memberships are ever represented: a revoked or missing one has no value at all.
 * The organization's state is returned rather than filtered, because a suspended organization is
 * answered differently from a missing membership ({@code GOV-15}); deciding that is the caller's
 * job.
 *
 * @param identityId platform identity the principal resolves to, read in the same statement
 * @param tenantId the organization
 * @param role role of the identity in that organization
 * @param organizationSuspended whether the organization is suspended
 */
public record ActiveMembership(
    IdentityId identityId, TenantId tenantId, TenantRole role, boolean organizationSuspended) {

  /**
   * Rejects an incomplete membership.
   *
   * @throws NullPointerException if any reference component is null
   */
  public ActiveMembership {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(role, "role");
  }
}
