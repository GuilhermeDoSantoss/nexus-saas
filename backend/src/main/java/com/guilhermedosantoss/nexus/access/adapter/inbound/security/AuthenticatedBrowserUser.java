package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.io.Serial;
import java.util.Objects;
import java.util.Optional;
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
 * <p>The display name is kept next to the identity for the same reason: it is the cleaned value the
 * platform recorded at this sign-in ({@code GOV-27}), so the session shows the person the name
 * colleagues see, and nothing reads the raw {@code name} claim again. It is text for display and
 * never takes part in a decision.
 *
 * <p>Lives only in the server-side session; it is never serialized into a response. {@link
 * #toString()} is redacted because the framework's version prints every claim of the ID token,
 * including the subject.
 */
public final class AuthenticatedBrowserUser extends DefaultOidcUser {

  // Changed with the serialized form (the display name was added). Sessions live in memory and do
  // not survive a restart, so no session written with the previous form is ever read.
  @Serial private static final long serialVersionUID = 2L;

  // The raw value, so the principal stays serializable like the framework type it extends.
  private final UUID identityId;
  private final boolean firstAccess;
  // Null when the provider sent no usable name; a plain String because Optional is not
  // serializable.
  private final String displayName;

  AuthenticatedBrowserUser(
      OidcUser user, IdentityId identityId, boolean firstAccess, Optional<String> displayName) {
    super(user.getAuthorities(), user.getIdToken(), user.getUserInfo());
    this.identityId = Objects.requireNonNull(identityId, "identityId").value();
    this.firstAccess = firstAccess;
    this.displayName = Objects.requireNonNull(displayName, "displayName").orElse(null);
  }

  /** The platform identity of the signed-in person. */
  public IdentityId identityId() {
    return new IdentityId(identityId);
  }

  /** True when this login registered the identity; false on every later login. */
  public boolean firstAccess() {
    return firstAccess;
  }

  /**
   * The name recorded for the person at this sign-in, already cleaned; empty when there is none.
   * Fixed for the life of the session: a name changed at the provider appears at the next sign-in.
   */
  public Optional<String> displayName() {
    return Optional.ofNullable(displayName);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof AuthenticatedBrowserUser that
        && super.equals(that)
        && identityId.equals(that.identityId)
        && firstAccess == that.firstAccess
        && Objects.equals(displayName, that.displayName);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), identityId, firstAccess, displayName);
  }

  @Override
  public String toString() {
    return "AuthenticatedBrowserUser[identityId=" + identityId + ", claims=<redacted>]";
  }
}
