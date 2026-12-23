package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import java.time.Instant;

/**
 * The creation response of an invitation: the only response that ever carries the token. Sent with
 * {@code Cache-Control: no-store}; the token is not stored and cannot be read again, so the client
 * must pass it to the recipient now. {@link #toString()} never prints the token.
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
