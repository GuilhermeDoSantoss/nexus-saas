package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.util.Objects;

/**
 * O {@link UnassignProjectMemberUseCase} padrão: os locks e as novas conferências comuns de {@link
 * ProjectMemberAdministration}; depois a participação é retirada e, só se havia uma, {@code
 * project.member_unassigned} é auditado.
 *
 * <p>Nenhuma participação é protegida: quem criou o projeto e quem chama também podem ser
 * retirados. {@code created_by} é histórico, e não autoridade, e OWNER e ADMIN leem todo projeto,
 * participem dele ou não, então nenhum projeto fica sem alguém que possa administrá-lo. Um MANAGER
 * que se retira perde o projeto na próxima requisição. Antes, nesta mesma transação, as tarefas do
 * membro retirado ficam sem responsável, cada uma auditada ({@link TaskUnassignment}, GOV-05).
 */
public final class DefaultUnassignProjectMemberUseCase implements UnassignProjectMemberUseCase {

  private final TenantTransactionRunner transactions;
  private final ProjectAssignments assignments;
  private final ProjectMemberAdministration administration;
  private final TaskUnassignment taskUnassignment;

  public DefaultUnassignProjectMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.assignments = Objects.requireNonNull(assignments, "assignments");
    this.administration =
        new ProjectMemberAdministration(guard, revisions, memberPair, membershipRole, audit);
    this.taskUnassignment = new TaskUnassignment(tasks, audit);
  }

  @Override
  public void execute(ProjectMemberCommand command) {
    Objects.requireNonNull(command, "command");
    administration.requireRoleMayEverManage(command);
    TenantContext context = command.access().context();
    transactions.run(
        context,
        () -> {
          administration.lockAndRecheck(command);
          taskUnassignment.fromProject(context, command.projectId(), command.member());
          if (assignments.unassign(context.tenantId(), command.projectId(), command.member())) {
            administration.record(
                context,
                AuditAction.PROJECT_MEMBER_UNASSIGNED,
                command.projectId(),
                command.member());
          }
        });
  }
}
