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
 * Como as rotas de leitura de projetos e tarefas transformam variáveis de caminho e filtros em
 * valores, comum à API do navegador e à de integração ({@code API-07}), para as duas recusarem as
 * mesmas entradas com os mesmos códigos: um identificador malformado de projeto ou tarefa responde
 * como ausente ({@code 404}), nunca como uma requisição inválida, que distinguiria um identificador
 * malformado de um escondido; um filtro que não é o nome exato de um estado nem uma identidade
 * canônica responde {@code 400 task.invalid_filter}.
 */
final class TaskReadParameters {

  private TaskReadParameters() {}

  static ProjectId project(String projectId) {
    return ProjectId.parse(projectId).orElseThrow(ProjectNotFoundException::new);
  }

  static TaskId task(String taskId) {
    return TaskId.parse(taskId).orElseThrow(TaskNotFoundException::new);
  }

  /** Os filtros opcionais de uma lista de tarefas; cada parâmetro ausente é filtro nenhum. */
  static TaskFilter filter(String status, String assigneeId) {
    return new TaskFilter(
        Optional.ofNullable(status).map(TaskReadParameters::status),
        Optional.ofNullable(assigneeId).map(TaskReadParameters::assignee));
  }

  // Só os nomes exatos da máquina de estados; sem ignorar maiúsculas e sem correspondência parcial.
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
