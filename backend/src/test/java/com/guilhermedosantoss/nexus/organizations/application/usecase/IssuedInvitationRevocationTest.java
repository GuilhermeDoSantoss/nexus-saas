package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Which invitations a change of authority revokes ({@code GOV-33}), decided by the production
 * permission matrix: what the issuer may still grant is asked cell by cell, never derived from an
 * order of roles.
 */
class IssuedInvitationRevocationTest {

  private final TenantId tenant = new TenantId(UUID.randomUUID());
  private final TenantContext administrator =
      new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  private final RecordingInvitationRepository invitations = new RecordingInvitationRepository();
  private final List<AuditRecords> audits = new ArrayList<>();
  private final IssuedInvitationRevocation revocation =
      new IssuedInvitationRevocation(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          invitations,
          audits::add,
          Clock.systemUTC());

  /** An ADMIN made MEMBER may grant nothing: every pending invitation of theirs is revoked. */
  @Test
  void anAdminDemotedToMemberKeepsNoInvitation() {
    Membership issuer = member(MembershipRole.ADMIN);
    issuer.changeRole(MembershipRole.MEMBER);

    revocation.afterAuthorityChange(administrator, issuer);

    assertThat(invitations.revocations())
        .containsExactly(
            new RecordingInvitationRepository.Revocation(
                tenant, issuer.identityId(), EnumSet.noneOf(MembershipRole.class)));
  }

  /**
   * An OWNER made ADMIN keeps every invitation an ADMIN may grant: only OWNER invitations go (the
   * matrix lets an ADMIN grant every role but OWNER).
   */
  @Test
  void anOwnerDemotedToAdminLosesOnlyOwnerInvitations() {
    Membership issuer = member(MembershipRole.OWNER);
    issuer.changeRole(MembershipRole.ADMIN);

    revocation.afterAuthorityChange(administrator, issuer);

    assertThat(invitations.revocations().getFirst().stillGrantable())
        .containsExactlyInAnyOrder(
            MembershipRole.ADMIN,
            MembershipRole.MANAGER,
            MembershipRole.MEMBER,
            MembershipRole.VIEWER);
  }

  /** An ADMIN made OWNER may grant everything: nothing is read and nothing is revoked. */
  @Test
  void aPromotionThatKeepsEveryRoleGrantableTouchesNothing() {
    Membership issuer = member(MembershipRole.ADMIN);
    issuer.changeRole(MembershipRole.OWNER);

    assertThat(revocation.afterAuthorityChange(administrator, issuer)).isEmpty();
    assertThat(invitations.revocations()).isEmpty();
    assertThat(audits).isEmpty();
  }

  /**
   * A change between roles that grant nothing (MEMBER to VIEWER) cannot make any invitation
   * ungrantable: nothing is read.
   */
  @Test
  void aChangeBetweenRolesThatGrantNothingReadsNothing() {
    Membership issuer = member(MembershipRole.MEMBER);
    issuer.changeRole(MembershipRole.VIEWER);

    assertThat(revocation.afterRoleChange(administrator, issuer, MembershipRole.MEMBER)).isEmpty();
    assertThat(invitations.revocations()).isEmpty();
  }

  /** Through the role-change entry point, a demotion that loses roles still revokes. */
  @Test
  void aDemotionThroughTheRoleChangeEntryPointStillRevokes() {
    Membership issuer = member(MembershipRole.OWNER);
    issuer.changeRole(MembershipRole.ADMIN);

    revocation.afterRoleChange(administrator, issuer, MembershipRole.OWNER);

    assertThat(invitations.revocations()).hasSize(1);
  }

  /** A removed member grants nothing, whatever role the revoked membership still carries. */
  @Test
  void aRemovedMemberKeepsNoInvitation() {
    Membership issuer = member(MembershipRole.OWNER);
    issuer.revoke();

    revocation.afterAuthorityChange(administrator, issuer);

    assertThat(invitations.revocations().getFirst().stillGrantable()).isEmpty();
  }

  /**
   * Each invitation actually revoked is one event of the batch, attributed to the administrator who
   * made the change, in the order the repository returned them.
   */
  @Test
  void eachRevokedInvitationIsAuditedOnceByTheAdministrator() {
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    invitations.answerWith(List.of(first, second));
    Membership issuer = member(MembershipRole.ADMIN);
    issuer.revoke();

    assertThat(revocation.afterAuthorityChange(administrator, issuer))
        .containsExactly(first, second);
    assertThat(audits)
        .containsExactly(
            new AuditRecords(
                administrator,
                AuditAction.INVITATION_REVOKED_ON_AUTHORITY_LOSS,
                List.of(first.toString(), second.toString())));
  }

  /** When no invitation changed, nothing is audited. */
  @Test
  void nothingRevokedMeansNothingAudited() {
    Membership issuer = member(MembershipRole.ADMIN);
    issuer.revoke();

    revocation.afterAuthorityChange(administrator, issuer);

    assertThat(invitations.revocations()).hasSize(1);
    assertThat(audits).isEmpty();
  }

  private Membership member(MembershipRole role) {
    return Membership.grant(tenant, new IdentityId(UUID.randomUUID()), role);
  }
}
