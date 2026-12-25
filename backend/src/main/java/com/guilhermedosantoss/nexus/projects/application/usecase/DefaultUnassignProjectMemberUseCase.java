package com.guilhermedosantoss.nexus.projects.application.usecase;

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
 * Default {@link UnassignProjectMemberUseCase}: the shared locks and re-checks of {@link
 * ProjectMemberAdministration}, then the assignment is removed and, only if there was one, {@code
 * project.member_unassigned} is audited.
 *
 * <p>No assignment is protected: the creator and the caller itself can be removed. {@code
 * created_by} is history, not authority, and OWNER and ADMIN read every project whatever its
 * assignments, so no project is ever left without someone who can manage it. A MANAGER removing
 * itself loses the project at its next request. Tasks of the removed member will lose their
 * assignee in this same transaction once tasks exist (GOV-05 Q6, {@code TSK}).
 */
public final class DefaultUnassignProjectMemberUseCase implements UnassignProjectMemberUseCase {

  private final TenantTransactionRunner transactions;
  private final ProjectAssignments assignments;
  private final ProjectMemberAdministration administration;

  public DefaultUnassignProjectMemberUseCase(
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
          administration.lockAndRecheck(command);
          if (assignments.unassign(context.tenantId(), command.projectId(), command.member())) {
            administration.record(
                context,
                ProjectMemberAdministration.UNASSIGNED_ACTION,
                command.projectId(),
                command.member());
          }
        });
  }
}
