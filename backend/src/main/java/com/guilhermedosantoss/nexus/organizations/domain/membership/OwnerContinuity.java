package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Set;

/**
 * The rule that an organization never stays without an active OWNER ({@code ACC-02}, invariant I1
 * of the access control matrix, {@code GOV-25} C).
 *
 * <p><b>What it decides.</b> Whether one change to one member would leave the organization with no
 * active OWNER: removing an active OWNER, or giving an active OWNER another role, is refused when
 * that OWNER is the only one. Promotions, changes among the other roles and changes to a revoked
 * membership never reduce the OWNERs and always pass.
 *
 * <p><b>Why it is only correct under a lock.</b> The answer is only as good as the set of OWNERs it
 * is given. Counted by two concurrent transactions without coordination, two OWNERs could each see
 * the other and both leave. The caller must therefore build it from the active OWNER rows it has
 * locked in the same transaction ({@code MembershipRepository#lockForAdministration}), and keep the
 * lock until it commits: every other change that could remove one of those OWNERs then waits, and
 * reads the committed result when it resumes. Built from any other read, it proves nothing.
 *
 * <p>Pure domain: no database, no clock, no framework.
 */
public final class OwnerContinuity {

  private final Set<IdentityId> activeOwners;

  private OwnerContinuity(Set<IdentityId> activeOwners) {
    this.activeOwners = Set.copyOf(Objects.requireNonNull(activeOwners, "activeOwners"));
  }

  /**
   * The rule over the active OWNERs of one organization, as locked by the caller's transaction.
   *
   * @param activeOwners the identities holding an active OWNER membership, read under lock
   */
  public static OwnerContinuity of(Set<IdentityId> activeOwners) {
    return new OwnerContinuity(activeOwners);
  }

  /**
   * Refuses a role change that would leave no active OWNER.
   *
   * @param member the member whose role changes, as locked
   * @param newRole the role it would receive
   * @throws LastOwnerException if {@code member} is the only active OWNER and {@code newRole} is
   *     not OWNER
   */
  public void requireAnOwnerAfterRoleChange(Membership member, MembershipRole newRole) {
    Objects.requireNonNull(newRole, "newRole");
    if (newRole != MembershipRole.OWNER) {
      requireAnotherOwner(member);
    }
  }

  /**
   * Refuses a removal that would leave no active OWNER.
   *
   * @param member the member to remove, as locked
   * @throws LastOwnerException if {@code member} is the only active OWNER
   */
  public void requireAnOwnerAfterRemoval(Membership member) {
    requireAnotherOwner(member);
  }

  private void requireAnotherOwner(Membership member) {
    Objects.requireNonNull(member, "member");
    if (!member.isActiveOwner()) {
      return;
    }
    // The member is an active OWNER: some active OWNER other than it must remain. Counting the
    // others, not the size of the set, keeps the answer right even if the caller passed a set
    // that does not contain the member.
    boolean anotherOwner =
        activeOwners.stream().anyMatch(owner -> !owner.equals(member.identityId()));
    if (!anotherOwner) {
      throw new LastOwnerException();
    }
  }
}
