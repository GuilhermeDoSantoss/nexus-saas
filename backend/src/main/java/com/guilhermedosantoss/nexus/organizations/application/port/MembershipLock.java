package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Locks one membership against change for the rest of the current transaction ({@code PRJ-01}).
 * Separate from {@link MembershipRepository} because only the in-transaction role check needs it.
 */
public interface MembershipLock {
  /**
   * Locks the membership against changes until the end of the current transaction and reads it. A
   * share lock: other share locks pass, a role change or a revocation (member administration, which
   * locks for update) waits for this transaction, and this one waits for a change already in
   * progress, then reads its committed result.
   *
   * <p>Must run inside the read-write tenant transaction of {@code tenantId}. The wait is bounded
   * like member administration's; past it the call fails as a transient error.
   *
   * @return the membership as locked, whatever its status, or empty if there is none
   */
  Optional<Membership> lockAgainstChange(TenantId tenantId, IdentityId identityId);

  /**
   * Locks several memberships against changes, like {@link #lockAgainstChange}, in one statement
   * and in identity order ({@code PRJ-05}).
   *
   * @return the memberships found, whatever their status; an identity without one is absent
   */
  List<Membership> lockAllAgainstChange(TenantId tenantId, Set<IdentityId> identityIds);
}
