package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;

/**
 * Where the one invitation carrying a token hash lives ({@code ACC-04}): its organization and its
 * identifier, and nothing else. Never the hash, the address, the role or the status.
 */
public record InvitationLocator(TenantId tenantId, UUID invitationId) {

  public InvitationLocator {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(invitationId, "invitationId");
  }
}
