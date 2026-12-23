package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.security.Principal;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Reads the person behind a request from the BFF session, and from nowhere else.
 *
 * <p>Shared by the argument resolvers of this package so the rule exists once: the identity is the
 * one registered at login and kept in the server-side session; the issuer and subject are those of
 * the validated ID token. A bearer token is a service principal, never a person: on a route for
 * people it is refused with its own code (integration routes resolve it as an {@code
 * IntegrationAccess}, IAM-05); no session at all is a 401.
 */
final class BrowserSessionIdentity {

  private BrowserSessionIdentity() {}

  static AuthenticatedIdentity of(Principal principal) {
    if (principal instanceof Authentication authentication
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof AuthenticatedBrowserUser user) {
      OidcIdToken idToken = user.getIdToken();
      return new AuthenticatedIdentity(
          user.identityId(), idToken.getIssuer().toString(), idToken.getSubject());
    }
    if (principal instanceof JwtAuthenticationToken) {
      throw new ServicePrincipalNotLinkedException();
    }
    throw new AuthenticationCredentialsNotFoundException("No authenticated browser session");
  }
}
