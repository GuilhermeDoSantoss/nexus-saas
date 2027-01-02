package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Pede a lista administrativa de membros da organização para a qual o acesso foi resolvido.
 *
 * @param access o acesso já resolvido de quem chama; a organização é a dele, nunca um parâmetro
 * @param status quais memberships: as ativas ou o histórico das revogadas
 * @param page qual página
 */
public record ListMembersQuery(
    TenantAccess access, MembershipStatus status, PageRequest<IdentityId> page) {

  /** Recusa uma consulta incompleta. */
  public ListMembersQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(page, "page");
  }
}
