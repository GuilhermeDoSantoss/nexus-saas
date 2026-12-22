package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The organization named by the request is not one the identity may act in.
 *
 * <p>Deliberately one answer for several situations: no membership, a revoked membership, an
 * organization that does not exist, and an organization of somebody else. Telling them apart would
 * let any signed-in person probe which organizations exist and who left which. The detail is
 * constant and never repeats the identifier.
 */
public final class TenantNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Published in the error catalogue. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.not_found");

  public TenantNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The organization was not found.");
  }
}
