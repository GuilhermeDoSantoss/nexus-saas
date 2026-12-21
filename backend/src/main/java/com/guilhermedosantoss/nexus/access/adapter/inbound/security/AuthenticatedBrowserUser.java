package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.io.Serial;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * The principal of a browser session: the validated OpenID Connect user plus the platform identity
 * it was registered as on login ({@code IAM-02}, {@code IAM-04}).
 *
 * <p>Exists so that a session can only be established with an identity: an instance is created
 * after {@code RegisterIdentityUseCase} returned, never before, and nothing else in the application
 * builds one. Code that needs "who is signed in" reads {@link #identityId()}, never the token
 * claims.
 *
 * <p>Lives only in the server-side session; it is never serialized into a response. {@link
 * #toString()} is redacted because the framework's version prints every claim of the ID token,
 * including the subject.
 */
public final class AuthenticatedBrowserUser extends DefaultOidcUser {

  @Serial private static final long serialVersionUID = 1L;

  // The raw value, so the principal stays serializable like the framework type it extends.
  private final UUID identityId;
  private final boolean firstAccess;

  AuthenticatedBrowserUser(OidcUser user, IdentityId identityId, boolean firstAccess) {
    super(user.getAuthorities(), user.getIdToken(), user.getUserInfo());
    this.identityId = Objects.requireNonNull(identityId, "identityId").value();
    this.firstAccess = firstAccess;
  }

  /** The platform identity of the signed-in person. */
  public IdentityId identityId() {
    return new IdentityId(identityId);
  }

  /** True when this login registered the identity; false on every later login. */
  public boolean firstAccess() {
    return firstAccess;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof AuthenticatedBrowserUser that
        && super.equals(that)
        && identityId.equals(that.identityId)
        && firstAccess == that.firstAccess;
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), identityId, firstAccess);
  }

  @Override
  public String toString() {
    return "AuthenticatedBrowserUser[identityId=" + identityId + ", claims=<redacted>]";
  }
}
