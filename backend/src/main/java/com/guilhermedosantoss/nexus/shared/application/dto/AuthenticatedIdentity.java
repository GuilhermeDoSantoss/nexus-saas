package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * The person on whose behalf a request runs, as established by authentication.
 *
 * <p>Every value comes from the server side: {@code issuer} and {@code subject} are read from an
 * identity token the application validated (signature, issuer, audience, expiry, nonce) when the
 * session was created, and {@code identityId} is the platform identity registered for that pair at
 * the same moment. None of them is ever taken from a header, a query parameter, a body or anything
 * the browser stores. Only inbound adapters that hold an authenticated principal build this value.
 *
 * <p>Holding it proves authentication, not access to any organization: that is decided by the
 * tenant access resolver.
 *
 * <p>{@link #toString()} omits the subject, which identifies a person at the identity provider.
 *
 * @param identityId platform identity registered for this principal
 * @param issuer issuer of the validated identity token
 * @param subject subject of the validated identity token
 */
public record AuthenticatedIdentity(IdentityId identityId, String issuer, String subject) {

  /**
   * Rejects an incomplete principal.
   *
   * @throws NullPointerException if any component is null
   * @throws IllegalArgumentException if the issuer or the subject is blank
   */
  public AuthenticatedIdentity {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    if (issuer.isBlank() || subject.isBlank()) {
      throw new IllegalArgumentException("Issuer and subject of an identity must not be blank");
    }
  }

  @Override
  public String toString() {
    return "AuthenticatedIdentity[identityId=" + identityId + ", issuer=" + issuer + "]";
  }
}
