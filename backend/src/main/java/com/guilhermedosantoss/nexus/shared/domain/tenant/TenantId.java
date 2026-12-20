package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifier of a tenant (an organization), the unit of data isolation of the platform.
 *
 * <p>Every layer passes this type instead of a bare {@code UUID} or {@code String}. A value that
 * reaches a use case, a repository or the database session has therefore already been checked, and
 * a method signature cannot confuse a tenant with any other identifier.
 *
 * <p><strong>Well formed is not authorized.</strong> An instance only proves that the value is a
 * UUID version 4. Whether the caller may act on that tenant is decided by the tenant access
 * resolver (active membership and organization state), never by the existence of this object.
 *
 * @param value the identifier, always a UUID version 4
 */
public record TenantId(UUID value) {

  /**
   * Validates the identifier.
   *
   * @throws NullPointerException if {@code value} is null (a programming error, not client input)
   * @throws InvalidTenantIdException if {@code value} is not a UUID version 4
   */
  public TenantId {
    Objects.requireNonNull(value, "value");
    if (!UuidV4.isVersion4(value)) {
      throw new InvalidTenantIdException();
    }
  }

  /**
   * Reads an identifier supplied from outside the system, typically the tenant segment of a route.
   *
   * <p>Only the canonical 36-character form is accepted, in either letter case. Absent, malformed
   * and wrong-version values fail the same way, and the rejected text is never echoed in the error:
   * it is attacker-controlled input.
   *
   * @throws InvalidTenantIdException if {@code text} is null or not a canonical UUID version 4
   */
  public static TenantId parse(String text) {
    return new TenantId(UuidV4.parse(text).orElseThrow(InvalidTenantIdException::new));
  }

  /** Canonical lowercase text, the form stored in the database session and written to logs. */
  @Override
  public String toString() {
    return value.toString();
  }
}
