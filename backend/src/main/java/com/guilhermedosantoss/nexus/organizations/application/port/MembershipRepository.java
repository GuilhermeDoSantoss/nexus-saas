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
 * <p><b>Member administration ({@code ACC-02}).</b> A role change or a removal first {@linkplain
 * #lockForAdministration locks} the rows it depends on, then {@linkplain #update stores} the
 * membership. Listing belongs to the read-only {@link MemberDirectory}. A membership is never
 * deleted: a removed member is a revoked row, kept as history.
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

  /**
   * Locks, until the transaction ends, every membership a change to {@code target} depends on, and
   * returns them as committed: the active OWNERs of the organization, the acting member and the
   * target.
   *
   * <p><b>Why all OWNERs.</b> The organization must keep an active OWNER ({@code OwnerContinuity}).
   * Holding every active OWNER row makes each change that could remove an OWNER wait for the
   * others, and read their committed result when it resumes, so two concurrent changes can never
   * both remove the last two. A change that cannot remove an OWNER takes the same locks: one path
   * for every change keeps the reasoning in one place.
   *
   * <p><b>Order.</b> The rows are locked in one statement, in identity order, so two transactions
   * locking membership rows for administration can wait for each other but do not form a waiting
   * cycle on these rows (the share locks of {@code MembershipLock} take the same rows in the same
   * order). What follows these locks in the same transaction keeps the global order of ADR-006:
   * invitation rows (create, revoke, accept, {@code GOV-33}), then participations and tasks (the
   * handlers of a membership's end or role change), then the organization row ({@code tenants}:
   * settings change, acceptance). Any new lock taken after these must follow that order.
   *
   * <p><b>Bounded wait.</b> The wait for a lock is limited; past it the operation fails as a
   * transient error and the transaction rolls back with nothing changed.
   *
   * @param tenantId the organization; the transaction must be bound to it
   * @param actor the identity performing the change
   * @param target the member changed
   * @return the locked rows, never {@code null}
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code tenantId} is active; in a read-only one the database
   *     itself refuses the lock
   */
  LockedMemberships lockForAdministration(TenantId tenantId, IdentityId actor, IdentityId target);

  /**
   * Stores the role and status of an existing membership. Its organization, person and creation
   * time never change; the database stamps when a revoked membership ended.
   *
   * <p>Call only with a membership returned by {@link #lockForAdministration} in the same
   * transaction: the lock is what makes the decisions taken on it still true when it is written.
   *
   * @throws IllegalStateException if no row was updated, which only a defect can cause after the
   *     lock
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code membership.tenantId()} is active
   */
  void update(Membership membership);
}
