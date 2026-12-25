package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * The task side of a role change (TSK-03): when the new role can no longer hold tasks ({@code
 * TASK_HOLD_ASSIGNMENT}, denied to VIEWER) and the previous one could, the member is unassigned
 * from its open tasks ({@code TODO}, {@code IN_PROGRESS}, {@code BLOCKED}) in active projects, each
 * audited as {@code task.unassigned} with the administrator who changed the role as actor.
 *
 * <p><b>What stays.</b> Finished and canceled tasks keep who did them: history. Tasks of archived
 * projects are not touched: an archived project is read-only (GOV-05), and its open tasks will not
 * move anyway. The project participation stays too: a VIEWER still reads the project. A later
 * promotion restores nothing; whoever manages the project assigns again.
 *
 * <p><b>Why the matrix decides.</b> The rule is asked of the permission matrix, not written as
 * "VIEWER" here, so who may hold tasks has one definition, also used when assigning and reopening.
 *
 * <p><b>Locks.</b> Runs inside the role change's transaction, which holds the membership {@code FOR
 * UPDATE}. Every writer that assigns a task locks the assignee's membership {@code FOR SHARE}
 * first, so it either commits before this unassignment (and is unassigned by it) or reads the new
 * role and refuses. Projects are read, not locked: an archive committing at the same instant can
 * leave a just-archived project's open task unassigned, which keeps the rule and is audited.
 */
public final class ReleaseTasksOnRoleChange implements MembershipRoleChangedHandler {

  private static final ResourceFacts PARTICIPANT = ResourceFacts.task(true, false);

  private final PermissionGuard guard;
  private final TaskUnassignment taskUnassignment;

  public ReleaseTasksOnRoleChange(
      PermissionGuard guard, TaskStore tasks, RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.taskUnassignment = new TaskUnassignment(tasks, audit);
  }

  @Override
  public void roleChanged(
      TenantContext context, IdentityId member, TenantRole previous, TenantRole current) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(member, "member");
    if (mayHoldTasks(previous) && !mayHoldTasks(current)) {
      taskUnassignment.openInActiveProjects(context, member);
    }
  }

  private boolean mayHoldTasks(TenantRole role) {
    Objects.requireNonNull(role, "role");
    return guard.decideForRole(role, Permission.TASK_HOLD_ASSIGNMENT, PARTICIPANT).allowed();
  }
}
