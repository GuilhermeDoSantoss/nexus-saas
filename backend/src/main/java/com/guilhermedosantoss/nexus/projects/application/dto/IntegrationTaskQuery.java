package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import java.util.Objects;

/**
 * One task of a project, asked by an integration ({@code API-07}).
 *
 * @param access the organization resolved for the service principal; never built from client input
 * @param projectId the project named by the route
 * @param taskId the task named by the route
 */
public record IntegrationTaskQuery(IntegrationAccess access, ProjectId projectId, TaskId taskId) {

  public IntegrationTaskQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(taskId, "taskId");
  }
}
