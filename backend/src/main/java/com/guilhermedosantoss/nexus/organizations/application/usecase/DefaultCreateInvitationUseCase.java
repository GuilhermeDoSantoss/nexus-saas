package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Invites a person to an organization with a role ({@code ACC-03}).
 *
 * <p>Order, and why:
 *
 * <ol>
 *   <li>The matrix decides with the invited role as the fact, before any database access: an ADMIN
 *       never invites an OWNER, a MANAGER, MEMBER or VIEWER never invites.
 *   <li>The token is generated and hashed outside the transaction (no CPU work under locks).
 *   <li>In one transaction of the organization: the inviter's membership is locked and re-read by
 *       the member administration statement ({@code ACC-02}), so an inviter demoted or removed
 *       after the resolution is refused; an expired pending invitation to the same address is
 *       marked {@code EXPIRED}, which frees the one-pending-per-address index; the invitation is
 *       inserted (the index refuses a second pending one, also under concurrency); the audit event
 *       is inserted. Any failure undoes all of it.
 * </ol>
 *
 * <p>Lock order, shared with every invitation operation: memberships, then invitations. Nothing
 * creates a membership: only acceptance ({@code ACC-04}) does.
 */
public final class DefaultCreateInvitationUseCase implements CreateInvitationUseCase {

  static final String CREATED_ACTION = "invitation.created";
  static final String RESOURCE_TYPE = "invitation";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final InvitationRepository invitations;
  private final RecordAuditEventUseCase audit;
  private final Clock clock;
  private final MemberAdministration administration;

  public DefaultCreateInvitationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      InvitationRepository invitations,
      RecordAuditEventUseCase audit,
      Clock clock) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.administration = new MemberAdministration(guard, memberships);
  }

  @Override
  public IssuedInvitation execute(CreateInvitationCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(
        access,
        Permission.INVITATION_CREATE,
        ResourceFacts.invitation(MemberRoles.toTenantRole(command.role())));
    InvitationToken token = InvitationToken.generate();
    byte[] tokenHash = token.hash();
    Invitation invitation =
        transactions.execute(
            access.context(),
            () -> {
              administration.lock(access, access.context().identityId());
              Instant now = clock.instant();
              invitations.expirePending(access.context().tenantId(), command.email(), now);
              Invitation issued =
                  Invitation.issue(
                      access.context().tenantId(),
                      command.email(),
                      command.role(),
                      access.context().identityId(),
                      now);
              invitations.add(issued, tokenHash);
              audit.execute(
                  new AuditRecord(
                      access.context(), CREATED_ACTION, RESOURCE_TYPE, issued.id().toString()));
              return issued;
            });
    return new IssuedInvitation(invitation, token.value());
  }
}
