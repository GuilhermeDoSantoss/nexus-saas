package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangedMember;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link ChangeMemberRoleUseCase}.
 *
 * <p>In one read-write tenant transaction: lock and re-validate ({@link MemberAdministration}); ask
 * the permission matrix with the target's locked role and the requested role, so an ADMIN can
 * neither act on an OWNER nor grant OWNER; check that an OWNER remains; change the role; store it;
 * record the audit event with the previous and the new role; then the consequences of the new role,
 * under the same lock: pending invitations it can no longer grant are revoked (GOV-33) and, when it
 * can no longer hold tasks, its open tasks are unassigned ({@link MembershipRoleChangedHandler},
 * TSK-03). Any failure rolls the whole transaction back. A request for the role the member already
 * has stores and records nothing.
 *
 * <p>No call leaves the database while the transaction is open, and no decision uses a value read
 * outside it.
 */
public final class DefaultChangeMemberRoleUseCase implements ChangeMemberRoleUseCase {

  static final String ROLE_CHANGED_ACTION = "membership.role_changed";
  static final String RESOURCE_TYPE = "membership";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MembershipRepository memberships;
  private final RecordAuditEventUseCase audit;
  private final MemberAdministration administration;
  private final IssuedInvitationRevocation invitationRevocation;
  private final MembershipRoleChangedHandler roleChanged;

  public DefaultChangeMemberRoleUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit,
      IssuedInvitationRevocation invitationRevocation,
      MembershipRoleChangedHandler roleChanged) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.administration = new MemberAdministration(guard, memberships);
    this.invitationRevocation =
        Objects.requireNonNull(invitationRevocation, "invitationRevocation");
    this.roleChanged = Objects.requireNonNull(roleChanged, "roleChanged");
  }

  @Override
  public ChangedMember execute(ChangeMemberRoleCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    administration.requireRoleMayEverAct(access, Permission.MEMBER_CHANGE_ROLE);
    return transactions.execute(
        access.context(),
        () -> {
          MemberAdministration.Locked locked = administration.lock(access, command.member());
          Membership member = locked.member();
          MembershipRole previous = member.role();
          MembershipRole requested = command.role();
          guard.require(
              access,
              Permission.MEMBER_CHANGE_ROLE,
              ResourceFacts.roleChange(
                  MemberRoles.toTenantRole(previous), MemberRoles.toTenantRole(requested)));
          locked.rows().ownerContinuity().requireAnOwnerAfterRoleChange(member, requested);
          boolean changed = member.changeRole(requested);
          if (changed) {
            memberships.update(member);
            audit.execute(
                AuditRecord.roleChange(
                    access.context(),
                    ROLE_CHANGED_ACTION,
                    RESOURCE_TYPE,
                    member.identityId().toString(),
                    MemberRoles.toTenantRole(previous),
                    MemberRoles.toTenantRole(requested)));
            // GOV-33: the new role may no longer grant some of the member's pending invitations;
            // they are revoked in this transaction, under the lock already held.
            invitationRevocation.afterRoleChange(access.context(), member, previous);
            // TSK-03: a role that can no longer hold tasks (VIEWER) leaves its open tasks, in this
            // transaction, under the membership lock already held.
            roleChanged.roleChanged(
                access.context(),
                member.identityId(),
                MemberRoles.toTenantRole(previous),
                MemberRoles.toTenantRole(requested));
          }
          return new ChangedMember(member.identityId(), member.role(), changed);
        });
  }
}
