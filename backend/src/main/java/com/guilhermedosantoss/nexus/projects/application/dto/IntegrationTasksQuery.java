package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import java.util.Objects;

/**
 * Uma página das tarefas de um projeto, pedida por uma integração ({@code API-07}).
 *
 * @param access a organização resolvida para o service principal; nunca montada com entrada do
 *     cliente
 * @param projectId o projeto que a rota nomeia
 * @param filter os filtros opcionais de situação e responsável, como na API do navegador
 * @param page a posição depois da qual continuar
 */
public record IntegrationTasksQuery(
    IntegrationAccess access,
    ProjectId projectId,
    TaskFilter filter,
    PageRequest<TaskCursor> page) {

  public IntegrationTasksQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(filter, "filter");
    Objects.requireNonNull(page, "page");
  }
}
