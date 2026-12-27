package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/**
 * Builds the principal of a browser session for unit tests of other packages, the way the login
 * does after a validated identity token: the constructor of {@link AuthenticatedBrowserUser} is
 * package-private on purpose, so production code cannot forge one.
 */
public final class BrowserUsers {

  private BrowserUsers() {}

  /** An authenticated browser session of {@code subject} at {@code issuer}, as {@code identity}. */
  public static OAuth2AuthenticationToken session(
      IdentityId identity, String issuer, String subject) {
    OidcIdToken idToken =
        OidcIdToken.withTokenValue("id-token")
            .issuer(issuer)
            .subject(subject)
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(300))
            .build();
    AuthenticatedBrowserUser user =
        new AuthenticatedBrowserUser(
            new DefaultOidcUser(List.of(), idToken), identity, false, Optional.empty());
    return new OAuth2AuthenticationToken(user, List.of(), "keycloak");
  }
}
