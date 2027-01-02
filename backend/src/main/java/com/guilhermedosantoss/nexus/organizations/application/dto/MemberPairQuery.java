package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Quem chama, em {@code context}, e outra identidade da mesma organização, cujas memberships devem
 * ser travadas juntas (PRJ-05).
 *
 * @param context a organização e a identidade de quem chama
 * @param other a identidade sobre a qual se age; pode ser a própria
 */
public record MemberPairQuery(TenantContext context, IdentityId other) {

  public MemberPairQuery {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(other, "other");
  }
}
