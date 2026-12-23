package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * Converts the stored membership role into the role of the authorization contract, explicitly.
 *
 * <p>Two types exist on purpose (see {@code TenantRole}); a switch with every constant, and no
 * {@code valueOf}, makes adding a role a compile error here instead of a silent mismatch. A parity
 * test fails if the two sets ever diverge.
 */
final class MemberRoles {

  private MemberRoles() {}

  static TenantRole toTenantRole(MembershipRole role) {
    return switch (role) {
      case OWNER -> TenantRole.OWNER;
      case ADMIN -> TenantRole.ADMIN;
      case MANAGER -> TenantRole.MANAGER;
      case MEMBER -> TenantRole.MEMBER;
      case VIEWER -> TenantRole.VIEWER;
    };
  }
}
