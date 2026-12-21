package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Stores and reads the memberships of one organization ({@code ORG-06}).
 *
 * <p>Tenant-scoped: every method runs inside the tenant transaction of the organization it names,
 * and an implementation refuses to run otherwise. Row-Level Security makes the memberships of any
 * other organization invisible and unwritable, so a membership can never be created in, or read
 * from, an organization other than the one the transaction is bound to.
 *
 * <p>Discovering the organizations of a person, before any tenant is chosen, is not this port's
 * job: it crosses organizations and is answered only by the restricted lookup function {@code
 * lookup.memberships_of_principal} (ADR-013), called by the tenant resolver ({@code ISO-06}).
 *
 * <p>Deliberately small: no listing, role change, revocation or removal. Those belong to member
 * administration ({@code ACC-02}) and arrive with it, together with the privileges they need.
 */
public interface MembershipRepository {

  /**
   * Stores a new, active membership.
   *
   * <p>Uniqueness of (organization, identity) is decided by the primary key at insert time, never
   * by a read made beforehand: two concurrent grants of the same membership end with exactly one
   * row.
   *
   * @throws MembershipAlreadyExistsException if the identity already has a membership, active or
   *     revoked, in this organization
   * @throws IllegalArgumentException if the membership is not active
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code membership.tenantId()} is active
   */
  void add(Membership membership);

  /**
   * The membership of {@code identityId} in {@code tenantId}, active or revoked, if any.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code tenantId} is active
   */
  Optional<Membership> find(TenantId tenantId, IdentityId identityId);
}
