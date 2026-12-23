package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link RemoveMemberUseCase}.
 *
 * <p>In one read-write tenant transaction: lock and re-validate ({@link MemberAdministration}); ask
 * the permission matrix with the target's locked role, so an ADMIN never removes an OWNER; check
 * that an OWNER remains; revoke the membership (a revoked one is a conflict); store it; record the
 * audit event, last. Any failure rolls the whole transaction back.
 *
 * <p>What a removal touches: one membership row of this organization. The person's global identity
 * and memberships elsewhere are other rows, which Row-Level Security keeps out of reach of this
 * transaction anyway; access to this organization ends at the next request, because the tenant
 * resolver reads the membership from the database every time.
 */
public final class DefaultRemoveMemberUseCase implements RemoveMemberUseCase {

  static final String REMOVED_ACTION = "membership.removed";
  static final String RESOURCE_TYPE = "membership";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MembershipRepository memberships;
  private final RecordAuditEventUseCase audit;
  private final MemberAdministration administration;
  private final IssuedInvitationRevocation invitationRevocation;

  public DefaultRemoveMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit,
      IssuedInvitationRevocation invitationRevocation) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.administration = new MemberAdministration(guard, memberships);
    this.invitationRevocation =
        Objects.requireNonNull(invitationRevocation, "invitationRevocation");
  }

  @Override
  public void execute(RemoveMemberCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    administration.requireRoleMayEverAct(access, Permission.MEMBER_REMOVE);
    transactions.run(
        access.context(),
        () -> {
          MemberAdministration.Locked locked = administration.lock(access, command.member());
          Membership member = locked.member();
          guard.require(
              access,
              Permission.MEMBER_REMOVE,
              ResourceFacts.member(MemberRoles.toTenantRole(member.role())));
          locked.rows().ownerContinuity().requireAnOwnerAfterRemoval(member);
          member.revoke();
          memberships.update(member);
          audit.execute(
              new AuditRecord(
                  access.context(), REMOVED_ACTION, RESOURCE_TYPE, member.identityId().toString()));
          // GOV-33: a removed member grants nothing; every pending invitation it issued goes.
          invitationRevocation.afterAuthorityChange(access.context(), member);
        });
  }
}
