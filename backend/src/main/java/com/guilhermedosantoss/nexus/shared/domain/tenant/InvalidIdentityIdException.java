package com.guilhermedosantoss.nexus.shared.domain.tenant;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * An identity identifier supplied from outside is not a UUID version 4.
 *
 * <p>Published because a route that names a member ({@code ACC-02}) carries one: the caller must be
 * told that the request can never succeed as written. Like {@link InvalidTenantIdException}, the
 * detail is constant and never repeats the rejected value, which is attacker-controlled input.
 */
public final class InvalidIdentityIdException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("identity.invalid_identifier");

  /** Only {@link IdentityId} decides that an identifier is invalid. */
  InvalidIdentityIdException() {
    super(CODE, ErrorCategory.INVALID_INPUT, "The identity identifier must be a UUID version 4.");
  }
}
