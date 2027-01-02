package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Convidar alguém para a organização de {@code access} com {@code role} ({@code ACC-03}).
 *
 * @param access a organização já resolvida e o papel de quem convida
 * @param email o endereço normalizado do destinatário
 * @param role o papel que o destinatário recebe ao aceitar
 */
public record CreateInvitationCommand(
    TenantAccess access, InvitationEmail email, MembershipRole role) {

  public CreateInvitationCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(email, "email");
    Objects.requireNonNull(role, "role");
  }
}
