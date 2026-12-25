package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * A task of a project (TSK-01, GOV-05, GOV-13). Immutable: every change returns a new task, or
 * nothing when the change would leave the task as it is, so a caller never writes, versions or
 * audits a change that changes nothing.
 *
 * <p><b>Invariants kept here.</b> A task belongs to one organization and one project for life and
 * remembers who created it. It is born {@link TaskStatus#TODO}. Its status only moves along the
 * transitions of {@link TaskStatus}; any other move is refused with {@link
 * InvalidTaskTransitionException}, whatever the role. The due date is an optional calendar date
 * with no time, no time zone and no reminder (GOV-13).
 *
 * <p><b>Invariants kept elsewhere, on purpose.</b> Who may change what (the permission matrix,
 * including that a responsible MEMBER changes the status only), that an archived project's tasks
 * stay read-only, and that an assignee takes part in the project: the domain cannot see roles, the
 * project's status or assignments. The use cases decide the first two; the database refuses an
 * assignee who is not a participant of the project (constraint {@code tasks_assignee_fkey} on
 * {@code project_members}).
 */
public final class Task {

  private final TenantId tenantId;
  private final TaskId id;
  private final ProjectId projectId;
  private final TaskTitle title;
  private final TaskDescription description;
  private final TaskStatus status;
  private final IdentityId assignee;
  private final LocalDate dueDate;
  private final IdentityId createdBy;

  private Task(
      TenantId tenantId,
      TaskId id,
      ProjectId projectId,
      TaskTitle title,
      TaskDescription description,
      TaskStatus status,
      IdentityId assignee,
      LocalDate dueDate,
      IdentityId createdBy) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.projectId = Objects.requireNonNull(projectId, "projectId");
    this.title = Objects.requireNonNull(title, "title");
    this.description = description;
    this.status = Objects.requireNonNull(status, "status");
    this.assignee = assignee;
    this.dueDate = dueDate;
    this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
  }

  /** A new task, {@link TaskStatus#TODO}, with a fresh identifier. */
  public static Task create(
      TenantId tenantId,
      ProjectId projectId,
      TaskTitle title,
      Optional<TaskDescription> description,
      Optional<IdentityId> assignee,
      Optional<LocalDate> dueDate,
      IdentityId createdBy) {
    return new Task(
        tenantId,
        TaskId.generate(),
        projectId,
        title,
        description.orElse(null),
        TaskStatus.TODO,
        assignee.orElse(null),
        dueDate.orElse(null),
        createdBy);
  }

  /**
   * A task as stored; the store already holds the invariants, the constructor checks them again.
   */
  public static Task stored(
      TenantId tenantId,
      TaskId id,
      ProjectId projectId,
      TaskTitle title,
      Optional<TaskDescription> description,
      TaskStatus status,
      Optional<IdentityId> assignee,
      Optional<LocalDate> dueDate,
      IdentityId createdBy) {
    return new Task(
        tenantId,
        id,
        projectId,
        title,
        description.orElse(null),
        status,
        assignee.orElse(null),
        dueDate.orElse(null),
        createdBy);
  }

  /**
   * The task moved to {@code next}, or empty when it already is in that status (no transition).
   *
   * @throws InvalidTaskTransitionException if the state machine does not allow the move
   */
  public Optional<Task> transitionTo(TaskStatus next) {
    Objects.requireNonNull(next, "next");
    if (next == status) {
      return Optional.empty();
    }
    if (!status.allowsTransitionTo(next)) {
      throw new InvalidTaskTransitionException();
    }
    return Optional.of(
        new Task(tenantId, id, projectId, title, description, next, assignee, dueDate, createdBy));
  }

  /**
   * The task with new details, or empty when they are the ones it has. The status and the assignee
   * do not change here.
   */
  public Optional<Task> revise(
      TaskTitle newTitle,
      Optional<TaskDescription> newDescription,
      Optional<LocalDate> newDueDate) {
    Objects.requireNonNull(newTitle, "newTitle");
    Objects.requireNonNull(newDescription, "newDescription");
    Objects.requireNonNull(newDueDate, "newDueDate");
    if (title.equals(newTitle)
        && description().equals(newDescription)
        && dueDate().equals(newDueDate)) {
      return Optional.empty();
    }
    return Optional.of(
        new Task(
            tenantId,
            id,
            projectId,
            newTitle,
            newDescription.orElse(null),
            status,
            assignee,
            newDueDate.orElse(null),
            createdBy));
  }

  /** The task assigned to {@code member}, or empty when it already is. */
  public Optional<Task> assignTo(IdentityId member) {
    Objects.requireNonNull(member, "member");
    if (member.equals(assignee)) {
      return Optional.empty();
    }
    return Optional.of(
        new Task(tenantId, id, projectId, title, description, status, member, dueDate, createdBy));
  }

  /** The task without an assignee, or empty when it has none. */
  public Optional<Task> unassign() {
    if (assignee == null) {
      return Optional.empty();
    }
    return Optional.of(
        new Task(tenantId, id, projectId, title, description, status, null, dueDate, createdBy));
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public TaskId id() {
    return id;
  }

  public ProjectId projectId() {
    return projectId;
  }

  public TaskTitle title() {
    return title;
  }

  public Optional<TaskDescription> description() {
    return Optional.ofNullable(description);
  }

  public TaskStatus status() {
    return status;
  }

  public Optional<IdentityId> assignee() {
    return Optional.ofNullable(assignee);
  }

  public Optional<LocalDate> dueDate() {
    return Optional.ofNullable(dueDate);
  }

  public IdentityId createdBy() {
    return createdBy;
  }
}
