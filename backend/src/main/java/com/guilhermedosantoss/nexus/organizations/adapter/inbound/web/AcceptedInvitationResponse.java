package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptedInvitation;

/**
 * A organização em que a pessoa acabou de entrar e o papel que o convite concedeu ({@code ACC-04}).
 * Nunca o token. A organização é então alcançada pelas próprias rotas, como qualquer outra.
 */
public record AcceptedInvitationResponse(String organizationId, String role) {

  static AcceptedInvitationResponse of(AcceptedInvitation accepted) {
    return new AcceptedInvitationResponse(
        accepted.organizationId().toString(), accepted.role().name());
  }
}
