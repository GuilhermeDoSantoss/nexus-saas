package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Objects;

/**
 * A request to archive one project (PRJ-04): {@code DELETE} on the project, which never deletes it.
 *
 * @param access the caller's resolved access; never built from client input
 * @param projectId the project named by the route
 * @param condition what the {@code If-Match} header accepts, evaluated after the authorization
 */
public record ArchiveProjectCommand(
    TenantAccess access, ProjectId projectId, VersionCondition condition) {

  public ArchiveProjectCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(condition, "condition");
  }
}
