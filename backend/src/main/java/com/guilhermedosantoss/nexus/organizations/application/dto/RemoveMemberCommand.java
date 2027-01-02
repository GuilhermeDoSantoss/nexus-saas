package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Remove um membro da organização: a membership é revogada e mantida como histórico.
 *
 * @param access o acesso já resolvido de quem chama; a organização é a dele, nunca um parâmetro
 * @param member a pessoa removida
 */
public record RemoveMemberCommand(TenantAccess access, IdentityId member) {

  /** Recusa um comando incompleto. */
  public RemoveMemberCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(member, "member");
  }
}
