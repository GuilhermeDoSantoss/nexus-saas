package com.guilhermedosantoss.nexus.organizations.domain.membership;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The last-OWNER rule ({@code ACC-02}, invariant I1) on its own: which single changes would leave
 * an organization with no active OWNER. Concurrency is proved elsewhere, with PostgreSQL; this
 * fixes the decision the lock protects.
 */
class OwnerContinuityTest {

  private static final TenantId ORGANIZATION = new TenantId(UUID.randomUUID());
  private final IdentityId ana = new IdentityId(UUID.randomUUID());
  private final IdentityId bruno = new IdentityId(UUID.randomUUID());

  @ParameterizedTest
  @EnumSource(
      value = MembershipRole.class,
      names = {"ADMIN", "MANAGER", "MEMBER", "VIEWER"})
  void theOnlyOwnerCannotBeDemotedToAnyOtherRole(MembershipRole newRole) {
    Membership onlyOwner = Membership.grant(ORGANIZATION, ana, MembershipRole.OWNER);

    assertThatThrownBy(
            () -> OwnerContinuity.of(Set.of(ana)).requireAnOwnerAfterRoleChange(onlyOwner, newRole))
        .isInstanceOf(LastOwnerException.class)
        .hasFieldOrPropertyWithValue("code", LastOwnerException.CODE);
  }

  @Test
  void theOnlyOwnerCannotBeRemoved() {
    Membership onlyOwner = Membership.grant(ORGANIZATION, ana, MembershipRole.OWNER);

    assertThatThrownBy(() -> OwnerContinuity.of(Set.of(ana)).requireAnOwnerAfterRemoval(onlyOwner))
        .isInstanceOf(LastOwnerException.class);
  }

  @Test
  void withTwoOwnersEitherOneMayLeaveOrBeDemoted() {
    OwnerContinuity rule = OwnerContinuity.of(Set.of(ana, bruno));
    Membership owner = Membership.grant(ORGANIZATION, ana, MembershipRole.OWNER);

    assertThatCode(() -> rule.requireAnOwnerAfterRemoval(owner)).doesNotThrowAnyException();
    assertThatCode(() -> rule.requireAnOwnerAfterRoleChange(owner, MembershipRole.MEMBER))
        .doesNotThrowAnyException();
  }

  /** Keeping the OWNER role is not a demotion, even for the only OWNER. */
  @Test
  void theOnlyOwnerMayKeepTheOwnerRole() {
    Membership onlyOwner = Membership.grant(ORGANIZATION, ana, MembershipRole.OWNER);

    assertThatCode(() ->
            OwnerContinuity.of(Set.of(ana))
                .requireAnOwnerAfterRoleChange(onlyOwner, MembershipRole.OWNER))
        .doesNotThrowAnyException();
  }

  /** Changes that cannot reduce the OWNERs always pass, even with a single OWNER. */
  @Test
  void changesToMembersThatAreNotActiveOwnersAlwaysPass() {
    OwnerContinuity rule = OwnerContinuity.of(Set.of(ana));
    Membership admin = Membership.grant(ORGANIZATION, bruno, MembershipRole.ADMIN);
    Membership revokedOwner =
        Membership.restore(ORGANIZATION, bruno, MembershipRole.OWNER, MembershipStatus.REVOKED);

    assertThatCode(() -> rule.requireAnOwnerAfterRoleChange(admin, MembershipRole.OWNER))
        .doesNotThrowAnyException();
    assertThatCode(() -> rule.requireAnOwnerAfterRoleChange(admin, MembershipRole.VIEWER))
        .doesNotThrowAnyException();
    assertThatCode(() -> rule.requireAnOwnerAfterRemoval(admin)).doesNotThrowAnyException();
    assertThatCode(() -> rule.requireAnOwnerAfterRemoval(revokedOwner)).doesNotThrowAnyException();
  }

  /**
   * The rule counts the OWNERs other than the member, not the size of the set: a set that, by a
   * defect, misses the member itself must not let the last OWNER leave.
   */
  @Test
  void aSetWithoutTheMemberStillCountsOnlyTheOthers() {
    Membership owner = Membership.grant(ORGANIZATION, ana, MembershipRole.OWNER);

    assertThatThrownBy(() -> OwnerContinuity.of(Set.of()).requireAnOwnerAfterRemoval(owner))
        .isInstanceOf(LastOwnerException.class);
    assertThatCode(() -> OwnerContinuity.of(Set.of(bruno)).requireAnOwnerAfterRemoval(owner))
        .doesNotThrowAnyException();
  }
}
