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
 * Quem pode ser responsável por uma tarefa (FR-TSK-03, TSK-03), numa definição só para criar,
 * atribuir e reabrir: uma membership ativa (senão, {@code 422 task.assignee_not_participant}), uma
 * participação no projeto da tarefa (o mesmo código) e um papel que a matriz de permissões deixa
 * ser responsável por tarefas ({@code TASK_HOLD_ASSIGNMENT}; {@code 422 task.assignee_not_eligible}
 * para um VIEWER).
 *
 * <p>Tem de rodar dentro da transação de quem grava, com a membership do responsável já travada
 * {@code FOR SHARE} e o projeto travado contra mudanças de participantes, para nem o papel nem a
 * participação poderem mudar antes da confirmação. O banco confere a participação mais uma vez
 * ({@code tasks_assignee_fkey}); o papel, ele não tem como ver.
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
   * @param lockedRole o papel do responsável, como travado; vazio quando ele não tem membership
   *     ativa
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
