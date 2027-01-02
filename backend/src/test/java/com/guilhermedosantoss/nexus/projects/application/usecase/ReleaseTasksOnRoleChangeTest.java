package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Quais mudanças de papel liberam as tarefas abertas de um membro (TSK-03), decidido pela matriz
 * real: só a mudança de um papel que pode ter tarefas para um que não pode (VIEWER). Cada tarefa
 * liberada vai para a auditoria com o administrador como autor; uma promoção não libera nem devolve
 * nada.
 */
class ReleaseTasksOnRoleChangeTest {

  private static final TenantContext ADMIN =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private static final IdentityId MEMBER = new IdentityId(UUID.randomUUID());
  private static final List<TaskId> OPEN = List.of(TaskId.generate(), TaskId.generate());

  private final List<String> calls = new ArrayList<>();
  private final List<AuditRecord> audit = new ArrayList<>();
  private final ReleaseTasksOnRoleChange handler =
      new ReleaseTasksOnRoleChange(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()), new Tasks(), audit::add);

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN", "MANAGER", "MEMBER"})
  void aDemotionToViewerReleasesTheOpenTasks(TenantRole previous) {
    handler.roleChanged(ADMIN, MEMBER, previous, TenantRole.VIEWER);

    assertThat(calls).containsExactly("open in active projects of " + MEMBER);
    assertThat(audit)
        .extracting(record -> record.action().code(), AuditRecord::resourceId)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("task.unassigned", OPEN.get(0).toString()),
            org.assertj.core.groups.Tuple.tuple("task.unassigned", OPEN.get(1).toString()));
    assertThat(audit).allMatch(record -> record.context().equals(ADMIN));
  }

  @Test
  void changesBetweenRolesThatHoldTasksAndPromotionsReleaseNothing() {
    handler.roleChanged(ADMIN, MEMBER, TenantRole.MEMBER, TenantRole.MANAGER);
    handler.roleChanged(ADMIN, MEMBER, TenantRole.OWNER, TenantRole.ADMIN);
    handler.roleChanged(ADMIN, MEMBER, TenantRole.VIEWER, TenantRole.MEMBER);

    assertThat(calls).isEmpty();
    assertThat(audit).isEmpty();
  }

  private final class Tasks implements TaskStore {

    @Override
    public List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member) {
      calls.add("open in active projects of " + member);
      return OPEN;
    }

    @Override
    public StoredTask insert(Task task) {
      throw new AssertionError("not used");
    }

    @Override
    public Optional<StoredTask> find(TenantId tenantId, TaskId taskId) {
      throw new AssertionError("not used");
    }

    @Override
    public Optional<Revision> update(Task changed, long readVersion) {
      throw new AssertionError("not used");
    }

    @Override
    public List<TaskId> unassignInProject(
        TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("not used");
    }

    @Override
    public List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      throw new AssertionError("not used");
    }
  }
}
