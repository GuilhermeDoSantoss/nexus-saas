package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import java.util.Objects;

/**
 * Uma tarefa de um projeto, pedida por uma integração ({@code API-07}).
 *
 * @param access a organização resolvida para o service principal; nunca montada com entrada do
 *     cliente
 * @param projectId o projeto que a rota nomeia
 * @param taskId a tarefa que a rota nomeia
 */
public record IntegrationTaskQuery(IntegrationAccess access, ProjectId projectId, TaskId taskId) {

  public IntegrationTaskQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(taskId, "taskId");
  }
}
