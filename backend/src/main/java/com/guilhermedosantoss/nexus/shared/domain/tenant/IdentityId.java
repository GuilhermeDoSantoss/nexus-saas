package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Objects;
import java.util.UUID;

/**
 * Internal identifier of whoever acts: a person or a service principal registered in the platform.
 *
 * <p>It is not the {@code sub} claim of a token. The pair issuer and subject identifies a principal
 * at the identity provider; this value identifies the corresponding row owned by the platform and
 * is what memberships, audit entries and ownership checks refer to.
 *
 * <p>Unlike {@link TenantId}, this value is never read from client input: it is produced by the
 * platform when it resolves the authenticated principal. An invalid value is therefore a
 * programming error and is reported as such. A route that one day accepts an identity identifier
 * must turn its parsing failure into a published error before building this type.
 *
 * @param value the identifier, always a UUID version 4
 */
public record IdentityId(UUID value) {

  /**
   * Validates the identifier.
   *
   * @throws NullPointerException if {@code value} is null
   * @throws IllegalArgumentException if {@code value} is not a UUID version 4
   */
  public IdentityId {
    Objects.requireNonNull(value, "value");
    if (!UuidV4.isVersion4(value)) {
      throw new IllegalArgumentException("An identity identifier must be a UUID version 4");
    }
  }

  /** Canonical lowercase text, the form written to logs and audit entries. */
  @Override
  public String toString() {
    return value.toString();
  }
}
