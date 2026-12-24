package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Asks for the administrative member list of the organization the access was resolved for.
 *
 * @param access the caller's resolved access; the organization is its tenant, never a parameter
 * @param status which memberships: active ones, or the revoked history
 * @param page which page
 */
public record ListMembersQuery(
    TenantAccess access, MembershipStatus status, PageRequest<IdentityId> page) {

  /** Rejects an incomplete query. */
  public ListMembersQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(page, "page");
  }
}
