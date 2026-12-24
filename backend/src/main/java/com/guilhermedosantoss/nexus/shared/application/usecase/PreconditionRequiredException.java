package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 428 request.precondition_required} ({@code API-04}, RFC 6585 section 3): a change that
 * must name the version it was based on arrived without one. Nothing was written. Thrown by {@link
 * VersionCondition} when the use case evaluates the precondition, after its normal checks.
 *
 * <p>Two cases share the code, each with a detail that says how to resubmit, as RFC 6585 asks:
 * {@code If-Match} absent, and {@code If-Match: *}. The wildcard is valid HTTP and true for any
 * existing resource (RFC 9110 section 13.1.1), so it is a precondition, but not the one this API
 * requires: it cannot tell the server that the client worked on the current copy, which is the
 * purpose RFC 6585 gives to requiring conditional requests. Refusing it is a Nexus rule, not a
 * syntax error, hence {@code 428} and not {@code 400}; and it is not a failed condition, hence not
 * {@code 412}. The detail never repeats the value sent.
 */
public final class PreconditionRequiredException extends NexusException {

  private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("request.precondition_required");

  private PreconditionRequiredException(String detail) {
    super(CODE, ErrorCategory.PRECONDITION_REQUIRED, detail);
  }

  /** {@code If-Match} was not sent. */
  public static PreconditionRequiredException missing() {
    return new PreconditionRequiredException(
        "Send If-Match with the ETag of the version you read.");
  }

  /** {@code If-Match: *} was sent: it names no version. */
  public static PreconditionRequiredException wildcard() {
    return new PreconditionRequiredException(
        "If-Match: * names no version and is not accepted here."
            + " Send If-Match with the ETag of the version you read.");
  }
}
