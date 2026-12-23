package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationStatusLock;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvalidInvitationEmailException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyMemberException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationInviterNotAuthorizedException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationRecipientUnverifiedException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Accepts an invitation as its verified recipient ({@code ACC-04}, FR-ACC-05, FR-ACC-06).
 *
 * <p><b>Before any database access.</b> The signed-in person must have an address the identity
 * provider verified ({@code GOV-30}); otherwise {@code 403 invitation.recipient_unverified},
 * whatever the token. A value that is not shaped like a token is answered as an unknown token.
 *
 * <p><b>Entering the organization.</b> {@link TenantJoining} finds the one invitation carrying the
 * SHA-256 of the token and opens one transaction in its organization; no token, no organization.
 * Inside it, in this order:
 *
 * <ol>
 *   <li>The invitation is read to learn its recipient and its inviter. A recipient different from
 *       the signed-in person's verified address is {@code 404 invitation.not_found}, the same
 *       answer as an unknown token: holding someone else's link reveals nothing.
 *   <li>Locks, in the approved global order: the inviter's and the acceptor's memberships (with the
 *       organization's active OWNERs, by the member administration statement of {@code ACC-02},
 *       ordered by identity), then the invitation ({@code FOR UPDATE}), then the organization's
 *       status ({@code FOR SHARE}). A concurrent acceptance, revocation, re-invitation, role change
 *       or suspension either finished before, and is seen, or waits for this one.
 *   <li>On the locked rows: the invitation must be pending and unexpired at the application clock;
 *       the organization active; the inviter still an active member whose role may grant the
 *       invited role (denied by default otherwise: an invitation carries its inviter's authority);
 *       the acceptor not already an active member.
 *   <li>The membership is created with the invited role, or a revoked one is brought back with it
 *       (one row per person and organization, relational model point 3); the invitation becomes
 *       ACCEPTED with its acceptor; {@code invitation.accepted} is audited. All in the same
 *       transaction: any failure, the audit included, leaves nothing.
 * </ol>
 *
 * <p>The role is always the invitation's. After the commit the organization is reached like any
 * other, through the tenant access resolver and the membership just written.
 */
public final class DefaultAcceptInvitationUseCase implements AcceptInvitationUseCase {

  static final String ACCEPTED_ACTION = "invitation.accepted";

  private final TenantJoining joining;
  private final MembershipRepository memberships;
  private final InvitationRepository invitations;
  private final OrganizationStatusLock organizations;
  private final PermissionGuard guard;
  private final RecordAuditEventUseCase audit;
  private final Clock clock;

  public DefaultAcceptInvitationUseCase(
      TenantJoining joining,
      MembershipRepository memberships,
      InvitationRepository invitations,
      OrganizationStatusLock organizations,
      PermissionGuard guard,
      RecordAuditEventUseCase audit,
      Clock clock) {
    this.joining = Objects.requireNonNull(joining, "joining");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
    this.guard = Objects.requireNonNull(guard, "guard");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public AcceptedInvitation execute(AcceptInvitationCommand command) {
    Objects.requireNonNull(command, "command");
    InvitationEmail recipient =
        command
            .email()
            .verifiedAddress()
            .flatMap(DefaultAcceptInvitationUseCase::asInvitationEmail)
            .orElseThrow(InvitationRecipientUnverifiedException::new);
    InvitationToken token =
        InvitationToken.parse(command.token()).orElseThrow(InvitationNotFoundException::new);
    return joining
        .inInvitedTenant(
            command.acceptor(),
            token.hash(),
            (context, invitationId) -> accept(context, invitationId, recipient))
        .orElseThrow(InvitationNotFoundException::new);
  }

  private AcceptedInvitation accept(TenantContext context, UUID invitationId, InvitationEmail to) {
    TenantId tenant = context.tenantId();
    IdentityId acceptor = context.identityId();
    Invitation seen =
        invitations.find(tenant, invitationId).orElseThrow(InvitationNotFoundException::new);
    if (!seen.email().equals(to)) {
      throw new InvitationNotFoundException();
    }

    LockedMemberships rows = memberships.lockForAdministration(tenant, seen.invitedBy(), acceptor);
    Invitation invitation =
        invitations.lock(tenant, invitationId).orElseThrow(InvitationNotFoundException::new);
    invitation.requireAcceptableAt(clock.instant());
    OrganizationStatus status =
        organizations.lockStatus(tenant).orElseThrow(TenantNotFoundException::new);
    if (status != OrganizationStatus.ACTIVE) {
      throw new TenantSuspendedException();
    }
    requireInviterMayStillGrant(rows, invitation);

    Optional<Membership> existing = rows.target();
    if (existing.isPresent()) {
      Membership membership = existing.get();
      if (membership.grantsAccess()) {
        throw new InvitationAlreadyMemberException();
      }
      membership.rejoin(invitation.role());
      memberships.update(membership);
    } else {
      memberships.add(Membership.grant(tenant, acceptor, invitation.role()));
    }
    invitations.markAccepted(tenant, invitationId, acceptor);
    audit.execute(
        new AuditRecord(
            context,
            ACCEPTED_ACTION,
            DefaultCreateInvitationUseCase.RESOURCE_TYPE,
            invitationId.toString()));
    return new AcceptedInvitation(tenant, invitation.role());
  }

  /**
   * The inviter must still be an active member whose role may grant the invited role, read on the
   * locked row. Denied otherwise, so removing or demoting an administrator also stops the
   * invitations they sent.
   */
  private void requireInviterMayStillGrant(LockedMemberships rows, Invitation invitation) {
    Membership inviter =
        rows.actor()
            .filter(Membership::grantsAccess)
            .orElseThrow(InvitationInviterNotAuthorizedException::new);
    AuthorizationDecision decision =
        guard.decideForRole(
            MemberRoles.toTenantRole(inviter.role()),
            Permission.INVITATION_CREATE,
            ResourceFacts.invitation(MemberRoles.toTenantRole(invitation.role())));
    if (decision != AuthorizationDecision.ALLOWED) {
      throw new InvitationInviterNotAuthorizedException();
    }
  }

  private static Optional<InvitationEmail> asInvitationEmail(String address) {
    try {
      return Optional.of(InvitationEmail.of(address));
    } catch (InvalidInvitationEmailException unusable) {
      return Optional.empty();
    }
  }
}
