package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * An organization name supplied from outside is empty after normalization, too long, or contains
 * characters that are never part of a name.
 *
 * <p>The detail is constant: it states the rule and never repeats the rejected value, which is
 * customer input and may carry anything.
 */
public final class InvalidOrganizationNameException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_name");

  /** Only {@link OrganizationName} decides this. */
  InvalidOrganizationNameException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The organization name must have 1 to 150 characters, without control or text direction characters.");
  }
}
