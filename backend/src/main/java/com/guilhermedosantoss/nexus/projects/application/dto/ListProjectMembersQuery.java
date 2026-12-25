package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * A page of the members assigned to one project, in identity order (PRJ-05).
 *
 * @param access the caller's resolved access
 * @param projectId the project named by the route
 * @param page the position after which to continue: the last identity shown
 */
public record ListProjectMembersQuery(
    TenantAccess access, ProjectId projectId, PageRequest<IdentityId> page) {

  public ListProjectMembersQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(page, "page");
  }
}
