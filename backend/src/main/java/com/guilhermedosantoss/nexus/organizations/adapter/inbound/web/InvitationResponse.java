package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import java.time.Instant;

/**
 * One invitation in the listing ({@code GOV-29}). Never the token or its hash. {@code status} is
 * the effective one at the time of the read: a pending invitation past its validity is {@code
 * EXPIRED}.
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
