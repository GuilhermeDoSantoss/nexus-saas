package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Pede a visão de colaboração da organização para a qual o acesso foi resolvido.
 *
 * @param access o acesso já resolvido de quem chama; a organização é a dele, nunca um parâmetro
 * @param page qual página
 */
public record ListCollaboratorsQuery(TenantAccess access, PageRequest<IdentityId> page) {

  /** Recusa uma consulta incompleta. */
  public ListCollaboratorsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}
