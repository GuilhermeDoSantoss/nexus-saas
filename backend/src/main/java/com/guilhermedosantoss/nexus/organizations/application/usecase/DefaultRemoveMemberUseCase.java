package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * O {@link RemoveMemberUseCase} padrão.
 *
 * <p>Numa transação de tenant de escrita: trava e valida de novo ({@link MemberAdministration});
 * pergunta à matriz de permissões com o papel travado do alvo, então um ADMIN nunca remove um
 * OWNER; confere que resta um OWNER; revoga a membership (uma já revogada é um conflito); grava;
 * registra o evento de auditoria; revoga os convites pendentes que ela emitiu ({@code GOV-33}); e
 * entrega a saída a {@link MembershipEndedHandler}, que deixa sem responsável as tarefas dela e
 * remove as participações dela em projetos (GOV-05 Q6, {@code PRJ-05}). Qualquer falha desfaz a
 * transação inteira.
 *
 * <p>O que uma remoção toca: uma linha de membership desta organização, os convites que ela emitiu,
 * as tarefas e as participações em projetos, tudo nesta organização. A identidade global da pessoa
 * e as memberships dela em outras organizações são outras linhas, que o Row-Level Security mantém
 * fora do alcance desta transação de qualquer modo; o acesso a esta organização termina na próxima
 * requisição, porque o resolvedor de acesso lê a membership do banco todas as vezes.
 */
public final class DefaultRemoveMemberUseCase implements RemoveMemberUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MembershipRepository memberships;
  private final RecordAuditEventUseCase audit;
  private final MemberAdministration administration;
  private final IssuedInvitationRevocation invitationRevocation;
  private final MembershipEndedHandler membershipEnded;

  public DefaultRemoveMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit,
      IssuedInvitationRevocation invitationRevocation,
      MembershipEndedHandler membershipEnded) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.administration = new MemberAdministration(guard, memberships);
    this.invitationRevocation =
        Objects.requireNonNull(invitationRevocation, "invitationRevocation");
    this.membershipEnded = Objects.requireNonNull(membershipEnded, "membershipEnded");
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
                  access.context(),
                  AuditAction.MEMBERSHIP_REMOVED,
                  member.identityId().toString()));
          // GOV-33: um membro removido não concede nada; todo convite pendente que ele emitiu cai.
          invitationRevocation.afterAuthorityChange(access.context(), member);
          // GOV-05 Q6, PRJ-05: nenhum acesso a projeto sobrevive à membership, então uma volta por
          // um novo convite começa do zero.
          membershipEnded.membershipEnded(access.context(), member.identityId());
        });
  }
}
