package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um filtro da lista de tarefas não é uma situação de tarefa nem um identificador canônico de
 * membro (TSK-02). O detalhe é constante; o valor recusado nunca é repetido.
 */
final class InvalidTaskFilterException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_filter");

  InvalidTaskFilterException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The task filters must name a task status or a member identifier.");
  }
}
