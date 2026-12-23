package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Gives a member of the organization another role.
 *
 * @param access the caller's resolved access; the organization is its tenant, never a parameter
 * @param member the person whose role changes
 * @param role the role requested
 */
public record ChangeMemberRoleCommand(TenantAccess access, IdentityId member, MembershipRole role) {

  /** Rejects an incomplete command. */
  public ChangeMemberRoleCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(member, "member");
    Objects.requireNonNull(role, "role");
  }
}
