package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A situação enviada numa mudança de tarefa não é um dos cinco estados da GOV-05, escrito
 * exatamente (TSK-03). O detalhe é constante; o valor recusado nunca é repetido.
 */
final class InvalidTaskStatusException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_status");

  InvalidTaskStatusException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The status must be TODO, IN_PROGRESS, BLOCKED, DONE or CANCELED.");
  }
}
