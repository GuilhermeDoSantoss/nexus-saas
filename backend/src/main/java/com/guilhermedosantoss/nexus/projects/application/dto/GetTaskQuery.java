package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * One task of a project (TSK-02): {@code GET .../projects/{projectId}/tasks/{taskId}}.
 *
 * @param access the caller's resolved access
 * @param projectId the project named by the route; the task must belong to it
 * @param taskId the task named by the route
 */
public record GetTaskQuery(TenantAccess access, ProjectId projectId, TaskId taskId) {

  public GetTaskQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(taskId, "taskId");
  }
}
