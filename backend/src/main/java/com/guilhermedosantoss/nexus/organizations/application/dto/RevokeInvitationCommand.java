package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;
import java.util.UUID;

/** Revogar um convite pendente da organização de {@code access} ({@code ACC-03}). */
public record RevokeInvitationCommand(TenantAccess access, UUID invitationId) {

  public RevokeInvitationCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(invitationId, "invitationId");
  }
}
