package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * A request to assign a member to a project or to remove the assignment (PRJ-05): {@code PUT} or
 * {@code DELETE} on {@code .../projects/{projectId}/members/{identityId}}.
 *
 * @param access the caller's resolved access; never built from client input
 * @param projectId the project named by the route
 * @param member the identity named by the route
 */
public record ProjectMemberCommand(TenantAccess access, ProjectId projectId, IdentityId member) {

  public ProjectMemberCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(member, "member");
  }
}
