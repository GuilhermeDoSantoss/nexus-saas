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
 *       only approved way back, accepting a new invitation, arrives with invitations; this type
 *       offers no other.
 *   <li>Only an active membership {@linkplain #grantsAccess() grants access}; the role of a revoked
 *       membership is history, not authority.
 * </ul>
 *
 * <p><b>Not here, on purpose.</b> Who may add, revoke or change a member, the protection of the
 * last OWNER and invitations belong to the member administration capability ({@code ACC-*}). Role
 * changes have no method yet for the same reason. The revocation time is kept by the database.
 */
public final class Membership {

  private final TenantId tenantId;
  private final IdentityId identityId;
  private final MembershipRole role;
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
