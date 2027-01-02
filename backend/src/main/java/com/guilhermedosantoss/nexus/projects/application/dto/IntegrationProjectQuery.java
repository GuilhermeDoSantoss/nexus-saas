package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import java.util.Objects;

/**
 * Um projeto da organização, pedido por uma integração ({@code API-07}).
 *
 * @param access a organização resolvida para o service principal; nunca montada com entrada do
 *     cliente
 * @param projectId o projeto que a rota nomeia
 */
public record IntegrationProjectQuery(IntegrationAccess access, ProjectId projectId) {

  public IntegrationProjectQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
  }
}
