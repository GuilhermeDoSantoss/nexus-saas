package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import java.time.Instant;

/**
 * A resposta da criação de um convite: a única que leva o token. É enviada com {@code
 * Cache-Control: no-store}; o token não é gravado e não pode ser lido de novo, então o cliente tem
 * de passá-lo ao destinatário agora. O {@link #toString()} nunca imprime o token.
 */
public record CreatedInvitationResponse(
    String id,
    String email,
    String role,
    String status,
    Instant createdAt,
    Instant expiresAt,
    String token) {

  static CreatedInvitationResponse of(IssuedInvitation issued) {
    Invitation invitation = issued.invitation();
    return new CreatedInvitationResponse(
        invitation.id().toString(),
        invitation.email().value(),
        invitation.role().name(),
        invitation.status().name(),
        invitation.createdAt(),
        invitation.expiresAt(),
        issued.token());
  }

  @Override
  public String toString() {
    return "CreatedInvitationResponse[id=" + id + ", token=<redacted>]";
  }
}
