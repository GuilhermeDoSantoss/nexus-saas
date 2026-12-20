package com.guilhermedosantoss.nexus.shared.domain.tenant;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A tenant identifier supplied from outside is not a UUID version 4.
 *
 * <p>It is a published failure because the tenant identifier is part of every tenant-scoped route:
 * the caller must be told that the request can never succeed as written. The detail is constant on
 * purpose. It does not repeat the rejected value and does not say whether any tenant exists, so the
 * answer is the same for every malformed input.
 */
public final class InvalidTenantIdException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.invalid_identifier");

  /** Only {@link TenantId} decides that an identifier is invalid. */
  InvalidTenantIdException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The tenant identifier must be a UUID version 4.");
  }
}
