package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A identidade indicada como responsável não participa do projeto com uma membership ativa
 * (FR-TSK-03): não é participante, foi revogada, é desconhecida ou está malformada. É respondida
 * como {@code 422}; o detalhe é constante.
 */
public final class TaskAssigneeNotParticipantException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.assignee_not_participant");

  public TaskAssigneeNotParticipantException() {
    super(
        CODE,
        ErrorCategory.RULE_VIOLATION,
        "The assignee must be an active member who takes part in the project.");
  }
}
