package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Dá outro papel a um membro da organização.
 *
 * @param access o acesso já resolvido de quem chama; a organização é a dele, nunca um parâmetro
 * @param member a pessoa cujo papel muda
 * @param role o papel pedido
 */
public record ChangeMemberRoleCommand(TenantAccess access, IdentityId member, MembershipRole role) {

  /** Recusa um comando incompleto. */
  public ChangeMemberRoleCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(member, "member");
    Objects.requireNonNull(role, "role");
  }
}
