package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * Who may be the person responsible for a task (FR-TSK-03, TSK-03), one definition for creating,
 * assigning and reopening: an active membership ({@code 422 task.assignee_not_participant}
 * otherwise), a participation in the task's project (the same), and a role the permission matrix
 * lets hold tasks ({@code TASK_HOLD_ASSIGNMENT}; {@code 422 task.assignee_not_eligible} for a
 * VIEWER).
 *
 * <p>Must run inside the writer's transaction, with the assignee's membership already locked {@code
 * FOR SHARE} and the project locked against changes of its participants, so neither the role nor
 * the participation can change before commit. The database checks the participation once more
 * ({@code tasks_assignee_fkey}); the role it cannot see.
 */
final class TaskAssigneeEligibility {

  private static final ResourceFacts PARTICIPANT = ResourceFacts.task(true, false);

  private final PermissionGuard guard;
  private final ProjectAssignments assignments;

  TaskAssigneeEligibility(PermissionGuard guard, ProjectAssignments assignments) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.assignments = Objects.requireNonNull(assignments, "assignments");
  }

  /**
   * @param lockedRole the assignee's role as locked; empty when it has no active membership
   */
  void require(
      TenantId tenantId,
      ProjectId projectId,
      IdentityId assignee,
      Optional<TenantRole> lockedRole) {
    TenantRole role = lockedRole.orElseThrow(TaskAssigneeNotParticipantException::new);
    if (!assignments.isParticipant(tenantId, projectId, assignee)) {
      throw new TaskAssigneeNotParticipantException();
    }
    if (!guard.decideForRole(role, Permission.TASK_HOLD_ASSIGNMENT, PARTICIPANT).allowed()) {
      throw new TaskAssigneeNotEligibleException();
    }
  }
}
