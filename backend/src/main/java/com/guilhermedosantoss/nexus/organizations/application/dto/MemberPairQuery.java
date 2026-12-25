package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * The caller of {@code context} and one other identity of the same organization, whose memberships
 * are to be locked together (PRJ-05).
 *
 * @param context the caller's organization and identity
 * @param other the identity the caller acts on; may be the caller itself
 */
public record MemberPairQuery(TenantContext context, IdentityId other) {

  public MemberPairQuery {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(other, "other");
  }
}
