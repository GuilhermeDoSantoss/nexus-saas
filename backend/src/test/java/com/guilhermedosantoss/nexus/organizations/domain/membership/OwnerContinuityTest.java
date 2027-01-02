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
 * A regra do último OWNER ({@code ACC-02}, invariante I1) sozinha: quais mudanças isoladas
 * deixariam uma organização sem nenhum OWNER ativo. A concorrência está provada em outro lugar, no
 * PostgreSQL; aqui se fixa a decisão que o lock protege.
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

  /** Manter o papel OWNER não é um rebaixamento, nem para o único OWNER. */
  @Test
  void theOnlyOwnerMayKeepTheOwnerRole() {
    Membership onlyOwner = Membership.grant(ORGANIZATION, ana, MembershipRole.OWNER);

    assertThatCode(() ->
            OwnerContinuity.of(Set.of(ana))
                .requireAnOwnerAfterRoleChange(onlyOwner, MembershipRole.OWNER))
        .doesNotThrowAnyException();
  }

  /** Mudanças que não podem reduzir os OWNERs sempre passam, mesmo com um OWNER só. */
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
   * A regra conta os OWNERs além do membro, e não o tamanho do conjunto: um conjunto em que, por um
   * defeito, falte o próprio membro não pode deixar o último OWNER sair.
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
