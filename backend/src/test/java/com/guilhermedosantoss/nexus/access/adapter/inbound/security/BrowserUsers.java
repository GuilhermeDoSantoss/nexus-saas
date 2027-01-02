package com.guilhermedosantoss.nexus.access.adapter.inbound.security;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/**
 * Monta o principal de uma sessão do navegador para testes unitários de outros pacotes, como o
 * login faz depois de um ID token validado: o construtor de {@link AuthenticatedBrowserUser} só é
 * visível no pacote, de propósito, para o código de produção não poder forjar um.
 */
public final class BrowserUsers {

  private BrowserUsers() {}

  /**
   * Uma sessão autenticada do navegador, de {@code subject} em {@code issuer}, como {@code
   * identity}.
   */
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
