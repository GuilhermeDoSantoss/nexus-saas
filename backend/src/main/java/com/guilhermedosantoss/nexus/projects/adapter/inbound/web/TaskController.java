package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetTaskUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListTasksUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ProjectNotFoundException;
import com.guilhermedosantoss.nexus.projects.application.usecase.TaskAssigneeNotParticipantException;
import com.guilhermedosantoss.nexus.projects.application.usecase.TaskNotFoundException;
import com.guilhermedosantoss.nexus.projects.application.usecase.UpdateTaskUseCase;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.VersionPrecondition;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.InvalidIdentityIdException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Thin controller of {@link TaskAPI}: converts the route and the body, delegates, translates.
 * Authorization, locks and audit are the use cases'. The {@code ETag} is the task's version alone:
 * the representation is the same for every member allowed to read it. Route identifiers that are
 * not canonical UUIDs v4 name nothing: a project answers {@code 404 project.not_found}, a task
 * {@code 404 task.not_found}, an assignee {@code 422 task.assignee_not_participant}.
 */
@RestController
class TaskController implements TaskAPI {

  private final CreateTaskUseCase create;
  private final ListTasksUseCase list;
  private final GetTaskUseCase get;
  private final UpdateTaskUseCase update;

  TaskController(
      CreateTaskUseCase create,
      ListTasksUseCase list,
      GetTaskUseCase get,
      UpdateTaskUseCase update) {
    this.create = Objects.requireNonNull(create, "create");
    this.list = Objects.requireNonNull(list, "list");
    this.get = Objects.requireNonNull(get, "get");
    this.update = Objects.requireNonNull(update, "update");
  }

  @Override
  public ResponseEntity<TaskResponse> create(
      TenantAccess access, String projectId, CreateTaskRequest request) {
    ProjectId project = project(projectId);
    TaskDetails created =
        create.execute(
            new CreateTaskCommand(
                access,
                project,
                request.title(),
                request.description(),
                Optional.ofNullable(request.assigneeId()).map(TaskController::assignee),
                Optional.ofNullable(request.dueDate()).map(TaskController::dueDate)));
    URI location =
        URI.create(
            TASK_PATH
                .replace("{tenantId}", access.context().tenantId().toString())
                .replace("{projectId}", project.toString())
                .replace("{taskId}", created.id().toString()));
    return ResponseEntity.created(location)
        .eTag(VersionPrecondition.entityTag(created.version()))
        .body(TaskResponse.of(created));
  }

  @Override
  public TaskPageResponse list(
      TenantAccess access,
      String projectId,
      String status,
      String assigneeId,
      int limit,
      String cursor) {
    TenantId tenantId = access.context().tenantId();
    ProjectId project = project(projectId);
    TaskFilter filter =
        new TaskFilter(
            Optional.ofNullable(status).map(TaskController::status),
            Optional.ofNullable(assigneeId).map(TaskController::filterAssignee));
    Optional<TaskCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(TaskCursorCodec.decode(cursor, tenantId, project, filter));
    return TaskPageResponse.of(
        list.execute(new ListTasksQuery(access, project, filter, new PageRequest<>(after, limit))),
        tenantId,
        project,
        filter);
  }

  @Override
  public ResponseEntity<TaskResponse> get(TenantAccess access, String projectId, String taskId) {
    TaskDetails task =
        get.execute(
            new GetTaskQuery(
                access,
                project(projectId),
                TaskId.parse(taskId).orElseThrow(TaskNotFoundException::new)));
    return ResponseEntity.ok()
        .eTag(VersionPrecondition.entityTag(task.version()))
        .body(TaskResponse.of(task));
  }

  @Override
  public ResponseEntity<TaskResponse> update(
      TenantAccess access,
      String projectId,
      String taskId,
      String ifMatch,
      UpdateTaskRequest request) {
    TaskDetails task =
        update.execute(
            new UpdateTaskCommand(
                access,
                project(projectId),
                TaskId.parse(taskId).orElseThrow(TaskNotFoundException::new),
                text(request.title()),
                text(request.description()),
                Optional.ofNullable(request.status()).map(TaskController::requestedStatus),
                text(request.assigneeId()).map(TaskController::assignee),
                text(request.dueDate()).map(TaskController::dueDate),
                VersionPrecondition.condition(ifMatch)));
    return ResponseEntity.ok()
        .eTag(VersionPrecondition.entityTag(task.version()))
        .body(TaskResponse.of(task));
  }

  // Absent stays "keep"; null and text become a requested value (null allowed).
  private static FieldChange<String> text(JsonNode node) {
    if (node == null) {
      return FieldChange.keep();
    }
    return FieldChange.to(node.isNull() ? null : node.stringValue());
  }

  // A status sent as null or as anything but an exact state name is refused.
  private static TaskStatus requestedStatus(JsonNode node) {
    if (node.isNull()) {
      throw new InvalidTaskStatusException();
    }
    return Arrays.stream(TaskStatus.values())
        .filter(candidate -> candidate.name().equals(node.stringValue()))
        .findFirst()
        .orElseThrow(InvalidTaskStatusException::new);
  }

  private static ProjectId project(String projectId) {
    return ProjectId.parse(projectId).orElseThrow(ProjectNotFoundException::new);
  }

  private static IdentityId assignee(String text) {
    try {
      return IdentityId.parse(text);
    } catch (InvalidIdentityIdException notAnIdentity) {
      throw new TaskAssigneeNotParticipantException();
    }
  }

  private static IdentityId filterAssignee(String text) {
    try {
      return IdentityId.parse(text);
    } catch (InvalidIdentityIdException notAnIdentity) {
      throw new InvalidTaskFilterException();
    }
  }

  // Only the exact names of the state machine; no case folding, no partial match.
  private static TaskStatus status(String text) {
    return Arrays.stream(TaskStatus.values())
        .filter(candidate -> candidate.name().equals(text))
        .findFirst()
        .orElseThrow(InvalidTaskFilterException::new);
  }

  // ISO-8601 calendar date only (YYYY-MM-DD), GOV-13.
  private static LocalDate dueDate(String text) {
    try {
      return LocalDate.parse(text);
    } catch (DateTimeException notADate) {
      throw new InvalidTaskDueDateException();
    }
  }
}
