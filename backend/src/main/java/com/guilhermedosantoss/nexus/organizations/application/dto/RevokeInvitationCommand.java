package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;
import java.util.UUID;

/** Revoke a pending invitation of the organization of {@code access} ({@code ACC-03}). */
public record RevokeInvitationCommand(TenantAccess access, UUID invitationId) {

  public RevokeInvitationCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(invitationId, "invitationId");
  }
}
