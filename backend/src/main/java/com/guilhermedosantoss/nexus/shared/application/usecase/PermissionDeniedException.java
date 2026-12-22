package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The member's role in this organization does not allow the action ({@code ACC-01}).
 *
 * <p>Only members ever receive it: without an active membership the tenant access resolver already
 * answered {@code 404}. The detail is constant: it names neither the action, nor the member's role,
 * nor anybody else's. The denial is logged by the edge with its code and the route pattern, which
 * identifies the action without any identifier of a person or an organization.
 */
public final class PermissionDeniedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Published in the error catalogue. */
  public static final ErrorCode CODE = ErrorCode.of("authorization.permission_denied");

  public PermissionDeniedException() {
    super(
        CODE,
        ErrorCategory.ACCESS_DENIED,
        "Your role in this organization does not allow this operation.");
  }
}
