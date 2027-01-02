package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipLock;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O lock do par (PRJ-05): as duas identidades numa chamada só, só memberships ativas produzem um
 * papel, e quem age sobre si mesmo é uma identidade, e não uma duplicata. O lock em SQL está
 * provado no PostgreSQL pelos testes de participantes do projeto.
 */
class DefaultLockMemberPairUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final IdentityId OTHER = new IdentityId(UUID.randomUUID());

  private final List<Set<IdentityId>> requested = new ArrayList<>();
  private List<Membership> stored = List.of();

  private final MembershipLock lock =
      new MembershipLock() {
        @Override
        public Optional<Membership> lockAgainstChange(TenantId tenantId, IdentityId identityId) {
          throw new AssertionError("The pair is locked in one statement");
        }

        @Override
        public List<Membership> lockAllAgainstChange(
            TenantId tenantId, Set<IdentityId> identityIds) {
          requested.add(identityIds);
          return stored;
        }
      };

  @Test
  void bothRolesComeFromOneLockAndARevokedMembershipHasNone() {
    Membership revoked = Membership.grant(TENANT, OTHER, MembershipRole.MANAGER);
    revoked.revoke();
    stored = List.of(Membership.grant(TENANT, CALLER, MembershipRole.ADMIN), revoked);

    LockedMemberPair pair = execute(OTHER);

    assertThat(requested).containsExactly(Set.of(CALLER, OTHER));
    assertThat(pair.caller()).contains(TenantRole.ADMIN);
    assertThat(pair.other()).isEmpty();
  }

  @Test
  void aCallerActingOnItselfIsOneIdentity() {
    stored = List.of(Membership.grant(TENANT, CALLER, MembershipRole.MANAGER));

    LockedMemberPair pair = execute(CALLER);

    assertThat(requested).containsExactly(Set.of(CALLER));
    assertThat(pair.caller()).contains(TenantRole.MANAGER);
    assertThat(pair.other()).contains(TenantRole.MANAGER);
  }

  private LockedMemberPair execute(IdentityId other) {
    return new DefaultLockMemberPairUseCase(lock)
        .execute(new MemberPairQuery(new TenantContext(TENANT, CALLER), other));
  }
}
