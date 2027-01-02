package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * O membro depois de uma mudança de papel, como confirmado.
 *
 * @param identityId a pessoa
 * @param role o papel que ela tem agora
 * @param changed {@code false} quando o membro já tinha esse papel e nada foi gravado
 */
public record ChangedMember(IdentityId identityId, MembershipRole role, boolean changed) {

  /** Recusa um resultado incompleto. */
  public ChangedMember {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(role, "role");
  }
}
