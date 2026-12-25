package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A page of a project's tasks (TSK-02).
 *
 * @param access the caller's resolved access
 * @param projectId the project named by the route
 * @param filter the optional status and assignee filters
 * @param page the position after which to continue
 */
public record ListTasksQuery(
    TenantAccess access, ProjectId projectId, TaskFilter filter, PageRequest<TaskCursor> page) {

  public ListTasksQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(filter, "filter");
    Objects.requireNonNull(page, "page");
  }
}
