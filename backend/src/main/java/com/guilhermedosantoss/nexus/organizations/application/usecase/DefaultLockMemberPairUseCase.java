package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipLock;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * O {@link LockMemberPairUseCase} padrão: só uma membership ativa dá um papel, com a conversão que
 * a administração de membros usa.
 */
public final class DefaultLockMemberPairUseCase implements LockMemberPairUseCase {

  private final MembershipLock memberships;

  public DefaultLockMemberPairUseCase(MembershipLock memberships) {
    this.memberships = Objects.requireNonNull(memberships, "memberships");
  }

  @Override
  public LockedMemberPair execute(MemberPairQuery query) {
    Objects.requireNonNull(query, "query");
    IdentityId caller = query.context().identityId();
    // Set.copyOf, e não Set.of: quem chama pode agir sobre si mesmo, e o par é então uma identidade
    // só.
    List<Membership> locked =
        memberships.lockAllAgainstChange(
            query.context().tenantId(), Set.copyOf(List.of(caller, query.other())));
    return new LockedMemberPair(roleOf(locked, caller), roleOf(locked, query.other()));
  }

  private static Optional<TenantRole> roleOf(List<Membership> locked, IdentityId identity) {
    return locked.stream()
        .filter(membership -> membership.identityId().equals(identity))
        .filter(Membership::grantsAccess)
        .findFirst()
        .map(membership -> MemberRoles.toTenantRole(membership.role()));
  }
}
