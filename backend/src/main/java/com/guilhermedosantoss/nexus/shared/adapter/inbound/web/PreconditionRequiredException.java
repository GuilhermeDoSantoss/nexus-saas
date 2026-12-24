package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 428 request.precondition_required}: a change that must name the version it was based on
 * arrived without {@code If-Match}, or with {@code If-Match: *}, which names no version ({@code
 * API-04}, RFC 6585). Nothing was written.
 */
public final class PreconditionRequiredException extends NexusException {

  private static final long serialVersionUID = 1L;

  public static final ErrorCode CODE = ErrorCode.of("request.precondition_required");

  PreconditionRequiredException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_REQUIRED,
        "Send If-Match with the ETag of the version you read.");
  }
}
