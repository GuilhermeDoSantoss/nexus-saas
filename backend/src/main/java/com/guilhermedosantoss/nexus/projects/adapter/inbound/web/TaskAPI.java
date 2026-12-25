package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Tasks of a project, browser API ({@code TSK-02}). Session required; the organization comes from
 * the route through the tenant resolver. Common answers: {@code 401} without a session; {@code 403
 * tenant.suspended}; {@code 404 tenant.not_found} without an active membership.
 *
 * <p><b>Create</b>: {@code POST .../projects/{projectId}/tasks} with {@code {"title",
 * "description", "assigneeId", "dueDate"}}, CSRF token required. OWNER, ADMIN and a MANAGER
 * assigned to the project (FR-TSK-01). {@code 201} with {@code Location}, {@code ETag "0"} and the
 * task, born {@code TODO}; {@code 403} for MEMBER and VIEWER; {@code 404 project.not_found} for a
 * project the caller does not read; {@code 409 project.archived}; {@code 400 task.invalid_title},
 * {@code task.invalid_description} or {@code task.invalid_due_date}; {@code 422
 * task.assignee_not_participant} when the assignee is not an active participant of the project.
 *
 * <p><b>List</b>: {@code GET .../projects/{projectId}/tasks?status=&assigneeId=&limit=50&cursor=},
 * newest first, ties by identifier, for whoever reads the project. {@code limit} 1 to 100 (default
 * 50); a filter that is not a status or a canonical identifier {@code 400 task.invalid_filter}; a
 * cursor this API did not issue for this project and these filters {@code 400 task.invalid_cursor}.
 * Archived projects list their tasks.
 *
 * <p><b>Read</b>: {@code GET .../projects/{projectId}/tasks/{taskId}}: the task with {@code ETag}
 * set to its version; {@code 404 task.not_found} for a task of another project or one that does not
 * exist.
 *
 * <p><b>Change</b> (TSK-03): {@code PATCH .../tasks/{taskId}} with {@code If-Match}, CSRF token
 * required, and any of {@code title}, {@code description}, {@code status}, {@code assigneeId},
 * {@code dueDate} ({@link UpdateTaskRequest}). Each part needs its permission: details {@code
 * TASK_UPDATE}, assignee {@code TASK_ASSIGN}, status {@code TASK_UPDATE_PROGRESS}; a responsible
 * MEMBER moves only the status of its own task. {@code 200} with the task and its new {@code ETag},
 * or the task as it was when nothing changes; {@code 403} for a part the caller may not change;
 * {@code 404 project.not_found} or {@code task.not_found}; {@code 409 project.archived} or {@code
 * task.invalid_transition}; {@code 422 task.assignee_not_participant} or {@code
 * task.assignee_not_eligible} (a VIEWER, also when reopening a finished task it holds); {@code 400
 * task.invalid_status}, {@code task.invalid_title}, {@code task.invalid_due_date}; {@code 412
 * task.version_mismatch}; {@code 428 request.precondition_required}.
 *
 * <p>Not exposed on the integration API: no machine-to-machine contract for tasks has been decided
 * (GOV-05 Q7).
 */
public interface TaskAPI {

  String TASKS_PATH = ProjectAPI.PROJECT_PATH + "/tasks";

  String TASK_PATH = TASKS_PATH + "/{taskId}";

  @PostMapping(
      path = TASKS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<TaskResponse> create(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @Valid @RequestBody CreateTaskRequest request);

  @GetMapping(path = TASKS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  TaskPageResponse list(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @RequestParam(name = "status", required = false) String status,
      @RequestParam(name = "assigneeId", required = false) String assigneeId,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);

  @GetMapping(path = TASK_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<TaskResponse> get(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("taskId") String taskId);

  @PatchMapping(
      path = TASK_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<TaskResponse> update(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("taskId") String taskId,
      @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
      @Valid @RequestBody UpdateTaskRequest request);
}
