package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * Os filtros opcionais da lista de tarefas de um projeto (TSK-02): uma situação, um responsável, ou
 * os dois. Filtros vazios listam todas as tarefas do projeto.
 *
 * @param status só as tarefas nesta situação
 * @param assignee só as tarefas deste responsável
 */
public record TaskFilter(Optional<TaskStatus> status, Optional<IdentityId> assignee) {

  public TaskFilter {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(assignee, "assignee");
  }

  /** Filtro nenhum: todas as tarefas do projeto. */
  public static TaskFilter none() {
    return new TaskFilter(Optional.empty(), Optional.empty());
  }
}
