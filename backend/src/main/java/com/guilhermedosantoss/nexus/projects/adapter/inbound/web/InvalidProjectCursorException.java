package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O {@code cursor} da lista de projetos, da lista de participantes ou do histórico de um projeto
 * não serve a esta organização e a esta lista (PRJ-02, PRJ-05, PRJ-06, FR-API-04): malformado, sem
 * uma posição válida, de outra lista ou emitido para outra organização ou outro projeto. O detalhe
 * é constante, e o valor recusado nunca é repetido na resposta.
 */
final class InvalidProjectCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("project.invalid_cursor");

  InvalidProjectCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
