package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * Read-only listing of the members of one organization ({@code ACC-02}), separate from {@link
 * MembershipRepository} because it serves pages to read, never memberships to change.
 *
 * <p>Tenant-scoped like the repository: every method runs inside a tenant transaction of the
 * organization it names, and Row-Level Security keeps every other organization's members out of
 * reach. Pages are in identity order, which the primary key {@code (tenant_id, identity_id)} serves
 * without sorting; a page starts strictly after the identity given, so pages never overlap.
 */
public interface MemberDirectory {

  /**
   * One page of the memberships of the organization with the given status, with the facts the
   * administrative view shows.
   *
   * @param tenantId the organization; the transaction must be bound to it
   * @param status which memberships
   * @param after list only identities after this one; empty for the first page
   * @param size the most rows to return, at least 1
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code tenantId} is active
   */
  List<MemberSummary> members(
      TenantId tenantId, MembershipStatus status, Optional<IdentityId> after, int size);

  /**
   * One page of the identities with an active membership in the organization: the only fact the
   * collaboration view may show.
   *
   * @param tenantId the organization; the transaction must be bound to it
   * @param after list only identities after this one; empty for the first page
   * @param size the most rows to return, at least 1
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code tenantId} is active
   */
  List<IdentityId> activeMembers(TenantId tenantId, Optional<IdentityId> after, int size);

  /**
   * How many identities have an active membership in the organization, counted by the database: the
   * size of the list {@link #activeMembers} walks, without reading its pages ({@code WEB-05}).
   *
   * @param tenantId the organization; the transaction must be bound to it
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code tenantId} is active
   */
  long countActiveMembers(TenantId tenantId);
}
