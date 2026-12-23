package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A change was asked of an organization that is not active ({@code ORG-03}, {@code GOV-15}).
 *
 * <p>Normally unreachable through HTTP: the tenant resolver already refuses a suspended
 * organization with {@code 403 tenant.suspended} before any use case runs. It exists so the
 * aggregate keeps the rule on its own, whoever calls it, and answers with a conflict if a
 * suspension is ever committed between the resolution and the change.
 */
public final class OrganizationNotActiveException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.not_active");

  /** Only {@link Organization} decides this. */
  OrganizationNotActiveException() {
    super(CODE, ErrorCategory.CONFLICT, "The organization is suspended and cannot be changed.");
  }
}
