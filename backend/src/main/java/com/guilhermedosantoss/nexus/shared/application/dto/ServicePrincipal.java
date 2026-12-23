package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.Objects;

/**
 * An OAuth client authenticated with the Client Credentials grant, as the integration API sees it
 * ({@code IAM-05}): the issuer and subject of its validated access token, and nothing else.
 *
 * <p>Deliberately not an {@link AuthenticatedIdentity}: a service principal is not a person, has no
 * platform identity, no membership and no role. Keeping the types apart means no code path that
 * expects a person can be handed a machine by mistake.
 *
 * @param issuer the validated {@code iss} of the token
 * @param subject the validated {@code sub} of the token (the client's service account)
 */
public record ServicePrincipal(String issuer, String subject) {

  /**
   * @throws NullPointerException if a component is null
   * @throws IllegalArgumentException if a component is blank
   */
  public ServicePrincipal {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    if (issuer.isBlank() || subject.isBlank()) {
      throw new IllegalArgumentException("A service principal needs an issuer and a subject");
    }
  }
}
