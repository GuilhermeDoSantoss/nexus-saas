package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * An archived project's tasks, end to end ({@code TSK-04}, GOV-05): every business operation on
 * them is refused with {@code 409 project.archived} and leaves them as they were; reading still
 * works; a demotion to VIEWER does not touch them; and the only write that still reaches them is
 * the departure of their assignee from the organization, which referential integrity forces ({@code
 * tasks_assignee_fkey}) and which is audited. Everything goes through the real use cases, on
 * PostgreSQL, as the runtime role.
 */
@IntegrationTest
class TaskArchivedProjectIntegrationTest {

  @Autowired private CreateProjectUseCase createProject;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private AssignProjectMemberUseCase assignMember;
  @Autowired private UnassignProjectMemberUseCase unassignMember;
  @Autowired private CreateTaskUseCase createTask;
  @Autowired private UpdateTaskUseCase update;
  @Autowired private ListTasksUseCase list;
  @Autowired private GetTaskUseCase get;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity colleague;
  private ProjectId project;
  private TaskId open;
  private TaskId finished;

  /**
   * A project with a MANAGER, two MEMBERs, an open task held by the first MEMBER and a finished
   * one, then archived by its OWNER.
   */
  @BeforeEach
  void anArchivedProjectWithTasks() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Arquivado tarefas");
    owner = person("owner", MembershipRole.OWNER);
    manager = person("manager", MembershipRole.MANAGER);
    member = person("member", MembershipRole.MEMBER);
    colleague = person("colleague", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Encerrado", null))
            .id();
    for (AuthenticatedIdentity participant : List.of(manager, member, colleague)) {
      assignMember.execute(
          new ProjectMemberCommand(resolver.resolve(owner, a), project, participant.identityId()));
    }
    open = task("Aberta", Optional.of(member.identityId()));
    finished = task("Concluída", Optional.of(member.identityId()));
    execute("update public.tasks set status = 'DONE' where id = ?", finished.value());
    archive.execute(
        new ArchiveProjectCommand(
            resolver.resolve(owner, a), project, VersionCondition.anyOf(Set.of(0L))));
  }

  /** Reading still works, for every reader of the project. */
  @Test
  void archivedTasksAreStillRead() {
    for (AuthenticatedIdentity reader : List.of(owner, manager, member)) {
      assertThat(
              list.execute(
                      new ListTasksQuery(
                          resolver.resolve(reader, a),
                          project,
                          TaskFilter.none(),
                          PageRequest.first(10)))
                  .items())
          .extracting(TaskDetails::id)
          .containsExactlyInAnyOrder(open, finished);
      assertThat(get.execute(new GetTaskQuery(resolver.resolve(reader, a), project, open)).title())
          .isEqualTo("Aberta");
    }
  }

  /**
   * Every business operation is refused with 409 and changes nothing: creating a task, changing
   * each part of one (details, due date, status, assignee, removing the assignee), whoever asks
   * among those who could on an active project, and removing a participant.
   */
  @Test
  void everyBusinessOperationIsRefused() throws SQLException {
    String before = state();

    assertThatThrownBy(() -> task("Nova", Optional.empty()))
        .isInstanceOf(ProjectArchivedException.class);
    List<Consumer<AuthenticatedIdentity>> changes =
        List.of(
            caller -> change(caller, open, FieldChange.to("Renomeada"), Optional.empty(), keep()),
            caller ->
                update.execute(
                    new UpdateTaskCommand(
                        resolver.resolve(caller, a),
                        project,
                        open,
                        FieldChange.keep(),
                        FieldChange.keep(),
                        Optional.empty(),
                        FieldChange.keep(),
                        FieldChange.to(LocalDate.of(2027, 6, 30)),
                        VersionCondition.anyOf(Set.of(0L)))),
            caller ->
                change(
                    caller, open, FieldChange.keep(), Optional.of(TaskStatus.IN_PROGRESS), keep()),
            caller ->
                change(
                    caller,
                    finished,
                    FieldChange.keep(),
                    Optional.of(TaskStatus.IN_PROGRESS),
                    keep()),
            caller ->
                change(
                    caller,
                    open,
                    FieldChange.keep(),
                    Optional.empty(),
                    FieldChange.to(colleague.identityId())),
            caller ->
                change(caller, open, FieldChange.keep(), Optional.empty(), FieldChange.to(null)));
    for (AuthenticatedIdentity caller : List.of(owner, manager)) {
      for (Consumer<AuthenticatedIdentity> attempt : changes) {
        assertThatThrownBy(() -> attempt.accept(caller))
            .isInstanceOf(ProjectArchivedException.class);
      }
    }
    assertThatThrownBy(() ->
            change(member, open, FieldChange.keep(), Optional.of(TaskStatus.IN_PROGRESS), keep()))
        .as("the responsible MEMBER too")
        .isInstanceOf(ProjectArchivedException.class);
    assertThatThrownBy(() ->
            unassignMember.execute(
                new ProjectMemberCommand(resolver.resolve(owner, a), project, member.identityId())))
        .isInstanceOf(ProjectArchivedException.class);

    assertThat(state()).isEqualTo(before);
    assertThat(taskActions()).as("no event of a refused operation").containsOnly("task.created");
  }

