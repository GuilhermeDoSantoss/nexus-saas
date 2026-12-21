package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The slug chosen for a new organization is already held by another organization.
 *
 * <p>Part of the {@link OrganizationRepository} contract: only the store can know it, because
 * uniqueness is enforced by a unique constraint and never checked beforehand.
 *
 * <p>Disclosure, accepted on purpose: answering "taken" tells the caller that some organization
 * holds this slug, and nothing else (not which one, not its name). Every system with globally
 * unique handles discloses this much. Systematic probing is a rate limiting concern ({@code
 * SEC-02}); the detail never echoes the slug, so the answer is the same for every taken value.
 */
public final class OrganizationSlugUnavailableException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.slug_unavailable");

  public OrganizationSlugUnavailableException(Throwable cause) {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization slug is already in use. Choose another one.",
        cause);
  }
}
