package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Aggregate root of one membership: identity X belongs to organization Y with role Z ({@code
 * ORG-06}).
 *
 * <p><b>Identity of the aggregate.</b> The pair ({@link TenantId}, {@link IdentityId}), exactly the
 * primary key of the table (Blueprint). There is no membership identifier of its own: a surrogate
 * key would allow two rows for the same person in the same organization unless a second constraint
 * forbade it, and every reference to a membership (invitations, project members, audit) can use the
 * pair. Equality follows the pair.
 *
 * <p><b>Invariants.</b>
 *
 * <ul>
 *   <li>Exactly one organization and one identity, both mandatory; the identity exists (foreign
 *       key) and the organization is the tenant of the transaction that writes the row (Row-Level
 *       Security), so a membership can never point across organizations.
 *   <li>A new membership is {@link MembershipStatus#ACTIVE}.
 *   <li>{@link #revoke()} moves an active membership to revoked; revoking twice is a conflict. The
 *       only approved way back is accepting a new invitation ({@code ACC-04}), which calls {@link
 *       #rejoin(MembershipRole)} on the same row; this type offers no other.
 *   <li>Only an active membership {@linkplain #grantsAccess() grants access}; the role of a revoked
 *       membership is history, not authority.
 *   <li>{@link #changeRole(MembershipRole)} applies only to an active membership: the role of a
 *       revoked membership is history and never changes.
 * </ul>
 *
 * <p><b>Not here, on purpose.</b> Who may revoke or change a member is the permission matrix
 * ({@code ACC-01}); that the organization keeps an OWNER is {@link OwnerContinuity}, which needs
 * the other OWNER rows of the organization, read under lock ({@code ACC-02}); invitations are
 * {@code ACC-03}. The revocation time is kept by the database.
 */
public final class Membership {

  private final TenantId tenantId;
  private final IdentityId identityId;
  private MembershipRole role;
  private MembershipStatus status;

  private Membership(
      TenantId tenantId, IdentityId identityId, MembershipRole role, MembershipStatus status) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.identityId = Objects.requireNonNull(identityId, "identityId");
    this.role = Objects.requireNonNull(role, "role");
    this.status = Objects.requireNonNull(status, "status");
  }

  /** A new, active membership of {@code identityId} in {@code tenantId} with {@code role}. */
  public static Membership grant(TenantId tenantId, IdentityId identityId, MembershipRole role) {
    return new Membership(tenantId, identityId, role, MembershipStatus.ACTIVE);
  }

  /**
   * A membership read back from the store, exactly as stored. Only persistence adapters call this.
   */
  public static Membership restore(
      TenantId tenantId, IdentityId identityId, MembershipRole role, MembershipStatus status) {
    return new Membership(tenantId, identityId, role, status);
  }

  /**
   * Ends the membership: from now on it grants nothing in its organization.
   *
   * @throws MembershipAlreadyRevokedException if it was already revoked
   */
  public void revoke() {
    if (status == MembershipStatus.REVOKED) {
      throw new MembershipAlreadyRevokedException();
    }
    status = MembershipStatus.REVOKED;
  }

  /**
   * Gives the member another role in this organization.
   *
   * @return {@code false} when the member already has {@code newRole}: nothing changes, so there is
   *     nothing to store or audit
   * @throws MembershipAlreadyRevokedException if the membership is revoked
   * @throws NullPointerException if {@code newRole} is null
   */
  public boolean changeRole(MembershipRole newRole) {
    Objects.requireNonNull(newRole, "newRole");
    if (status == MembershipStatus.REVOKED) {
      throw new MembershipAlreadyRevokedException();
    }
    if (role == newRole) {
      return false;
    }
    role = newRole;
    return true;
  }

  /**
   * Brings a revoked membership back with {@code role}: the return of a former member through the
   * acceptance of a new invitation ({@code ACC-04}; relational model, point 3: one row per person
   * and organization, reactivated, never duplicated). The trigger {@code
   * memberships_stamp_revocation} clears the end of the previous membership.
   *
   * @throws IllegalStateException if the membership is active: an active member is not re-invited
   *     into the organization, the caller must refuse first
   */
  public void rejoin(MembershipRole newRole) {
    Objects.requireNonNull(newRole, "newRole");
    if (status != MembershipStatus.REVOKED) {
      throw new IllegalStateException("Only a revoked membership can be rejoined");
    }
    role = newRole;
    status = MembershipStatus.ACTIVE;
  }

  /** {@code true} only for an active OWNER: what {@link OwnerContinuity} counts. */
  public boolean isActiveOwner() {
    return status == MembershipStatus.ACTIVE && role == MembershipRole.OWNER;
  }

  /** {@code true} only for an active membership: a revoked one grants nothing. */
  public boolean grantsAccess() {
    return status == MembershipStatus.ACTIVE;
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public IdentityId identityId() {
    return identityId;
  }

  public MembershipRole role() {
    return role;
  }

  public MembershipStatus status() {
    return status;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Membership that
        && tenantId.equals(that.tenantId)
        && identityId.equals(that.identityId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(tenantId, identityId);
  }

  @Override
  public String toString() {
    return "Membership[tenant="
        + tenantId
        + ", identity="
        + identityId
        + ", role="
        + role
        + ", status="
        + status
        + "]";
  }
}
