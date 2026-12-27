package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UntrustedIdentityIssuerException;
import java.util.Objects;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Turns a validated OpenID Connect login into a principal with a platform identity ({@code IAM-02}
 * calling {@code IAM-04}).
 *
 * <p>Runs inside the login callback, after Spring Security exchanged the code (with the PKCE
 * verifier) and validated the ID token: signature, issuer, audience, expiry and nonce. Only then
 * are {@code iss} and {@code sub} trustworthy, and only those two values, read from that token,
 * reach {@link RegisterIdentityUseCase}.
 *
 * <p>Order matters and is the point of this class: the identity is registered <em>before</em> the
 * principal exists. If registration fails, this method throws, the framework does not store any
 * authentication, and the browser keeps no authenticated session. There is no state in which a
 * session is signed in without an identity.
 *
 * <p>Failures:
 *
 * <ul>
 *   <li>issuer not trusted, or values no compliant provider would send: the login is refused as an
 *       authentication failure ({@code invalid_identity});
 *   <li>anything else (database unavailable, defect): propagated unchanged, so the error handling
 *       answers 503 or 500 as for any other request, and still no session is signed in.
 * </ul>
 *
 * <p>What it never does: grant an organization, a membership, a role or a plan. The principal
 * carries no authority beyond being signed in.
 *
 * <p>The {@code name} claim of the same validated token goes along as the display name ({@code
 * GOV-27}): shown to colleagues, never used to decide anything. The principal keeps the name as the
 * use case recorded it, cleaned, and not the claim as received.
 */
public final class IdentityRegisteringOidcUserService
    implements OAuth2UserService<OidcUserRequest, OidcUser> {

  /** Error code of a refused identity; logged by the framework, never shown to the browser. */
  static final String INVALID_IDENTITY = "invalid_identity";

  private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;
  private final RegisterIdentityUseCase registerIdentity;

  /**
   * @param delegate builds the OIDC user from the validated ID token (the framework's service)
   * @param registerIdentity registers or resolves the identity of the principal
   */
  public IdentityRegisteringOidcUserService(
      OAuth2UserService<OidcUserRequest, OidcUser> delegate,
      RegisterIdentityUseCase registerIdentity) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
    this.registerIdentity = Objects.requireNonNull(registerIdentity, "registerIdentity");
  }

  @Override
  public OidcUser loadUser(OidcUserRequest request) {
    OidcUser user = delegate.loadUser(request);
    OidcIdToken idToken = user.getIdToken();
    RegisteredIdentity identity;
    try {
      identity =
          registerIdentity.execute(
              new RegisterIdentityInput(
                  idToken.getIssuer().toString(), idToken.getSubject(), idToken.getFullName()));
    } catch (UntrustedIdentityIssuerException | IllegalArgumentException refused) {
      throw new OAuth2AuthenticationException(
          new OAuth2Error(INVALID_IDENTITY, "The identity could not be registered.", null),
          refused);
    }
    return new AuthenticatedBrowserUser(
        user, identity.identityId(), identity.firstAccess(), identity.displayName());
  }
}
