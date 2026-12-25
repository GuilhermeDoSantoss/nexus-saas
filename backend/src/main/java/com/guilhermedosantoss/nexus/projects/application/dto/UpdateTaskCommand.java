package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * A partial change of one task (TSK-03). Each field is kept unless sent; the organization, project,
 * identifier, creator, version and dates are never taken from the client.
 *
 * @param access the caller's resolved access; never built from client input
 * @param projectId the project named by the route
 * @param taskId the task named by the route
 * @param title the new title, or keep; sending it as {@code null} is invalid
 * @param description the new description, or keep; {@code null} or blank removes it
 * @param status the status to move to, if sent
 * @param assignee the new assignee, or keep; {@code null} removes the assignee
 * @param dueDate the new due date, or keep; {@code null} removes it (GOV-13)
 * @param condition what the {@code If-Match} header accepts, evaluated after the authorization
 */
public record UpdateTaskCommand(
    TenantAccess access,
    ProjectId projectId,
    TaskId taskId,
    FieldChange<String> title,
    FieldChange<String> description,
    Optional<TaskStatus> status,
    FieldChange<IdentityId> assignee,
    FieldChange<LocalDate> dueDate,
    VersionCondition condition) {

  public UpdateTaskCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(taskId, "taskId");
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignee, "assignee");
    Objects.requireNonNull(dueDate, "dueDate");
    Objects.requireNonNull(condition, "condition");
  }

  /** Whether the title, the description or the due date was sent. */
  public boolean changesDetails() {
    return title.requested() || description.requested() || dueDate.requested();
  }
}
