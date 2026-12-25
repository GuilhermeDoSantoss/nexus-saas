package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * A request to create a task in a project (TSK-02): {@code POST .../projects/{projectId}/tasks}.
 *
 * @param access the caller's resolved access; never built from client input
 * @param projectId the project named by the route
 * @param title the title as received; the domain normalizes and validates it
 * @param description the description as received, or {@code null}
 * @param assignee the participant to assign, if any
 * @param dueDate the optional due date (GOV-13)
 */
public record CreateTaskCommand(
    TenantAccess access,
    ProjectId projectId,
    String title,
    String description,
    Optional<IdentityId> assignee,
    Optional<LocalDate> dueDate) {

  public CreateTaskCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(assignee, "assignee");
    Objects.requireNonNull(dueDate, "dueDate");
  }
}
