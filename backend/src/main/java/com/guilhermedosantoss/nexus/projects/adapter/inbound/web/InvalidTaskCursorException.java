package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O {@code cursor} de uma lista de tarefas não é um que a API emitiu para este projeto e estes
 * filtros (TSK-02, FR-API-04): malformado, alterado, ou de outra lista, projeto, filtro ou
 * organização. O detalhe é constante; o valor recusado nunca é repetido.
 */
final class InvalidTaskCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("task.invalid_cursor");

  InvalidTaskCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
