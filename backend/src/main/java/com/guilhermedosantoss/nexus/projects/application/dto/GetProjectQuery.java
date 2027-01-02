package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Pedido para ler um projeto da organização de quem chama (PRJ-02).
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param projectId o projeto que a rota nomeia
 */
public record GetProjectQuery(TenantAccess access, ProjectId projectId) {

  public GetProjectQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
  }
}
