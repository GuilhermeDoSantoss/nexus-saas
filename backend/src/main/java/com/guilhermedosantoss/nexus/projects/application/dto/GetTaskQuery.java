package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Uma tarefa de um projeto (TSK-02): {@code GET .../projects/{projectId}/tasks/{taskId}}.
 *
 * @param access o acesso já resolvido de quem chama
 * @param projectId o projeto que a rota nomeia; a tarefa tem de ser dele
 * @param taskId a tarefa que a rota nomeia
 */
public record GetTaskQuery(TenantAccess access, ProjectId projectId, TaskId taskId) {

  public GetTaskQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(taskId, "taskId");
  }
}
