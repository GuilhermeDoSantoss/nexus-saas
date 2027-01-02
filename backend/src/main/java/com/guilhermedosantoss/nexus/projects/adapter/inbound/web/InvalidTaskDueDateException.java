package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O prazo de uma tarefa não é uma data do calendário no formato ISO-8601 ({@code YYYY-MM-DD},
 * GOV-13). O detalhe é constante; o valor recusado nunca é repetido.
 */
final class InvalidTaskDueDateException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_due_date");

  InvalidTaskDueDateException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The due date must be a calendar date in the form YYYY-MM-DD.");
  }
}
