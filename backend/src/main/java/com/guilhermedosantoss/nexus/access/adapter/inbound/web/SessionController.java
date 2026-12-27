package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import java.util.Objects;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.web.bind.annotation.RestController;

/**
 * Describes the current browser session.
 *
 * <p>No use case behind it on purpose: there is nothing to decide or to read. The identity was
 * registered when the session was established, and the principal already carries it. The controller
 * only converts that principal into the transport type. The session deliberately does not list
 * organizations: that read belongs to the owning module, behind {@code GET
 * /app/api/v1/organizations} ({@code OrganizationAPI}, {@code ORG-03}).
 */
@RestController
class SessionController implements SessionAPI {

  private final IdentityProviderLogout identityProviderLogout;

  SessionController(IdentityProviderLogout identityProviderLogout) {
    this.identityProviderLogout = Objects.requireNonNull(identityProviderLogout);
  }

  @Override
  public SessionResponse currentSession(AuthenticatedBrowserUser user) {
    // The chain admits only sessions established by the browser login, whose principal is always
    // this type. Anything else is refused as unauthenticated instead of being described.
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
