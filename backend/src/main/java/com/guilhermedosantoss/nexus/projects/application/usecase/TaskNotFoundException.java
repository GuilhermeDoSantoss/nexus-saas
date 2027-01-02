package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Nenhuma tarefa de um projeto que quem chama pode ler tem este identificador no projeto da rota:
 * ela não existe ou é de outro projeto ou organização. É uma resposta só para todos os casos, então
 * a rota não confirma nada; é respondida como {@code 404}. Um projeto escondido de quem chama nunca
 * chega até aqui: responde {@code ProjectNotFoundException} antes de qualquer tarefa ser procurada.
 */
public final class TaskNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.not_found");

  public TaskNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The task was not found.");
  }
}
