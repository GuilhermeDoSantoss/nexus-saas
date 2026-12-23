package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * The outcome of an accepted invitation: the organization the person now belongs to and the role
 * the invitation granted ({@code ACC-04}).
 */
public record AcceptedInvitation(TenantId organizationId, MembershipRole role) {

  public AcceptedInvitation {
    Objects.requireNonNull(organizationId, "organizationId");
    Objects.requireNonNull(role, "role");
  }
}
