package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import java.util.Objects;

/**
 * Aceitar o convite por trás de {@code token} ({@code ACC-04}).
 *
 * <p>Tudo menos o token vem do servidor: a pessoa, da sessão; o e-mail, do ID token que o provedor
 * de identidade assinou. Organização, papel, identidade e validade são lidos do próprio convite; o
 * cliente não pode nomear nenhum deles. O {@link #toString()} nunca imprime o token.
 *
 * @param acceptor a pessoa que entrou
 * @param email o endereço que o provedor de identidade afirma para essa pessoa
 * @param token o token como apresentado; pode estar malformado
 */
public record AcceptInvitationCommand(
    AuthenticatedIdentity acceptor, ProviderEmail email, String token) {

  public AcceptInvitationCommand {
    Objects.requireNonNull(acceptor, "acceptor");
    Objects.requireNonNull(email, "email");
    Objects.requireNonNull(token, "token");
  }

  @Override
  public String toString() {
    return "AcceptInvitationCommand[acceptor=" + acceptor.identityId() + ", token=<redacted>]";
  }
}
