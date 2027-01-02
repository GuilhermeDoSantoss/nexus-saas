package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Pedido para colocar um membro num projeto ou retirá-lo dele (PRJ-05): {@code PUT} ou {@code
 * DELETE} em {@code .../projects/{projectId}/members/{identityId}}.
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param projectId o projeto que a rota nomeia
 * @param member a identidade que a rota nomeia
 */
public record ProjectMemberCommand(TenantAccess access, ProjectId projectId, IdentityId member) {

  public ProjectMemberCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(member, "member");
  }
}
