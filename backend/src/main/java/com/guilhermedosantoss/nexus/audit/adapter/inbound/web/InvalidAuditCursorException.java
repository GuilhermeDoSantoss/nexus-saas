package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O cursor não é um que esta API emitiu para a trilha desta organização e estes filtros:
 * malformado, editado ou de outra lista (AUD-03, FR-API-04). O detalhe é constante; o valor nunca é
 * repetido.
 */
final class InvalidAuditCursorException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("audit.invalid_cursor");

  InvalidAuditCursorException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The cursor was not issued for this audit trail and these filters.");
  }
}
