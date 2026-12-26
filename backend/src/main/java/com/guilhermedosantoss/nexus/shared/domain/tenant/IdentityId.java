package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Objects;
import java.util.UUID;

/**
 * Internal identifier of a person registered in the platform. A service principal has no platform
 * identity (see {@code ServicePrincipal}) and never carries one.
 *
 * <p>It is not the {@code sub} claim of a token. The pair issuer and subject identifies a principal
 * at the identity provider; this value identifies the corresponding row owned by the platform and
 * is what memberships, audit entries and ownership checks refer to.
 *
 * <p>Who acts is never read from client input: it is produced by the platform when it resolves the
 * authenticated principal, so an invalid value given to the constructor is a programming error and
 * is reported as such. A route that names another person, such as the member acted upon in member
 * administration ({@code ACC-02}), reads it with {@link #parse(String)}, which reports a published
 * error instead. Naming a person in a route grants nothing: what the caller may do to that member
 * is decided by the permission matrix, and Row-Level Security limits it to the caller's
 * organization.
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

  /**
   * Reads an identity identifier supplied from outside the system, such as the member segment of a
   * route.
   *
   * <p>Only the canonical 36-character form is accepted, in either letter case, with the same rule
   * as {@link TenantId#parse(String)}. The rejected text is never echoed in the error.
   *
   * @throws InvalidIdentityIdException if {@code text} is null or not a canonical UUID version 4
   */
  public static IdentityId parse(String text) {
    return new IdentityId(UuidV4.parse(text).orElseThrow(InvalidIdentityIdException::new));
  }

  /** Canonical lowercase text, the form written to logs and audit entries. */
  @Override
  public String toString() {
    return value.toString();
  }
}
