package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;

/**
 * Onde fica o único convite que tem um hash de token ({@code ACC-04}): a organização e o
 * identificador dele, e mais nada. Nunca o hash, o endereço, o papel ou a situação.
 */
public record InvitationLocator(TenantId tenantId, UUID invitationId) {

  public InvitationLocator {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(invitationId, "invitationId");
  }
}
