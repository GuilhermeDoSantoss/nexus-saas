package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptedInvitation;

/**
 * The organization the person just joined and the role the invitation granted ({@code ACC-04}).
 * Never the token. The organization is then reached through its own routes, like any other.
 */
public record AcceptedInvitationResponse(String organizationId, String role) {

  static AcceptedInvitationResponse of(AcceptedInvitation accepted) {
    return new AcceptedInvitationResponse(
        accepted.organizationId().toString(), accepted.role().name());
  }
}
