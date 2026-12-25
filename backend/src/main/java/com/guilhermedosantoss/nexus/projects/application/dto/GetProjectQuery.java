package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A request to read one project of the caller's organization (PRJ-02).
 *
 * @param access the caller's resolved access; never built from client input
 * @param projectId the project named by the route
 */
public record GetProjectQuery(TenantAccess access, ProjectId projectId) {

  public GetProjectQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
  }
}
