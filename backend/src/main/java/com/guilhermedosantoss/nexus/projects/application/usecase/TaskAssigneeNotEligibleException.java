package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O responsável indicado participa do projeto, mas o papel dele não pode ser responsável por
 * tarefas (TSK-03, {@code TASK_HOLD_ASSIGNMENT}): é um VIEWER. É recusado ao atribuir uma tarefa e
 * ao reabrir uma tarefa concluída cujo responsável virou VIEWER nesse meio-tempo; quem chama
 * escolhe outro responsável, ou nenhum, na mesma requisição. É respondida como {@code 422}; o
 * detalhe é constante.
 */
public final class TaskAssigneeNotEligibleException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.assignee_not_eligible");

  public TaskAssigneeNotEligibleException() {
    super(
        CODE,
        ErrorCategory.RULE_VIOLATION,
        "The assignee's role cannot hold tasks; choose another assignee or none.");
  }
}
