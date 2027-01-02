package com.guilhermedosantoss.nexus.organizations.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Os invariantes do aggregate de membership ({@code ORG-06}). */
class MembershipTest {

  private static final TenantId ORGANIZATION = new TenantId(UUID.randomUUID());
  private static final IdentityId PERSON = new IdentityId(UUID.randomUUID());

  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void aNewMembershipIsActiveWithTheGrantedRole(MembershipRole role) {
    Membership membership = Membership.grant(ORGANIZATION, PERSON, role);

    assertThat(membership.tenantId()).isEqualTo(ORGANIZATION);
    assertThat(membership.identityId()).isEqualTo(PERSON);
    assertThat(membership.role()).isEqualTo(role);
    assertThat(membership.status()).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(membership.grantsAccess()).isTrue();
  }

  @Test
  void theFiveRolesAndTwoStatesAreExactlyTheBlueprintOnes() {
    assertThat(MembershipRole.values())
        .extracting(Enum::name)
        .containsExactly("OWNER", "ADMIN", "MANAGER", "MEMBER", "VIEWER");
    assertThat(MembershipStatus.values())
        .extracting(Enum::name)
        .containsExactly("ACTIVE", "REVOKED");
  }

  /** Uma membership revogada mantém o papel como histórico, mas não concede nada. */
  @Test
  void aRevokedMembershipGrantsNothing() {
    Membership membership = Membership.grant(ORGANIZATION, PERSON, MembershipRole.OWNER);

    membership.revoke();

    assertThat(membership.status()).isEqualTo(MembershipStatus.REVOKED);
    assertThat(membership.grantsAccess()).isFalse();
    assertThat(membership.role()).isEqualTo(MembershipRole.OWNER);
  }

  /** Repetir uma revogação é visível, nunca uma operação calada sem efeito. */
  @Test
  void revokingTwiceIsAConflict() {
    Membership revoked =
        Membership.restore(ORGANIZATION, PERSON, MembershipRole.MEMBER, MembershipStatus.REVOKED);

    assertThatThrownBy(revoked::revoke)
        .isInstanceOfSatisfying(
            MembershipAlreadyRevokedException.class,
            failure -> {
              assertThat(failure.category()).isEqualTo(ErrorCategory.CONFLICT);
              assertThat(failure.code().value())
                  .isEqualTo("organization.membership_already_revoked");
            });
    assertThat(revoked.status()).isEqualTo(MembershipStatus.REVOKED);
  }

  @Test
  void restoreKeepsEveryStoredValue() {
    Membership stored =
        Membership.restore(ORGANIZATION, PERSON, MembershipRole.VIEWER, MembershipStatus.REVOKED);

    assertThat(stored.role()).isEqualTo(MembershipRole.VIEWER);
    assertThat(stored.status()).isEqualTo(MembershipStatus.REVOKED);
    assertThat(stored.grantsAccess()).isFalse();
  }

  @Test
  void everyComponentIsMandatory() {
    assertThatThrownBy(() -> Membership.grant(null, PERSON, MembershipRole.OWNER))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Membership.grant(ORGANIZATION, null, MembershipRole.OWNER))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Membership.grant(ORGANIZATION, PERSON, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Membership.restore(ORGANIZATION, PERSON, MembershipRole.OWNER, null))
        .isInstanceOf(NullPointerException.class);
  }

  /** O aggregate é identificado por (organização, identidade), como a chave primária. */
  @Test
  void equalityIsTheOrganizationAndIdentityPair() {
    Membership owner = Membership.grant(ORGANIZATION, PERSON, MembershipRole.OWNER);
    Membership sameLinkLaterRead =
        Membership.restore(ORGANIZATION, PERSON, MembershipRole.VIEWER, MembershipStatus.REVOKED);
    Membership otherOrganization =
        Membership.grant(new TenantId(UUID.randomUUID()), PERSON, MembershipRole.OWNER);
    Membership otherPerson =
        Membership.grant(ORGANIZATION, new IdentityId(UUID.randomUUID()), MembershipRole.OWNER);

    assertThat(owner).isEqualTo(sameLinkLaterRead).hasSameHashCodeAs(sameLinkLaterRead);
    assertThat(owner).isNotEqualTo(otherOrganization).isNotEqualTo(otherPerson);
  }

  /** Mudanças de papel só valem para memberships ativas e relatam se algo mudou. */
  @Test
  void anActiveMemberChangesRoleAndARepeatChangesNothing() {
    Membership membership = Membership.grant(ORGANIZATION, PERSON, MembershipRole.MEMBER);

    assertThat(membership.changeRole(MembershipRole.ADMIN)).isTrue();
    assertThat(membership.role()).isEqualTo(MembershipRole.ADMIN);
    assertThat(membership.changeRole(MembershipRole.ADMIN)).isFalse();
    assertThat(membership.role()).isEqualTo(MembershipRole.ADMIN);
    assertThat(membership.status()).isEqualTo(MembershipStatus.ACTIVE);
  }

  /** O papel de uma membership revogada é histórico: nunca muda, nem para ele mesmo. */
  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void aRevokedMembershipNeverChangesRole(MembershipRole newRole) {
    Membership membership = Membership.grant(ORGANIZATION, PERSON, MembershipRole.MEMBER);
    membership.revoke();

    assertThatThrownBy(() -> membership.changeRole(newRole))
        .isInstanceOf(MembershipAlreadyRevokedException.class);
    assertThat(membership.role()).isEqualTo(MembershipRole.MEMBER);
  }

  @Test
  void onlyAnActiveOwnerCountsAsAnActiveOwner() {
    Membership owner = Membership.grant(ORGANIZATION, PERSON, MembershipRole.OWNER);
    Membership admin = Membership.grant(ORGANIZATION, PERSON, MembershipRole.ADMIN);

    assertThat(owner.isActiveOwner()).isTrue();
    assertThat(admin.isActiveOwner()).isFalse();
    owner.revoke();
    assertThat(owner.isActiveOwner()).isFalse();
  }

  /** A entrada do cliente só nomeia um papel pelo nome exato da constante. */
  @Test
  void aRoleIsReadFromItsExactNameOnly() {
    for (MembershipRole role : MembershipRole.values()) {
      assertThat(MembershipRole.parse(role.name())).isEqualTo(role);
    }
    for (String invalid :
        new String[] {null, "", "owner", "Owner", " OWNER", "ROOT", "SUPERUSER"}) {
      assertThatThrownBy(() -> MembershipRole.parse(invalid))
          .as(String.valueOf(invalid))
          .isInstanceOf(InvalidMembershipRoleException.class)
          .hasFieldOrPropertyWithValue("code", InvalidMembershipRoleException.CODE);
    }
  }

  /** Um ex-membro volta por um convite novo, com o papel dele ({@code ACC-04}). */
  @Test
  void onlyARevokedMembershipRejoinsAndItTakesTheNewRole() {
    Membership membership =
        Membership.grant(
            TenantId.parse("7a1f6d2e-4b3c-4d5e-8f60-718293a4b5c6"),
            IdentityId.parse("1b2c3d4e-5f60-4718-9a2b-3c4d5e6f7a8b"),
            MembershipRole.ADMIN);

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> membership.rejoin(MembershipRole.VIEWER))
        .isInstanceOf(IllegalStateException.class);
    membership.revoke();
    membership.rejoin(MembershipRole.VIEWER);

    org.assertj.core.api.Assertions.assertThat(membership.role()).isEqualTo(MembershipRole.VIEWER);
    org.assertj.core.api.Assertions.assertThat(membership.grantsAccess()).isTrue();
  }
}
