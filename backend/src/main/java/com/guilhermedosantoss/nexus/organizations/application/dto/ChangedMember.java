package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * The member after a role change, as committed.
 *
 * @param identityId the person
 * @param role the role now held
 * @param changed {@code false} when the member already had that role and nothing was written
 */
public record ChangedMember(IdentityId identityId, MembershipRole role, boolean changed) {

  /** Rejects an incomplete result. */
  public ChangedMember {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(role, "role");
  }
}
