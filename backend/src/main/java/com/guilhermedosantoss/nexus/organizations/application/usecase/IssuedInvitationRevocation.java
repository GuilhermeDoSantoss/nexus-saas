package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Revokes the pending invitations a member issued and may no longer grant, in the transaction that
 * took the authority away ({@code GOV-33}, alternative A, approved 2026-12-23).
 *
 * <p><b>Why here and not at acceptance.</b> Acceptance already refuses an invitation whose issuer
 * lacks the authority (ADR-017), but that refusal is rolled back with everything else, so the
 * invitation would become valid again the day the issuer regains the role. Revoking at the moment
 * of the loss makes the decision permanent: {@code REVOKED} is terminal, and a regained role needs
 * a new invitation.
 *
 * <p><b>Who calls, and when.</b> The two operations that can take authority away, changing a
 * member's role and removing a member ({@code ACC-02}), after storing the new membership and inside
 * the same tenant transaction. Their lock on the membership rows (the actor, the issuer and every
 * active OWNER) is held, and every other operation on invitations (creation, revocation,
 * acceptance) takes the same OWNER rows first, so none interleaves: the order is memberships, then
 * invitations, the approved one.
 *
 * <p><b>What changes.</b> Only pending invitations of this issuer in this organization, still
 * valid, whose role is outside what the issuer may now grant ({@link InvitationAuthority}, the same
 * rule as creation). A promotion that keeps every role grantable touches nothing and reads nothing.
 * Expired invitations keep their meaning; accepted and revoked ones are history.
 *
 * <p><b>Audit.</b> One {@code invitation.revoked_on_authority_loss} event per invitation actually
 * revoked, attributed to whoever changed the membership, written in one statement; the request's
 * correlation identifier ties them to the membership event. Nothing is written when nothing
 * changed. A failure anywhere rolls back the membership change too.
 */
public final class IssuedInvitationRevocation {

  static final String REVOKED_ON_AUTHORITY_LOSS_ACTION = "invitation.revoked_on_authority_loss";

  private final InvitationAuthority authority;
  private final InvitationRepository invitations;
  private final RecordAuditEventsUseCase audit;
  private final Clock clock;

  public IssuedInvitationRevocation(
      PermissionGuard guard,
      InvitationRepository invitations,
      RecordAuditEventsUseCase audit,
      Clock clock) {
    this.authority = new InvitationAuthority(guard);
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /**
   * After a role change: revokes what the member may no longer grant. When the new role grants
   * everything the previous one did (a promotion, or a change between roles that grant nothing),
   * nothing could have become ungrantable, so nothing is read or written.
   *
   * @param previousRole the role the member held before the change
   * @return the invitations revoked, in ascending order
   */
  List<UUID> afterRoleChange(
      TenantContext context, Membership issuer, MembershipRole previousRole) {
    Objects.requireNonNull(previousRole, "previousRole");
    if (authority.grantableBy(issuer).containsAll(authority.grantableByRole(previousRole))) {
      return List.of();
    }
    return afterAuthorityChange(context, issuer);
  }

  /**
   * Revokes what {@code issuer}, as it now stands, may no longer grant. Used as such after a
   * removal, where nothing remains grantable.
   *
   * @param context the transaction's context: its identity is the one who changed the membership
   * @param issuer the membership as just stored (new role, or revoked)
   * @return the invitations revoked, in ascending order
   */
  List<UUID> afterAuthorityChange(TenantContext context, Membership issuer) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(issuer, "issuer");
    Set<MembershipRole> grantable = authority.grantableBy(issuer);
    if (grantable.equals(EnumSet.allOf(MembershipRole.class))) {
      return List.of();
    }
    List<UUID> revoked =
        invitations.revokePendingIssuedBy(
            context.tenantId(), issuer.identityId(), grantable, clock.instant());
    if (revoked.isEmpty()) {
      return revoked;
    }
    audit.execute(
        new AuditRecords(
            context,
            REVOKED_ON_AUTHORITY_LOSS_ACTION,
            DefaultCreateInvitationUseCase.RESOURCE_TYPE,
            revoked.stream().map(UUID::toString).toList()));
    return revoked;
  }
}
