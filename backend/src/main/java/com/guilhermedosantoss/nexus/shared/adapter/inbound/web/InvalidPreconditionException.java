package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 400 request.invalid_precondition}: {@code If-Match} is not one entity tag ({@code
 * API-04}). Either the value breaks the entity-tag syntax of RFC 9110, or it is a list, a form this
 * API does not accept because each change names exactly one version. Nothing was written, and the
 * value is not echoed.
 */
public final class InvalidPreconditionException extends NexusException {

  private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("request.invalid_precondition");

  InvalidPreconditionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "If-Match must be exactly one entity tag, as received in ETag.");
  }
}
