package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 400 request.invalid_precondition} ({@code API-04}): {@code If-Match} is not valid HTTP.
 * The value is neither {@code *} nor a list of entity tags as RFC 9110 defines them (section
 * 13.1.1, 8.8.3), for example an unquoted value, an unbalanced quote, or {@code *} inside a list,
 * which section 13.1.1 calls syntactically invalid; or the list holds more elements than the web
 * adapter's limit, the "reasonable number" section 5.6.1.2 lets a recipient set against abuse.
 * Nothing was written, and the value is not echoed.
 *
 * <p>Thrown when the use case evaluates the precondition, not when the header is read: a request
 * that would be refused anyway, for example by the permission matrix, gets that refusal instead
 * (RFC 9110 section 13.2.1).
 */
public final class InvalidPreconditionException extends NexusException {

  private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("request.invalid_precondition");

  public InvalidPreconditionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "If-Match must be one or more entity tags as received in ETag, separated by commas.");
  }
}
