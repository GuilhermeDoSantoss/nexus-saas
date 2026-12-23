package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Clock;
import java.util.Objects;

/**
 * Revokes a pending invitation ({@code ACC-03}).
 *
 * <p>A role that never revokes is refused before any database access. Then, in one transaction of
 * the organization: the actor is locked and re-validated ({@code ACC-02}); the invitation is read
 * with {@code FOR UPDATE}, so a concurrent revocation (or a future acceptance) waits and then sees
 * a terminal state; the matrix decides with the invitation's role as the fact (an ADMIN never
 * revokes an OWNER invitation, though it may list it, GOV-29); only a pending invitation still
 * within its validity becomes {@code REVOKED}; the audit event is inserted in the same transaction.
 *
 * <p>An invitation of another organization is not found: row-level security hides it.
 */
public final class DefaultRevokeInvitationUseCase implements RevokeInvitationUseCase {

  static final String REVOKED_ACTION = "invitation.revoked";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final InvitationRepository invitations;
  private final RecordAuditEventUseCase audit;
  private final Clock clock;
  private final MemberAdministration administration;

  public DefaultRevokeInvitationUseCase(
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
  public void execute(RevokeInvitationCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    administration.requireRoleMayEverAct(access, Permission.INVITATION_REVOKE);
    transactions.run(
        access.context(),
        () -> {
          administration.lock(access, access.context().identityId());
          Invitation invitation =
              invitations
                  .lock(access.context().tenantId(), command.invitationId())
                  .orElseThrow(InvitationNotFoundException::new);
          guard.require(
              access,
              Permission.INVITATION_REVOKE,
              ResourceFacts.invitation(MemberRoles.toTenantRole(invitation.role())));
          invitation.requireRevocableAt(clock.instant());
          invitations.changeStatus(
              access.context().tenantId(), invitation.id(), InvitationStatus.REVOKED);
          audit.execute(
              new AuditRecord(
                  access.context(),
                  REVOKED_ACTION,
                  DefaultCreateInvitationUseCase.RESOURCE_TYPE,
                  invitation.id().toString()));
        });
  }
}
