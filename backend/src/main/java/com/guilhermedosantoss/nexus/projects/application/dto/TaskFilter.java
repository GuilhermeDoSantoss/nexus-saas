package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * The optional filters of a project's task list (TSK-02): one status, one assignee, or both. Empty
 * filters list every task of the project.
 *
 * @param status only tasks in this status
 * @param assignee only tasks assigned to this participant
 */
public record TaskFilter(Optional<TaskStatus> status, Optional<IdentityId> assignee) {

  public TaskFilter {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignee, "assignee");
  }

  /** No filter: every task of the project. */
  public static TaskFilter none() {
    return new TaskFilter(Optional.empty(), Optional.empty());
  }
}
