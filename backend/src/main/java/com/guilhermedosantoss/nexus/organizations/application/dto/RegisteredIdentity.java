package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Result of registering an identity.
 *
 * @param identityId the platform's identifier of the principal; the same for every call with the
 *     same issuer and subject, whatever the order or the concurrency of those calls
 * @param firstAccess true for exactly one call per identity: the one whose row was inserted. Lets
 *     the caller record the first access (audit, product metric) without reading anything else; it
 *     never changes what the identity may do
 */
public record RegisteredIdentity(IdentityId identityId, boolean firstAccess) {

  public RegisteredIdentity {
    Objects.requireNonNull(identityId, "identityId");
  }
}
