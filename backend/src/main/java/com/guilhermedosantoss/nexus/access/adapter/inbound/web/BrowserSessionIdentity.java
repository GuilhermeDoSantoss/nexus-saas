package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.security.Principal;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Lê a pessoa por trás de uma requisição da sessão do BFF, e de nenhum outro lugar.
 *
 * <p>É comum aos resolvedores de argumento deste pacote para a regra existir uma vez só: a
 * identidade é a registrada na entrada e mantida na sessão do servidor; o emissor e o subject são
 * os do ID token validado. Um bearer token é um service principal, nunca uma pessoa: numa rota para
 * pessoas, ele é recusado com código próprio (as rotas de integração o resolvem como {@code
 * IntegrationAccess}, IAM-05); a falta de qualquer sessão é um 401.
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
