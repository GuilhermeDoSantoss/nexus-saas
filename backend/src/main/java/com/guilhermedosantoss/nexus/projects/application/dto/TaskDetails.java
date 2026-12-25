package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * A task as the API shows it (TSK-02), with the version its {@code ETag} names.
 *
 * @param id the task
 * @param projectId the project it belongs to
 * @param title the title
 * @param description the description, if any
 * @param status the status; its progress (GOV-05)
 * @param assignee the participant responsible for it, if any
 * @param dueDate the due date, if any (GOV-13)
 * @param createdBy who created it
 * @param createdAt when, at the database's time
 * @param updatedAt when it last changed, at the database's time
 * @param version the version a change must name
 */
public record TaskDetails(
    TaskId id,
    ProjectId projectId,
    String title,
    Optional<String> description,
    TaskStatus status,
    Optional<IdentityId> assignee,
    Optional<LocalDate> dueDate,
    IdentityId createdBy,
    Instant createdAt,
    Instant updatedAt,
    long version) {

  public TaskDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignee, "assignee");
    Objects.requireNonNull(dueDate, "dueDate");
    Objects.requireNonNull(createdBy, "createdBy");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
  }
}
