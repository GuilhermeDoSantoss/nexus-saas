package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import java.time.Instant;
import java.util.Objects;

/**
 * The position in a task list (TSK-02): the creation time and identifier of the last task shown.
 * The list is newest first with ties broken by identifier, so the pair is unique and stable.
 *
 * @param createdAt the creation time of the last task shown
 * @param id its identifier
 */
public record TaskCursor(Instant createdAt, TaskId id) {

  public TaskCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
