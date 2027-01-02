package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Se um membro pode conceder um papel por convite, perguntado à matriz de permissões com a mesma
 * permissão e os mesmos fatos da criação de um convite ({@code INVITATION_CREATE}, o papel do
 * convite). É uma regra só para os três momentos em que ela importa: criar um convite (por {@link
 * PermissionGuard#require}), aceitá-lo ({@code ACC-04}, ADR-017) e revogar os que quem emitiu não
 * pode mais conceder ({@code GOV-33}).
 *
 * <p>Nenhuma hierarquia de papéis, ordem do enum ou comparação é usada aqui: "um ADMIN pode
 * conceder MEMBER?" é uma célula da matriz, então uma mudança futura dela muda os três momentos
 * juntos.
 */
final class InvitationAuthority {

  private final PermissionGuard guard;

  InvitationAuthority(PermissionGuard guard) {
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  /**
   * Um membro só concede {@code role} enquanto está ativo e enquanto a matriz permite isso ao papel
   * dele.
   */
  boolean mayGrant(Membership issuer, MembershipRole role) {
    return issuer.grantsAccess() && roleMayGrant(issuer.role(), role);
  }

  /** Todos os papéis que o membro pode conceder agora; vazio para uma membership revogada. */
  Set<MembershipRole> grantableBy(Membership issuer) {
    return issuer.grantsAccess()
        ? grantableByRole(issuer.role())
        : EnumSet.noneOf(MembershipRole.class);
  }

  /** Todos os papéis que um membro ativo com o papel {@code holder} pode conceder. */
  Set<MembershipRole> grantableByRole(MembershipRole holder) {
    Set<MembershipRole> grantable = EnumSet.noneOf(MembershipRole.class);
    for (MembershipRole role : MembershipRole.values()) {
      if (roleMayGrant(holder, role)) {
        grantable.add(role);
      }
    }
    return grantable;
  }

  private boolean roleMayGrant(MembershipRole holder, MembershipRole role) {
    return guard.decideForRole(
            MemberRoles.toTenantRole(holder),
            Permission.INVITATION_CREATE,
            ResourceFacts.invitation(MemberRoles.toTenantRole(role)))
        == AuthorizationDecision.ALLOWED;
  }
}
