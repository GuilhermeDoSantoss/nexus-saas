package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;

/**
 * The accepted values of the {@code status} query parameter of the member list. A separate type so
 * that the published contract does not follow a rename of the domain enum; any other value is
 * {@code 400 request.invalid_parameter}.
 */
public enum MemberStatusParameter {
  ACTIVE,
  REVOKED;

  MembershipStatus toStatus() {
    return switch (this) {
      case ACTIVE -> MembershipStatus.ACTIVE;
      case REVOKED -> MembershipStatus.REVOKED;
    };
  }
}
