package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Objects;

/**
 * A request to revise the name and the description of one project (PRJ-03). Nothing else of a
 * project is editable here: its organization, identifier, creator, status, version, dates and the
 * plan's quota are never taken from the client.
 *
 * @param access the caller's resolved access; never built from client input
 * @param projectId the project named by the route
 * @param name the new name, or keep; sending it as {@code null} is invalid
 * @param description the new description, or keep; {@code null} or blank removes it
 * @param condition what the {@code If-Match} header accepts, evaluated after the authorization
 */
public record UpdateProjectCommand(
    TenantAccess access,
    ProjectId projectId,
    FieldChange<String> name,
    FieldChange<String> description,
    VersionCondition condition) {

  public UpdateProjectCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(condition, "condition");
  }
}
