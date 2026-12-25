package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries.VisibleProject;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Who may read a project's tasks (TSK-02): whoever reads the project (FR-TSK-02, matrix 3.4, {@code
 * TASK_READ}): OWNER and ADMIN in every project, MANAGER, MEMBER and VIEWER in the projects they
 * take part in. A project the caller may not read answers {@code 404 project.not_found}, the same
 * as reading the project itself, so a task route confirms nothing about a hidden project. Must run
 * inside the read transaction that then reads the tasks.
 */
final class TaskReading {

  private final PermissionGuard guard;
  private final ProjectQueries projects;

  TaskReading(PermissionGuard guard, ProjectQueries projects) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.projects = Objects.requireNonNull(projects, "projects");
  }

  void requireReadable(TenantAccess access, ProjectId projectId) {
    VisibleProject found =
        projects
            .find(access.context().tenantId(), projectId, access.context().identityId())
            .orElseThrow(ProjectNotFoundException::new);
    if (!guard
        .decide(access, Permission.TASK_READ, ResourceFacts.task(found.readerAssigned(), false))
        .allowed()) {
      throw new ProjectNotFoundException();
    }
  }
}
