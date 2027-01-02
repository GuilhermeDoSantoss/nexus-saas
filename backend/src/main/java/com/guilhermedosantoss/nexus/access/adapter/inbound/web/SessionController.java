package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import java.util.Objects;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.web.bind.annotation.RestController;

/**
 * Descreve a sessão atual do navegador.
 *
 * <p>Não há caso de uso por trás, de propósito: não há nada a decidir nem a ler. A identidade foi
 * registrada quando a sessão foi estabelecida, e o principal já a leva. O controller só converte
 * esse principal no tipo de transporte. A sessão não lista organizações, também de propósito: essa
 * leitura é do módulo dono, em {@code GET /app/api/v1/organizations} ({@code OrganizationAPI},
 * {@code ORG-03}).
 */
@RestController
class SessionController implements SessionAPI {

  private final IdentityProviderLogout identityProviderLogout;

  SessionController(IdentityProviderLogout identityProviderLogout) {
    this.identityProviderLogout = Objects.requireNonNull(identityProviderLogout);
  }

  @Override
  public SessionResponse currentSession(AuthenticatedBrowserUser user) {
    // A cadeia só admite sessões estabelecidas pela entrada do navegador, cujo principal é sempre
    // deste tipo. Qualquer outra coisa é recusada como falta de autenticação, em vez de descrita.
    if (user == null) {
      throw new InsufficientAuthenticationException("No browser session");
    }
    return new SessionResponse(
        user.identityId().value(),
        user.displayName().orElse(null),
        user.firstAccess(),
        identityProviderLogout.url().toString());
  }
}
