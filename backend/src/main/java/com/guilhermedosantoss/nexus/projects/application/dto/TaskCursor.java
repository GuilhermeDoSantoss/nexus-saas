package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import java.time.Instant;
import java.util.Objects;

/**
 * A posição numa lista de tarefas (TSK-02): a data de criação e o identificador da última tarefa
 * mostrada. A lista vai da mais recente à mais antiga, com desempate pelo identificador, então o
 * par é único e estável.
 *
 * @param createdAt a data de criação da última tarefa mostrada
 * @param id o identificador dela
 */
public record TaskCursor(Instant createdAt, TaskId id) {

  public TaskCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
