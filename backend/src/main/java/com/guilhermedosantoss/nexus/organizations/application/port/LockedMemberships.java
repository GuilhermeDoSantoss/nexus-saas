package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.OwnerContinuity;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The memberships a member administration change depends on, locked by the current transaction
 * ({@code ACC-02}). Every value is the committed state at the moment the lock was obtained, and
 * stays true until the transaction ends.
 *
 * @param actor the acting member's membership, if any; absent or revoked means the actor lost
 *     access to the organization while the request was on its way
 * @param target the membership acted upon, if any
 * @param activeOwners the identities holding an active OWNER membership
 */
public record LockedMemberships(
    Optional<Membership> actor, Optional<Membership> target, Set<IdentityId> activeOwners) {

  /** Rejects an incomplete result and freezes the set. */
  public LockedMemberships {
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(target, "target");
    activeOwners = Set.copyOf(Objects.requireNonNull(activeOwners, "activeOwners"));
  }

  /** The last-OWNER rule over the locked OWNERs. */
  public OwnerContinuity ownerContinuity() {
    return OwnerContinuity.of(activeOwners);
  }
}
