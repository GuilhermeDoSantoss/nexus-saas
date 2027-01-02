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
 * Quais convites uma mudança de autoridade revoga ({@code GOV-33}), decidido pela matriz de
 * permissões de produção: o que quem emitiu ainda pode conceder é perguntado célula por célula,
 * nunca deduzido de uma ordem de papéis.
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

  /** Um ADMIN que vira MEMBER não pode conceder nada: todo convite pendente dele é revogado. */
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
   * Um OWNER que vira ADMIN mantém todo convite que um ADMIN pode conceder: só vão os de OWNER (a
   * matriz deixa um ADMIN conceder qualquer papel, menos OWNER).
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

  /** Um ADMIN que vira OWNER pode conceder tudo: nada é lido e nada é revogado. */
  @Test
  void aPromotionThatKeepsEveryRoleGrantableTouchesNothing() {
    Membership issuer = member(MembershipRole.ADMIN);
    issuer.changeRole(MembershipRole.OWNER);

    assertThat(revocation.afterAuthorityChange(administrator, issuer)).isEmpty();
    assertThat(invitations.revocations()).isEmpty();
    assertThat(audits).isEmpty();
  }

  /**
   * Uma mudança entre papéis que não concedem nada (de MEMBER para VIEWER) não pode tornar nenhum
   * convite impossível de conceder: nada é lido.
   */
  @Test
  void aChangeBetweenRolesThatGrantNothingReadsNothing() {
    Membership issuer = member(MembershipRole.MEMBER);
    issuer.changeRole(MembershipRole.VIEWER);

    assertThat(revocation.afterRoleChange(administrator, issuer, MembershipRole.MEMBER)).isEmpty();
    assertThat(invitations.revocations()).isEmpty();
  }

  /** Pela entrada da mudança de papel, um rebaixamento que perde papéis ainda revoga. */
  @Test
  void aDemotionThroughTheRoleChangeEntryPointStillRevokes() {
    Membership issuer = member(MembershipRole.OWNER);
    issuer.changeRole(MembershipRole.ADMIN);

    revocation.afterRoleChange(administrator, issuer, MembershipRole.OWNER);

    assertThat(invitations.revocations()).hasSize(1);
  }

  /**
   * Um membro removido não concede nada, seja qual for o papel que a membership revogada ainda
   * leve.
   */
  @Test
  void aRemovedMemberKeepsNoInvitation() {
    Membership issuer = member(MembershipRole.OWNER);
    issuer.revoke();

    revocation.afterAuthorityChange(administrator, issuer);

    assertThat(invitations.revocations().getFirst().stillGrantable()).isEmpty();
  }

  /**
   * Cada convite de fato revogado é um evento do lote, atribuído ao administrador que fez a
   * mudança, na ordem em que o repositório os devolveu.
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

  /** Quando nenhum convite mudou, nada vai para a auditoria. */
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
