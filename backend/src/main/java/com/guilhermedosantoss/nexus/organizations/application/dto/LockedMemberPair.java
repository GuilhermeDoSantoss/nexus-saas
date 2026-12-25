package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * The roles two memberships hold now, both locked against change until the end of the current
 * transaction. A revoked membership, or none, is empty.
 *
 * @param caller the role of the identity of the query's context
 * @param other the role of the other identity
 */
public record LockedMemberPair(Optional<TenantRole> caller, Optional<TenantRole> other) {

  public LockedMemberPair {
    Objects.requireNonNull(caller, "caller");
    Objects.requireNonNull(other, "other");
  }
}
