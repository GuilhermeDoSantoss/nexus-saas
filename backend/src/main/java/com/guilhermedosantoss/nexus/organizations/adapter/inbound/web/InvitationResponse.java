package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import java.time.Instant;

/**
 * Um convite na listagem ({@code GOV-29}). Nunca o token nem o hash dele. {@code status} é a
 * situação efetiva no momento da leitura: um convite pendente depois da validade é {@code EXPIRED}.
 */
public record InvitationResponse(
    String id,
    String email,
    String role,
    String status,
    String invitedBy,
    Instant createdAt,
    Instant expiresAt) {

  static InvitationResponse of(Invitation invitation, InvitationStatus status) {
    return new InvitationResponse(
        invitation.id().toString(),
        invitation.email().value(),
        invitation.role().name(),
        status.name(),
        invitation.invitedBy().toString(),
        invitation.createdAt(),
        invitation.expiresAt());
  }
}
