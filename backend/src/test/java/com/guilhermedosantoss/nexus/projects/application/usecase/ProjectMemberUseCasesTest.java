package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Incluir e remover participantes do projeto, e a limpeza na saída da organização, com a matriz de
 * permissões real e substitutos que registram (PRJ-05): a ordem de locks (o projeto e depois o par
 * de memberships), o que é recusado antes de qualquer transação, a decisão com o papel travado, o
 * projeto arquivado, a elegibilidade do alvo, e auditoria só numa mudança efetiva. O comportamento
 * do banco está provado em {@code ProjectParticipantsIntegrationTest}.
 */
class ProjectMemberUseCasesTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final IdentityId TARGET = new IdentityId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final TaskId TASK = TaskId.generate();
  private static final Instant AT = Instant.parse("2026-12-25T12:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<TenantRole> callerAtCommit = Optional.of(TenantRole.OWNER);
  private Optional<TenantRole> targetAtCommit = Optional.of(TenantRole.MEMBER);
  private boolean callerAssigned = true;
  private ProjectStatus status = ProjectStatus.ACTIVE;
  private boolean rowChanges = true;
  private List<TaskId> tasksOfTarget = List.of();

  private final PermissionGuard guard = new DefaultPermissionGuard(RolePermissionMatrix.standard());
  private final RecordAuditEventUseCase audit =
      record -> events.add("audit " + record.action().code() + " " + record.resourceId());
  private final LockMemberPairUseCase memberPair =
      query -> {
        events.add("lock memberships");
        return new LockedMemberPair(callerAtCommit, targetAtCommit);
      };
  private final LockMembershipRoleUseCase unusedRole =
      context -> {
        throw new AssertionError("Member administration locks the pair, not the caller alone");
      };

  private final AssignProjectMemberUseCase assign =
      new DefaultAssignProjectMemberUseCase(
          guard,
          new RecordingRunner(),
          new RecordingRevisions(),
          new RecordingAssignments(),
          memberPair,
          unusedRole,
          audit);
  private final UnassignProjectMemberUseCase unassign =
      new DefaultUnassignProjectMemberUseCase(
          guard,
          new RecordingRunner(),
          new RecordingRevisions(),
          new RecordingAssignments(),
          new RecordingTasks(),
          memberPair,
          unusedRole,
          audit);

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN", "MANAGER"})
  void anAllowedRoleAssignsInTheLockOrderAndAuditsOnce(TenantRole role) {
    callerAtCommit = Optional.of(role);

    assign.execute(command(role));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock project",
            "lock memberships",
            "assign",
            "audit project.member_assigned " + PROJECT + ":" + TARGET,
            "commit");
  }

  /**
   * GOV-05: as tarefas do participante perdem o responsável primeiro, cada uma com o evento de
   * auditoria dela, e depois a participação sai; a foreign key para project_members recusaria a
   * outra ordem.
   */
  @Test
  void unassigningAParticipantUnassignsItsTasksFirstAndAuditsEach() {
    tasksOfTarget = List.of(TASK);

    unassign.execute(command(TenantRole.OWNER));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock project",
            "lock memberships",
            "unassign tasks",
            "audit task.unassigned " + TASK,
            "unassign",
            "audit project.member_unassigned " + PROJECT + ":" + TARGET,
            "commit");
  }

  @Test
  void anExistingAssignmentIsNotAuditedAgain() {
    rowChanges = false;

    assign.execute(command(TenantRole.OWNER));
    unassign.execute(command(TenantRole.OWNER));

    assertThat(events).noneMatch(event -> event.startsWith("audit"));
  }

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MEMBER", "VIEWER"})
  void aRoleThatManagesNoMembersIsRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> assign.execute(command(role)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> unassign.execute(command(role)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void theLockedRoleDecides() {
    callerAssigned = false;
    callerAtCommit = Optional.of(TenantRole.MANAGER);
    assertThatThrownBy(() -> assign.execute(command(TenantRole.MANAGER)))
        .isInstanceOf(ProjectNotFoundException.class);

    callerAssigned = true;
    callerAtCommit = Optional.of(TenantRole.MEMBER);
    assertThatThrownBy(() -> assign.execute(command(TenantRole.MANAGER)))
        .isInstanceOf(PermissionDeniedException.class);

    callerAtCommit = Optional.empty();
    assertThatThrownBy(() -> unassign.execute(command(TenantRole.MANAGER)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(events).doesNotContain("assign", "unassign");
  }

  @Test
  void anArchivedProjectRefusesBothAfterTheAuthorization() {
    status = ProjectStatus.ARCHIVED;

    assertThatThrownBy(() -> assign.execute(command(TenantRole.OWNER)))
        .isInstanceOf(ProjectArchivedException.class);
    assertThatThrownBy(() -> unassign.execute(command(TenantRole.OWNER)))
        .isInstanceOf(ProjectArchivedException.class);
    assertThat(events).doesNotContain("assign", "unassign");
  }

  @Test
  void onlyAnActiveMemberCanBeAssignedButAnyoneCanBeUnassigned() {
    targetAtCommit = Optional.empty();

    assertThatThrownBy(() -> assign.execute(command(TenantRole.OWNER)))
        .isInstanceOf(ProjectMemberNotFoundException.class);
    unassign.execute(command(TenantRole.OWNER));

    assertThat(events).doesNotContain("assign").contains("unassign");
  }

  @Test
  void aDepartureRemovesEveryAssignmentAndAuditsEachProject() {
    ProjectId other = ProjectId.generate();
    List<String> audited = new ArrayList<>();
    ProjectAssignments everywhere =
        new RecordingAssignments() {
          @Override
          public List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member) {
            assertThat(member).isEqualTo(TARGET);
            return List.of(PROJECT, other);
          }
        };

    tasksOfTarget = List.of(TASK);

    new ReleaseAssignmentsOnMembershipEnd(
            everywhere, new RecordingTasks(), record -> audited.add(record.resourceId()))
        .membershipEnded(new TenantContext(TENANT, CALLER), TARGET);

    // As tarefas primeiro: sem isso, a foreign key para project_members recusa a remoção.
    assertThat(audited)
        .containsExactly(TASK.toString(), PROJECT + ":" + TARGET, other + ":" + TARGET);
  }

  private static ProjectMemberCommand command(TenantRole role) {
    return new ProjectMemberCommand(
        new TenantAccess(new TenantContext(TENANT, CALLER), role), PROJECT, TARGET);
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
      throw new AssertionError("Changing members never runs a read-only transaction");
    }
  }

  private final class RecordingRevisions implements ProjectRevisions {

    @Override
    public Optional<LockedProject> lockForChange(
        TenantId tenantId, ProjectId projectId, IdentityId changer) {
      events.add("lock project");
      Project stored =
          Project.stored(
              tenantId, projectId, ProjectName.of("Equipe"), Optional.empty(), status, CALLER);
      return Optional.of(new LockedProject(stored, 0, AT, AT, callerAssigned));
    }

    @Override
    public Optional<LockedProject> lockAgainstArchive(
        TenantId tenantId, ProjectId projectId, IdentityId writer) {
      throw new AssertionError("Member administration never locks the project for share");
    }

    @Override
    public Optional<Revision> revise(Project revised, long readVersion) {
      throw new AssertionError("Member administration never revises the project");
    }

    @Override
    public Optional<Revision> archive(Project archived, long readVersion) {
      throw new AssertionError("Member administration never archives the project");
    }
  }

  private class RecordingAssignments implements ProjectAssignments {

    @Override
    public boolean assign(TenantId tenantId, ProjectId projectId, IdentityId member) {
      events.add("assign");
      return rowChanges;
    }

    @Override
    public boolean unassign(TenantId tenantId, ProjectId projectId, IdentityId member) {
      events.add("unassign");
      return rowChanges;
    }

    @Override
    public List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Only a departure removes every assignment");
    }

    @Override
    public boolean isParticipant(TenantId tenantId, ProjectId projectId, IdentityId member) {
      throw new AssertionError("Member administration asks no participation directly");
    }

    @Override
    public List<ProjectMember> members(
        TenantId tenantId, ProjectId projectId, PageRequest<IdentityId> page) {
      throw new AssertionError("Changing members lists nothing");
    }
  }

  // Deixa as tarefas do alvo sem responsável, como faria o armazenamento, e registra o passo.
  private final class RecordingTasks implements TaskStore {

    @Override
    public StoredTask insert(Task task) {
      throw new AssertionError("Member administration creates no task");
    }

    @Override
    public Optional<StoredTask> find(TenantId tenantId, TaskId taskId) {
      throw new AssertionError("Member administration reads no task");
    }

    @Override
    public Optional<Revision> update(Task changed, long readVersion) {
      throw new AssertionError("Member administration changes no task directly");
    }

    @Override
    public List<TaskId> unassignInProject(
        TenantId tenantId, ProjectId projectId, IdentityId member) {
      events.add("unassign tasks");
      return tasksOfTarget;
    }

    @Override
    public List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member) {
      return tasksOfTarget;
    }

    @Override
    public List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member) {
      throw new AssertionError("Member administration changes no role");
    }
  }
}
