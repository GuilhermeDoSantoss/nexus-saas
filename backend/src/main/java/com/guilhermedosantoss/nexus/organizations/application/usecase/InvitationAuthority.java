package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Whether a member may grant a role by invitation, asked to the permission matrix with the same
 * permission and facts the creation of an invitation uses ({@code INVITATION_CREATE}, the invited
 * role). One rule for the three moments it matters: creating an invitation (through {@link
 * PermissionGuard#require}), accepting it ({@code ACC-04}, ADR-017) and revoking those the issuer
 * may no longer grant ({@code GOV-33}).
 *
 * <p>No role hierarchy, ordinal or comparison is used here: "may an ADMIN grant MEMBER" is a cell
 * of the matrix, so a future change of the matrix changes the three moments together.
 */
final class InvitationAuthority {

  private final PermissionGuard guard;

  InvitationAuthority(PermissionGuard guard) {
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  /** A member grants {@code role} only while active and while the matrix allows its role to. */
  boolean mayGrant(Membership issuer, MembershipRole role) {
    return issuer.grantsAccess() && roleMayGrant(issuer.role(), role);
  }

  /** Every role the member may grant now; empty for a revoked membership. */
  Set<MembershipRole> grantableBy(Membership issuer) {
    return issuer.grantsAccess()
        ? grantableByRole(issuer.role())
        : EnumSet.noneOf(MembershipRole.class);
  }

  /** Every role an active member holding {@code holder} may grant. */
  Set<MembershipRole> grantableByRole(MembershipRole holder) {
    Set<MembershipRole> grantable = EnumSet.noneOf(MembershipRole.class);
    for (MembershipRole role : MembershipRole.values()) {
      if (roleMayGrant(holder, role)) {
        grantable.add(role);
      }
    }
    return grantable;
  }

  private boolean roleMayGrant(MembershipRole holder, MembershipRole role) {
    return guard.decideForRole(
            MemberRoles.toTenantRole(holder),
            Permission.INVITATION_CREATE,
            ResourceFacts.invitation(MemberRoles.toTenantRole(role)))
        == AuthorizationDecision.ALLOWED;
  }
}
