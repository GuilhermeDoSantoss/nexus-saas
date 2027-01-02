package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Uma página dos participantes de um projeto, na ordem da identidade (PRJ-05).
 *
 * @param access o acesso já resolvido de quem chama
 * @param projectId o projeto que a rota nomeia
 * @param page a posição depois da qual continuar: a última identidade mostrada
 */
public record ListProjectMembersQuery(
    TenantAccess access, ProjectId projectId, PageRequest<IdentityId> page) {

  public ListProjectMembersQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(page, "page");
  }
}
