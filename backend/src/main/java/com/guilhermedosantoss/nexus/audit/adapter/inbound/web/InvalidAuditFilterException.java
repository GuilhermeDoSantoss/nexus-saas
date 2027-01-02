package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um filtro da consulta à trilha não está numa das formas fechadas que ela grava, ou o período não
 * é de instantes ISO-8601 com o fim depois do início (AUD-03). O detalhe é constante; o valor
 * recusado nunca é repetido.
 */
final class InvalidAuditFilterException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  static final ErrorCode CODE = ErrorCode.of("audit.invalid_filter");

  InvalidAuditFilterException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The audit filters must be an action, a resource type, a resource identifier or an ISO-8601 period whose end follows its start.");
  }
}
