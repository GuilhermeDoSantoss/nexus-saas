package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O resultado de um convite aceito: a organização a que a pessoa agora pertence e o papel que o
 * convite concedeu ({@code ACC-04}).
 */
public record AcceptedInvitation(TenantId organizationId, MembershipRole role) {

  public AcceptedInvitation {
    Objects.requireNonNull(organizationId, "organizationId");
    Objects.requireNonNull(role, "role");
  }
}
