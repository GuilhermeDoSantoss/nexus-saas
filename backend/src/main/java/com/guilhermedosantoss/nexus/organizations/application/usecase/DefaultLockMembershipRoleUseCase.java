package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipLock;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link LockMembershipRoleUseCase}: a revoked membership, or none, is empty; an active one
 * is its role. The mapping of roles is the one member administration uses.
 */
public final class DefaultLockMembershipRoleUseCase implements LockMembershipRoleUseCase {

  private final MembershipLock memberships;

  public DefaultLockMembershipRoleUseCase(MembershipLock memberships) {
    this.memberships = Objects.requireNonNull(memberships, "memberships");
  }

  @Override
  public Optional<TenantRole> execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    return memberships
        .lockAgainstChange(context.tenantId(), context.identityId())
        .filter(Membership::grantsAccess)
        .map(membership -> MemberRoles.toTenantRole(membership.role()));
  }
}
