package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Invite someone to the organization of {@code access} with {@code role} ({@code ACC-03}).
 *
 * @param access the resolved organization and the inviter's role
 * @param email the normalized address of the intended recipient
 * @param role the role the recipient gets on acceptance
 */
public record CreateInvitationCommand(
    TenantAccess access, InvitationEmail email, MembershipRole role) {

  public CreateInvitationCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(email, "email");
    Objects.requireNonNull(role, "role");
  }
}
