package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A status change was asked for an organization that is already in the target state.
 *
 * <p>The detail is constant: it states the rule and never repeats the rejected value, which is
 * customer input and may carry anything.
 */
public final class InvalidOrganizationStatusTransitionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_status_transition");

  /** Only {@link Organization} decides this. */
  InvalidOrganizationStatusTransitionException() {
    super(CODE, ErrorCategory.CONFLICT, "The organization is already in the requested state.");
  }
}
