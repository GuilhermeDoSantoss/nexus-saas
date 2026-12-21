package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * An organization slug supplied from outside does not follow the slug format.
 *
 * <p>The detail is constant: it states the rule and never repeats the rejected value, which is
 * customer input and may carry anything.
 */
public final class InvalidOrganizationSlugException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_slug");

  /** Only {@link OrganizationSlug} decides this. */
  InvalidOrganizationSlugException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The organization slug must have 3 to 63 lowercase letters, digits or single hyphens, starting and ending with a letter or digit.");
  }
}
