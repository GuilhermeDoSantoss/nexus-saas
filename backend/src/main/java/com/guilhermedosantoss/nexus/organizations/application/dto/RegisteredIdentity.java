package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of registering an identity.
 *
 * @param identityId the platform's identifier of the principal; the same for every call with the
 *     same issuer and subject, whatever the order or the concurrency of those calls
 * @param firstAccess true for exactly one call per identity: the one whose row was inserted. Lets
 *     the caller record the first access (audit, product metric) without reading anything else; it
 *     never changes what the identity may do
 * @param displayName the name recorded for the person at this sign-in, exactly as colleagues see it
 *     ({@code GOV-27}): the provider's {@code name} claim after cleaning. Empty when the provider
 *     sent nothing usable. For display only: never an identifier, never part of a decision
 */
public record RegisteredIdentity(
    IdentityId identityId, boolean firstAccess, Optional<String> displayName) {

  public RegisteredIdentity {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(displayName, "displayName");
  }

  /**
   * An identity as the registry resolves it: the store answers for the identifier only, and the
   * name of the sign-in is added by the use case once it was recorded.
   */
  public RegisteredIdentity(IdentityId identityId, boolean firstAccess) {
    this(identityId, firstAccess, Optional.empty());
  }

  /**
   * The same identity with the name recorded for this sign-in.
   *
   * @param recordedName the cleaned name that was stored, or empty when its absence was stored
   */
  public RegisteredIdentity named(Optional<String> recordedName) {
    return new RegisteredIdentity(identityId, firstAccess, recordedName);
  }
}
