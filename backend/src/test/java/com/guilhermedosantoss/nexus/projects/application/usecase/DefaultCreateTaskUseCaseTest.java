package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.InvalidTaskTitleException;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Criar uma tarefa com a matriz de permissões real e substitutos que registram (TSK-02): a ordem de
 * locks (o projeto, compartilhado, e depois o par de memberships), o que é recusado antes de
 * qualquer transação, a decisão com o papel travado, o projeto arquivado, a elegibilidade do
 * responsável, e o evento de auditoria por último. O comportamento do banco está provado em {@code
 * TaskCreationAndReadingIntegrationTest}.
 */
class DefaultCreateTaskUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final IdentityId ASSIGNEE = new IdentityId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final Instant AT = Instant.parse("2026-12-25T18:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<TenantRole> callerAtCommit = Optional.of(TenantRole.OWNER);
  private Optional<TenantRole> assigneeAtCommit = Optional.of(TenantRole.MEMBER);
  private boolean callerAssigned = true;
  private boolean assigneeParticipates = true;
  private ProjectStatus status = ProjectStatus.ACTIVE;

  private final CreateTaskUseCase create =
      new DefaultCreateTaskUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
          new RecordingProjects(),
          new RecordingAssignments(),
          new RecordingTasks(),
          (LockMemberPairUseCase)
              query -> {
                events.add("lock memberships " + query.other().equals(CALLER));
                return new LockedMemberPair(callerAtCommit, assigneeAtCommit);
              },
          (LockMembershipRoleUseCase)
              context -> {
                throw new AssertionError("Task creation locks the pair, not the caller alone");
              },
          (RecordAuditEventUseCase) record -> events.add("audit " + record.action().code()));

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN", "MANAGER"})
  void anAllowedRoleCreatesInTheLockOrderAndAuditsLast(TenantRole role) {
    callerAtCommit = Optional.of(role);

    TaskDetails created =
        create.execute(command(role, Optional.of(ASSIGNEE), Optional.of(LocalDate.of(2027, 1, 5))));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock project for share",
            "lock memberships false",
            "is participant",
            "insert",
            "audit task.created",
            "commit");
    assertThat(created.status()).isEqualTo(TaskStatus.TODO);
    assertThat(created.assignee()).contains(ASSIGNEE);
    assertThat(created.dueDate()).contains(LocalDate.of(2027, 1, 5));
    assertThat(created.createdBy()).isEqualTo(CALLER);
    assertThat(created.version()).isZero();
  }

  @Test
  void withoutAnAssigneeOnlyTheCallersMembershipIsLockedAndNoParticipationIsAsked() {
    create.execute(command(TenantRole.OWNER, Optional.empty(), Optional.empty()));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock project for share",
            "lock memberships true",
            "insert",
            "audit task.created",
            "commit");
  }

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MEMBER", "VIEWER"})
  void aRoleThatCreatesNoTaskIsRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> create.execute(command(role, Optional.empty(), Optional.empty())))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void anInvalidTitleIsRefusedBeforeAnyTransaction() {
    assertThatThrownBy(() ->
            create.execute(
                new CreateTaskCommand(
                    access(TenantRole.OWNER),
                    PROJECT,
                    "   ",
                    null,
                    Optional.empty(),
                    Optional.empty())))
        .isInstanceOf(InvalidTaskTitleException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void theLockedRoleDecides() {
    callerAssigned = false;
    callerAtCommit = Optional.of(TenantRole.MANAGER);
    assertThatThrownBy(
            () -> create.execute(command(TenantRole.MANAGER, Optional.empty(), Optional.empty())))
        .isInstanceOf(ProjectNotFoundException.class);

    callerAssigned = true;
    callerAtCommit = Optional.of(TenantRole.MEMBER);
    assertThatThrownBy(
            () -> create.execute(command(TenantRole.MANAGER, Optional.empty(), Optional.empty())))
        .isInstanceOf(PermissionDeniedException.class);

    callerAtCommit = Optional.empty();
    assertThatThrownBy(
            () -> create.execute(command(TenantRole.MANAGER, Optional.empty(), Optional.empty())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(events).doesNotContain("insert");
  }

  @Test
  void anArchivedProjectRefusesAfterTheAuthorization() {
    status = ProjectStatus.ARCHIVED;

    assertThatThrownBy(
            () -> create.execute(command(TenantRole.OWNER, Optional.empty(), Optional.empty())))
        .isInstanceOf(ProjectArchivedException.class);
    assertThat(events).doesNotContain("insert").endsWith("rolled back");
  }

  @Test
  void anAssigneeMustBeAnActiveParticipant() {
    assigneeParticipates = false;
    assertThatThrownBy(() ->
            create.execute(command(TenantRole.OWNER, Optional.of(ASSIGNEE), Optional.empty())))
        .isInstanceOf(TaskAssigneeNotParticipantException.class);

    assigneeParticipates = true;
    assigneeAtCommit = Optional.empty();
    assertThatThrownBy(() ->
            create.execute(command(TenantRole.OWNER, Optional.of(ASSIGNEE), Optional.empty())))
        .isInstanceOf(TaskAssigneeNotParticipantException.class)
        .satisfies(refused ->
            assertThat(((TaskAssigneeNotParticipantException) refused).code().value())
                .isEqualTo("task.assignee_not_participant"));
    assertThat(events).doesNotContain("insert");
  }

  /**
   * Um participante cujo papel não pode ter tarefas (VIEWER) é recusado como responsável (TSK-03).
   */
  @Test
  void aViewerParticipantCannotBeTheAssignee() {
    assigneeAtCommit = Optional.of(TenantRole.VIEWER);

    assertThatThrownBy(() ->
            create.execute(command(TenantRole.OWNER, Optional.of(ASSIGNEE), Optional.empty())))
        .isInstanceOf(TaskAssigneeNotEligibleException.class);
    assertThat(events).contains("is participant").doesNotContain("insert");
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, CALLER), role);
  }

  private static CreateTaskCommand command(
      TenantRole role, Optional<IdentityId> assignee, Optional<LocalDate> due) {
    return new CreateTaskCommand(access(role), PROJECT, "Planejar", null, assignee, due);
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      events.add("begin");
      try {
        T result = work.get();
        events.add("commit");
        return result;
      } catch (RuntimeException failure) {
        events.add("rolled back");
        throw failure;
      }
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      throw new AssertionError("Creating a task never runs a read-only transaction");
    }
  }

  private final class RecordingProjects implements ProjectRevisions {

    @Override
    public Optional<LockedProject> lockForChange(
        TenantId tenantId, ProjectId projectId, IdentityId changer) {
      throw new AssertionError("Creating a task never locks the project for update");
    }

    @Override
    public Optional<LockedProject> lockAgainstArchive(
        TenantId tenantId, ProjectId projectId, IdentityId writer) {
      events.add("lock project for share");
      Project stored =
          Project.stored(
              tenantId, projectId, ProjectName.of("Projeto"), Optional.empty(), status, CALLER);
      return Optional.of(new LockedProject(stored, 0, AT, AT, callerAssigned));
    }

    @Override
    public Optional<Revision> revise(Project revised, long readVersion) {
      throw new AssertionError("Creating a task never revises the project");
    }

    @Override
    public Optional<Revision> archive(Project archived, long readVersion) {
      throw new AssertionError("Creating a task never archives the project");
    }
  }

  private final class RecordingAssignments implements ProjectAssignments {

    @Override
    public boolean isParticipant(TenantId tenantId, ProjectId projectId, IdentityId member) {
      events.add("is participant");
      return assigneeParticipates;
    }

    @Override
    public boolean assign(TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Creating a task assigns no participant");
    }

    @Override
    public boolean unassign(TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Creating a task removes no participant");
    }

    @Override
    public List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Creating a task removes no participant");
    }

    @Override
    public List<ProjectMember> members(
        TenantId tenantId, ProjectId projectId, PageRequest<IdentityId> page) {
      throw new AssertionError("Creating a task lists no participant");
    }
  }

  private final class RecordingTasks implements TaskStore {

    @Override
    public StoredTask insert(Task task) {
      events.add("insert");
      return new StoredTask(task, 0, AT, AT);
    }

    @Override
    public Optional<StoredTask> find(TenantId tenantId, TaskId taskId) {
      throw new AssertionError("Creating a task reads none");
    }

    @Override
    public Optional<Revision> update(Task changed, long readVersion) {
      throw new AssertionError("Creating a task changes none");
    }

    @Override
    public List<TaskId> unassignInProject(
        TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Creating a task unassigns none");
    }

    @Override
    public List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Creating a task unassigns none");
    }

    @Override
    public List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Creating a task unassigns none");
    }
  }
}
