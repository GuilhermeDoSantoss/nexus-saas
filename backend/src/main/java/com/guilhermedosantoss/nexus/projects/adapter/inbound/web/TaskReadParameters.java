package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.application.usecase.ProjectNotFoundException;
import com.guilhermedosantoss.nexus.projects.application.usecase.TaskNotFoundException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.InvalidIdentityIdException;
import java.util.Arrays;
import java.util.Optional;

/**
 * How the read routes of projects and tasks turn path variables and filters into values, shared by
 * the browser API and the integration API ({@code API-07}) so both refuse the same inputs with the
 * same codes: a malformed project or task identifier answers as absent ({@code 404}), never as a
 * bad request that would tell a malformed identifier from a hidden one; a filter outside the exact
 * state names or not a canonical identity answers {@code 400 task.invalid_filter}.
 */
final class TaskReadParameters {

  private TaskReadParameters() {}

  static ProjectId project(String projectId) {
    return ProjectId.parse(projectId).orElseThrow(ProjectNotFoundException::new);
  }

  static TaskId task(String taskId) {
    return TaskId.parse(taskId).orElseThrow(TaskNotFoundException::new);
  }

  /** The optional filters of a task list; each absent parameter is no filter. */
  static TaskFilter filter(String status, String assigneeId) {
    return new TaskFilter(
        Optional.ofNullable(status).map(TaskReadParameters::status),
        Optional.ofNullable(assigneeId).map(TaskReadParameters::assignee));
  }

  // Only the exact names of the state machine; no case folding, no partial match.
  private static TaskStatus status(String text) {
    return Arrays.stream(TaskStatus.values())
        .filter(candidate -> candidate.name().equals(text))
        .findFirst()
        .orElseThrow(InvalidTaskFilterException::new);
  }

  private static IdentityId assignee(String text) {
    try {
      return IdentityId.parse(text);
    } catch (InvalidIdentityIdException notAnIdentity) {
      throw new InvalidTaskFilterException();
    }
  }
}
