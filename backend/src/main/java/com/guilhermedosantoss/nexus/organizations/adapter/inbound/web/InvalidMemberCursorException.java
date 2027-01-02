package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O {@code cursor} de uma lista de membros não é um que a API emitiu ({@code ACC-02}). O detalhe é
 * constante; o valor recusado nunca é repetido.
 */
final class InvalidMemberCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("organization.invalid_member_cursor");

  InvalidMemberCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor is not valid; use the nextCursor of the previous page.");
  }
}
