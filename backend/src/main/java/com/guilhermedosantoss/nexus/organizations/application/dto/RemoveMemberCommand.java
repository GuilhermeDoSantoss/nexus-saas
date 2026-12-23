package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Removes a member from the organization: the membership is revoked and kept as history.
 *
 * @param access the caller's resolved access; the organization is its tenant, never a parameter
 * @param member the person removed
 */
public record RemoveMemberCommand(TenantAccess access, IdentityId member) {

  /** Rejects an incomplete command. */
  public RemoveMemberCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(member, "member");
  }
}
