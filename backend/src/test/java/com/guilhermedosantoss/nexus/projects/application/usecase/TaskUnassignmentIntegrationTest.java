package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The tasks a participant leaves behind (GOV-05, TSK-01) on PostgreSQL: removing a participant from
 * a project, or a member from the organization, unassigns every one of its tasks in the same
 * transaction, each audited as {@code task.unassigned}, archived projects included for a departure;
 * the task, its status and its history stay. A failure rolls everything back.
 */
@IntegrationTest
class TaskUnassignmentIntegrationTest {

  @Autowired private UnassignProjectMemberUseCase unassign;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private TaskStore tasks;
  @Autowired private ProjectRevisions revisions;
  @Autowired private ProjectAssignments assignments;
  @Autowired private LockMemberPairUseCase memberPair;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity colleague;
  private ProjectId project;
  private ProjectId other;

  @BeforeEach
  void aMemberWithTasksInTwoProjects() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Saída com tarefas");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    member = person("member", MembershipRole.MEMBER);
    colleague = person("colleague", MembershipRole.MEMBER);
    project = ProjectFixture.project(a, owner.identityId(), "Principal", Instant.now());
    other = ProjectFixture.project(a, owner.identityId(), "Outro", Instant.now());
    for (ProjectId target : List.of(project, other)) {
      ProjectFixture.assign(a, target, member.identityId());
      ProjectFixture.assign(a, target, colleague.identityId());
    }
  }

  /**
   * Removing a participant from one project unassigns its tasks there, each with an event naming
   * the administrator; its tasks in another project and a colleague's tasks stay as they were. The
   * unassigned task keeps its status and title, and its version moves once.
   */
  @Test
  void removingAParticipantUnassignsItsTasksInThatProjectOnly() throws SQLException {
    TaskId first = task(project, member, "Primeira");
    TaskId second = task(project, member, "Segunda");
    TaskId elsewhere = task(other, member, "Em outro projeto");
    TaskId colleagues = task(project, colleague, "Da colega");
    start(first);

    unassign.execute(
        new ProjectMemberCommand(resolver.resolve(admin, a), project, member.identityId()));

    assertThat(stored(first)).isEqualTo("Primeira|IN_PROGRESS|-|2");
    assertThat(stored(second)).isEqualTo("Segunda|TODO|-|1");
    assertThat(stored(elsewhere)).isEqualTo("Em outro projeto|TODO|" + member.identityId() + "|0");
    assertThat(stored(colleagues)).isEqualTo("Da colega|TODO|" + colleague.identityId() + "|0");
    assertThat(actorsOfUnassignment(first)).containsExactly(admin.identityId().toString());
    assertThat(actorsOfUnassignment(second)).containsExactly(admin.identityId().toString());
    assertThat(actorsOfUnassignment(elsewhere)).isEmpty();
  }

  /**
   * A member who leaves the organization loses every task assignment, archived projects included:
   * integrity and the audit trail hold even where business changes are refused.
   */
  @Test
  void aDepartureUnassignsEveryTaskIncludingArchivedProjects() throws SQLException {
    TaskId active = task(project, member, "Ativa");
    TaskId inArchived = task(other, member, "Em arquivado");
    ProjectFixture.archive(a, other);

    removeMember.execute(new RemoveMemberCommand(resolver.resolve(admin, a), member.identityId()));

    assertThat(stored(active)).isEqualTo("Ativa|TODO|-|1");
    assertThat(stored(inArchived)).isEqualTo("Em arquivado|TODO|-|1");
    assertThat(actorsOfUnassignment(active)).containsExactly(admin.identityId().toString());
    assertThat(actorsOfUnassignment(inArchived)).containsExactly(admin.identityId().toString());
    assertThat(participations(member)).isZero();
  }

  /**
   * In an archived project, removing a participant is a business change and is refused (409): the
   * participation and its task assignments stay, and nothing is audited.
   */
  @Test
  void anArchivedProjectRefusesRemovingAParticipantWithTasks() throws SQLException {
    TaskId kept = task(other, member, "Preservada");
    ProjectFixture.archive(a, other);

    assertThatThrownBy(() ->
            unassign.execute(
                new ProjectMemberCommand(resolver.resolve(owner, a), other, member.identityId())))
        .isInstanceOf(ProjectArchivedException.class);

    assertThat(stored(kept)).isEqualTo("Preservada|TODO|" + member.identityId() + "|0");
    assertThat(actorsOfUnassignment(kept)).isEmpty();
    assertThat(participations(member)).isEqualTo(2);
  }

  /** The audit trail fails while unassigning: the tasks and the participation are rolled back. */
  @Test
  void aFailingAuditUndoesTheUnassignment() throws SQLException {
    TaskId assigned = task(project, member, "Com auditoria");
    UnassignProjectMemberUseCase failing =
        new DefaultUnassignProjectMemberUseCase(
            guard,
            transactions,
            revisions,
            assignments,
            tasks,
            memberPair,
            membershipRole,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit store unavailable");
            });

    assertThatThrownBy(() ->
            failing.execute(
                new ProjectMemberCommand(resolver.resolve(admin, a), project, member.identityId())))
        .isInstanceOf(IllegalStateException.class);

    assertThat(stored(assigned)).isEqualTo("Com auditoria|TODO|" + member.identityId() + "|0");
    assertThat(participations(member)).isEqualTo(2);
    assertThat(actorsOfUnassignment(assigned)).isEmpty();
  }

  // ------------------------------------------------------------------------------ helpers

  private TaskId task(ProjectId target, AuthenticatedIdentity assignee, String title) {
    Task created =
        Task.create(
            a,
            target,
            TaskTitle.of(title),
            Optional.empty(),
            Optional.of(assignee.identityId()),
            Optional.empty(),
            owner.identityId());
    transactions.execute(new TenantContext(a, owner.identityId()), () -> tasks.insert(created));
    return created.id();
  }

  private void start(TaskId id) {
    TenantContext context = new TenantContext(a, owner.identityId());
    transactions.execute(
        context,
        () -> {
          TaskStore.StoredTask stored = tasks.find(a, id).orElseThrow();
          return tasks.update(
              stored.task().transitionTo(TaskStatus.IN_PROGRESS).orElseThrow(), stored.version());
        });
  }

  // title|status|assignee or -|version, read as the superuser.
  private String stored(TaskId id) throws SQLException {
    return text(
            "select title || '|' || status || '|' || coalesce(assignee_identity_id::text, '-')"
                + " || '|' || version from public.tasks where id = ?",
            id.value())
        .getFirst();
  }

  private List<String> actorsOfUnassignment(TaskId id) throws SQLException {
    return text(
        "select actor_identity_id::text from public.audit_events where tenant_id = ?"
            + " and action = 'task.unassigned' and resource_type = 'task' and resource_id = ?",
        a.value(),
        id.toString());
  }

  private long participations(AuthenticatedIdentity person) throws SQLException {
    return Long.parseLong(
        text(
                "select count(*)::text from public.project_members"
                    + " where tenant_id = ? and identity_id = ?",
                a.value(),
                person.identityId().value())
            .getFirst());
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
