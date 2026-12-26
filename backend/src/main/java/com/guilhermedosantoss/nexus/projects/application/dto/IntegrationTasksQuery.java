package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import java.util.Objects;

/**
 * A page of a project's tasks, asked by an integration ({@code API-07}).
 *
 * @param access the organization resolved for the service principal; never built from client input
 * @param projectId the project named by the route
 * @param filter the optional status and assignee filters, as in the browser API
 * @param page the position after which to continue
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
