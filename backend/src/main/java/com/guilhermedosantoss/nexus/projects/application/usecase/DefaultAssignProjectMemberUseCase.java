package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.util.Objects;

/**
 * Default {@link AssignProjectMemberUseCase}: the shared locks and re-checks of {@link
 * ProjectMemberAdministration}, then the target must hold an active membership of this organization
 * ({@code 404 project.member_not_found} otherwise), then the assignment is recorded and, only if it
 * is new, {@code project.member_assigned} is audited. Any role may be assigned; the matrix decides
 * what the assignment lets it do.
 */
public final class DefaultAssignProjectMemberUseCase implements AssignProjectMemberUseCase {

  private final TenantTransactionRunner transactions;
  private final ProjectAssignments assignments;
  private final ProjectMemberAdministration administration;

  public DefaultAssignProjectMemberUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions revisions,
      ProjectAssignments assignments,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.assignments = Objects.requireNonNull(assignments, "assignments");
    this.administration =
        new ProjectMemberAdministration(guard, revisions, memberPair, membershipRole, audit);
  }

  @Override
  public void execute(ProjectMemberCommand command) {
    Objects.requireNonNull(command, "command");
    administration.requireRoleMayEverManage(command);
    TenantContext context = command.access().context();
    transactions.run(
        context,
        () -> {
          if (!administration.lockAndRecheck(command)) {
            throw new ProjectMemberNotFoundException();
          }
          if (assignments.assign(context.tenantId(), command.projectId(), command.member())) {
            administration.record(
                context,
                AuditAction.PROJECT_MEMBER_ASSIGNED,
                command.projectId(),
                command.member());
          }
        });
  }
}
