package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.InvalidTaskTransitionException;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Mudar uma tarefa com a matriz de permissões real e substitutos que registram (TSK-03): a
 * permissão de que cada parte de um pedido precisa, antes e dentro da transação; a ordem de locks;
 * o projeto arquivado; o responsável julgado ao ser definido e ao reabrir; a precondição; nada
 * gravado para uma mudança que não muda nada; um evento de auditoria por tipo de mudança. O banco é
 * exercitado em {@code TaskUpdateIntegrationTest}.
 */
class DefaultUpdateTaskUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final IdentityId OTHER = new IdentityId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final TaskId TASK = TaskId.generate();
  private static final Instant AT = Instant.parse("2026-12-25T18:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<TenantRole> callerAtCommit = Optional.of(TenantRole.OWNER);
  private Optional<TenantRole> otherAtCommit = Optional.of(TenantRole.MEMBER);
  private IdentityId lockedOther;
  private boolean callerAssigned = true;
  private ProjectStatus projectStatus = ProjectStatus.ACTIVE;
  private TaskStatus taskStatus = TaskStatus.TODO;
  private IdentityId taskAssignee;
  private long storedVersion = 3;

  private final UpdateTaskUseCase update =
      new DefaultUpdateTaskUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
          new RecordingProjects(),
          new RecordingAssignments(),
          new RecordingTasks(),
          (LockMemberPairUseCase)
              query -> {
                lockedOther = query.other();
                events.add("lock memberships");
                return new LockedMemberPair(
                    callerAtCommit, query.other().equals(CALLER) ? callerAtCommit : otherAtCommit);
              },
          (RecordAuditEventUseCase) record -> events.add("audit " + record.action().code()));

  /**
   * Um MEMBER que envia um título, e um VIEWER que envia qualquer coisa, são recusados antes de
   * qualquer transação.
   */
  @Test
  void partsTheRoleNeverChangesAreRefusedBeforeAnyTransaction() {
    assertThatThrownBy(() -> update.execute(command(TenantRole.MEMBER, title("Novo"))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> update.execute(command(TenantRole.MEMBER, assignee(OTHER))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> update.execute(command(TenantRole.VIEWER, status(TaskStatus.DONE))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> update.execute(command(TenantRole.VIEWER, nothing())))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  /**
   * O MEMBER responsável muda a situação da própria tarefa; o mesmo MEMBER, numa tarefa de outra
   * pessoa, é recusado dentro da transação, com o papel travado ali.
   */
  @Test
  void aMemberMovesOnlyTheStatusOfItsOwnTask() {
    callerAtCommit = Optional.of(TenantRole.MEMBER);
    taskAssignee = CALLER;

    TaskDetails moved = update.execute(command(TenantRole.MEMBER, status(TaskStatus.IN_PROGRESS)));

    assertThat(moved.status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(moved.version()).isEqualTo(4);
    assertThat(events)
        .containsExactly(
            "begin",
            "lock project for share",
            "find task",
            "lock memberships",
            "update from 3",
            "audit task.status_changed",
            "commit");

    events.clear();
    taskAssignee = OTHER;
    assertThatThrownBy(() -> update.execute(command(TenantRole.MEMBER, status(TaskStatus.DONE))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).doesNotContain("update from 3").endsWith("rolled back");
  }

  /** Um evento por tipo de mudança, na ordem detalhes, situação, responsável. */
  @Test
  void oneEventPerKindOfChange() {
    otherAtCommit = Optional.of(TenantRole.MEMBER);
    taskStatus = TaskStatus.IN_PROGRESS;

    update.execute(
        new UpdateTaskCommand(
            access(TenantRole.OWNER),
            PROJECT,
            TASK,
            FieldChange.to("Revisado"),
            FieldChange.keep(),
            Optional.of(TaskStatus.DONE),
            FieldChange.to(OTHER),
            FieldChange.to(LocalDate.of(2027, 1, 31)),
            VersionCondition.anyOf(Set.of(3L))));

    assertThat(events)
        .containsSubsequence(
            "is participant",
            "update from 3",
            "audit task.updated",
            "audit task.completed",
            "audit task.assigned");
    assertThat(lockedOther).isEqualTo(OTHER);
  }

  /**
   * Um VIEWER é recusado como novo responsável, e como o responsável mantido de uma tarefa
   * reaberta.
   */
  @Test
  void aViewerNeverHoldsOpenWork() {
    otherAtCommit = Optional.of(TenantRole.VIEWER);
    assertThatThrownBy(() -> update.execute(command(TenantRole.OWNER, assignee(OTHER))))
        .isInstanceOf(TaskAssigneeNotEligibleException.class);

    taskStatus = TaskStatus.DONE;
    taskAssignee = OTHER;
    assertThatThrownBy(
            () -> update.execute(command(TenantRole.OWNER, status(TaskStatus.IN_PROGRESS))))
        .isInstanceOf(TaskAssigneeNotEligibleException.class);
    assertThat(lockedOther).as("the kept assignee's membership is locked").isEqualTo(OTHER);

    events.clear();
    TaskDetails reopened =
        update.execute(
            new UpdateTaskCommand(
                access(TenantRole.OWNER),
                PROJECT,
                TASK,
                FieldChange.keep(),
                FieldChange.keep(),
                Optional.of(TaskStatus.IN_PROGRESS),
                FieldChange.to(null),
                FieldChange.keep(),
                VersionCondition.anyOf(Set.of(3L))));
    assertThat(reopened.assignee()).as("reopened without the VIEWER, in one request").isEmpty();
    assertThat(events).contains("audit task.reopened", "audit task.unassigned");
  }

  /**
   * Uma tarefa encerrada mantém o responsável quando só os detalhes dela mudam: o histórico não é
   * julgado.
   */
  @Test
  void aFinishedTaskKeepsAViewerAssigneeWhenOnlyDetailsChange() {
    otherAtCommit = Optional.of(TenantRole.VIEWER);
    taskStatus = TaskStatus.DONE;
    taskAssignee = OTHER;

    TaskDetails revised = update.execute(command(TenantRole.OWNER, title("Arquivo final")));

    assertThat(revised.assignee()).contains(OTHER);
    assertThat(lockedOther).isEqualTo(CALLER);
  }

  /** A ordem das recusas dentro da transação: arquivado, transição e depois precondição. */
  @Test
  void archivedThenTransitionThenPrecondition() {
    projectStatus = ProjectStatus.ARCHIVED;
    assertThatThrownBy(() -> update.execute(command(TenantRole.OWNER, status(TaskStatus.DONE))))
        .isInstanceOf(ProjectArchivedException.class);

    projectStatus = ProjectStatus.ACTIVE;
    assertThatThrownBy(() -> update.execute(command(TenantRole.OWNER, status(TaskStatus.DONE))))
        .isInstanceOf(InvalidTaskTransitionException.class);

    storedVersion = 4;
    assertThatThrownBy(
            () -> update.execute(command(TenantRole.OWNER, status(TaskStatus.IN_PROGRESS))))
        .isInstanceOf(StaleTaskVersionException.class);
    assertThat(events).doesNotContain("update from 3", "update from 4");
  }

  /** Um pedido que não muda nada não grava nem registra nada, e mesmo assim confere a versão. */
  @Test
  void aChangeThatChangesNothingWritesNothing() {
    TaskDetails same = update.execute(command(TenantRole.OWNER, status(TaskStatus.TODO)));

    assertThat(same.version()).isEqualTo(3);
    assertThat(events).noneMatch(event -> event.startsWith("update") || event.startsWith("audit"));
  }

  // --------------------------------------------------------------------------------------- pedidos

  private record Part(
      FieldChange<String> title, Optional<TaskStatus> status, FieldChange<IdentityId> assignee) {}

  private static Part title(String value) {
    return new Part(FieldChange.to(value), Optional.empty(), FieldChange.keep());
  }

  private static Part status(TaskStatus value) {
    return new Part(FieldChange.keep(), Optional.of(value), FieldChange.keep());
  }

  private static Part assignee(IdentityId value) {
    return new Part(FieldChange.keep(), Optional.empty(), FieldChange.to(value));
  }

  private static Part nothing() {
    return new Part(FieldChange.keep(), Optional.empty(), FieldChange.keep());
  }

  private static UpdateTaskCommand command(TenantRole role, Part part) {
    return new UpdateTaskCommand(
        access(role),
        PROJECT,
        TASK,
        part.title(),
        FieldChange.keep(),
        part.status(),
        part.assignee(),
        FieldChange.keep(),
        VersionCondition.anyOf(Set.of(3L)));
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, CALLER), role);
  }

  // ----------------------------------------------------------------------------------- substitutos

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
      throw new AssertionError("Changing a task never runs a read-only transaction");
    }
  }

  private final class RecordingProjects implements ProjectRevisions {

    @Override
    public Optional<LockedProject> lockForChange(
        TenantId tenantId, ProjectId projectId, IdentityId changer) {
      throw new AssertionError("Changing a task never locks the project for update");
    }

    @Override
    public Optional<LockedProject> lockAgainstArchive(
        TenantId tenantId, ProjectId projectId, IdentityId writer) {
      events.add("lock project for share");
      Project stored =
          Project.stored(
              tenantId,
              projectId,
              ProjectName.of("Projeto"),
              Optional.empty(),
              projectStatus,
              CALLER);
      return Optional.of(new LockedProject(stored, 0, AT, AT, callerAssigned));
    }

    @Override
    public Optional<Revision> revise(Project revised, long readVersion) {
      throw new AssertionError("Changing a task never revises the project");
    }

    @Override
    public Optional<Revision> archive(Project archived, long readVersion) {
      throw new AssertionError("Changing a task never archives the project");
    }
  }

  private final class RecordingAssignments implements ProjectAssignments {

    @Override
    public boolean isParticipant(TenantId tenantId, ProjectId projectId, IdentityId member) {
      events.add("is participant");
      return true;
    }

    @Override
    public boolean assign(TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Changing a task assigns no participant");
    }

    @Override
    public boolean unassign(TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Changing a task removes no participant");
    }

    @Override
    public List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Changing a task removes no participant");
    }

    @Override
    public List<ProjectMember> members(
        TenantId tenantId, ProjectId projectId, PageRequest<IdentityId> page) {
      throw new AssertionError("Changing a task lists no participant");
    }
  }

  private final class RecordingTasks implements TaskStore {

    @Override
    public StoredTask insert(Task task) {
      throw new AssertionError("Changing a task inserts none");
    }

    @Override
    public Optional<StoredTask> find(TenantId tenantId, TaskId taskId) {
      events.add("find task");
      Task task =
          Task.stored(
              tenantId,
              taskId,
              PROJECT,
              TaskTitle.of("Tarefa"),
              Optional.empty(),
              taskStatus,
              Optional.ofNullable(taskAssignee),
              Optional.empty(),
              CALLER);
      return Optional.of(new StoredTask(task, storedVersion, AT, AT));
    }

    @Override
    public Optional<Revision> update(Task changed, long readVersion) {
      events.add("update from " + readVersion);
      return Optional.of(new Revision(readVersion + 1, AT.plusSeconds(1)));
    }

    @Override
    public List<TaskId> unassignInProject(
        TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Changing a task unassigns no participant's tasks");
    }

    @Override
    public List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Changing a task unassigns no participant's tasks");
    }

    @Override
    public List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Changing a task unassigns no participant's tasks");
    }
  }
}