  /** A demotion to VIEWER leaves the archived project's tasks with their assignee. */
  @Test
  void aDemotionLeavesArchivedTasksUntouched() throws SQLException {
    String before = state();

    changeRole.execute(
        new ChangeMemberRoleCommand(
            resolver.resolve(owner, a), member.identityId(), MembershipRole.VIEWER));

    assertThat(state()).isEqualTo(before);
  }

  /**
   * The departure of the assignee from the organization is the one write that still reaches an
   * archived project's tasks: both lose the assignee, each audited with the OWNER as actor, and the
   * participation goes; title, status and dates stay.
   */
  @Test
  void theDepartureOfTheAssigneeIsTheOnlyWriteThatReachesThem() throws SQLException {
    removeMember.execute(new RemoveMemberCommand(resolver.resolve(owner, a), member.identityId()));

    assertThat(
            text(
                "select title || '|' || status || '|' || coalesce(assignee_identity_id::text, '-')"
                    + " from public.tasks where project_id = ? order by title",
                project.value()))
        .containsExactly("Aberta|TODO|-", "Concluída|DONE|-");
    assertThat(
            text(
                "select actor_identity_id::text from public.audit_events where tenant_id = ?"
                    + " and action = 'task.unassigned'",
                a.value()))
        .containsExactly(owner.identityId().toString(), owner.identityId().toString());
    assertThat(
            text(
                "select count(*)::text from public.project_members where project_id = ?"
                    + " and identity_id = ?",
                project.value(),
                member.identityId().value()))
        .containsExactly("0");
  }

  // ------------------------------------------------------------------------------ helpers

  private static FieldChange<IdentityId> keep() {
    return FieldChange.keep();
  }

  private TaskId task(String title, Optional<IdentityId> assignee) {
    return createTask
        .execute(
            new CreateTaskCommand(
                resolver.resolve(owner, a), project, title, null, assignee, Optional.empty()))
        .id();
  }

  private void change(
      AuthenticatedIdentity caller,
      TaskId task,
      FieldChange<String> title,
      Optional<TaskStatus> status,
      FieldChange<IdentityId> assignee) {
    update.execute(
        new UpdateTaskCommand(
            resolver.resolve(caller, a),
            project,
            task,
            title,
            FieldChange.keep(),
            status,
            assignee,
            FieldChange.keep(),
            VersionCondition.anyOf(Set.of(0L, 1L))));
  }

  // Every field of the project's tasks and its participations, in a stable order.
  private String state() throws SQLException {
    return String.join(
            "\n",
            text(
                "select t::text from public.tasks t where project_id = ? order by id",
                project.value()))
        + "\n"
        + String.join(
            ",",
            text(
                "select identity_id::text from public.project_members where project_id = ?"
                    + " order by 1",
                project.value()));
  }

  private List<String> taskActions() throws SQLException {
    return text(
        "select distinct action from public.audit_events where tenant_id = ?"
            + " and resource_type = 'task'",
        a.value());
  }

  private AuthenticatedIdentity person(String label, MembershipRole role) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(a, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static void execute(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      List<String> values = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          values.add(rows.getString(1));
        }
      }
      return values;
    }
  }
}
