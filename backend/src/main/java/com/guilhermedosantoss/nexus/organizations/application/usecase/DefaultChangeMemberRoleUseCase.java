package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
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
 * O {@link ChangeMemberRoleUseCase} padrão.
 *
 * <p>Numa transação de tenant de escrita: trava e valida de novo ({@link MemberAdministration});
 * pergunta à matriz de permissões com o papel travado do alvo e o papel pedido, então um ADMIN não
 * pode agir sobre um OWNER nem conceder OWNER; confere que resta um OWNER; muda o papel; grava;
 * registra o evento de auditoria com o papel anterior e o novo; e então aplica as consequências do
 * papel novo, sob o mesmo lock: os convites pendentes que ele não pode mais conceder são revogados
 * (GOV-33) e, quando ele não pode mais ser responsável por tarefas, as tarefas abertas ficam sem
 * responsável ({@link MembershipRoleChangedHandler}, TSK-03). Qualquer falha desfaz a transação
 * inteira. Um pedido pelo papel que o membro já tem não grava nem registra nada.
 *
 * <p>Nenhuma chamada sai do banco enquanto a transação está aberta, e nenhuma decisão usa um valor
 * lido fora dela.
 */
public final class DefaultChangeMemberRoleUseCase implements ChangeMemberRoleUseCase {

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
                    AuditAction.MEMBERSHIP_ROLE_CHANGED,
                    member.identityId().toString(),
                    MemberRoles.toTenantRole(previous),
                    MemberRoles.toTenantRole(requested)));
            // GOV-33: o papel novo pode não poder mais conceder alguns dos convites pendentes do
            // membro; eles são revogados nesta transação, sob o lock que ela já tem.
            invitationRevocation.afterRoleChange(access.context(), member, previous);
            // TSK-03: um papel que não pode mais ser responsável por tarefas (VIEWER) deixa as
            // tarefas abertas dele, nesta transação, sob o lock da membership que ela já tem.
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
