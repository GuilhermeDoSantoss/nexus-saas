package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * The archive of a project and the demotion of its task's assignee to VIEWER, in every order
 * ({@code TSK-03}, {@code TSK-04}). Each scenario fixes the interleaving with a row held by a
 * separate connection and checks in {@code pg_stat_activity} that a contender really waits before
 * the next step, so the outcome is the same on every run.
 *
 * <p><b>Why these two never deadlock (ADR-006).</b> The archive takes {@code usage → projects →}
 * the archiver's membership {@code FOR SHARE}; the demotion takes the memberships {@code FOR
 * UPDATE} (actor, target and every OWNER) and then writes tasks, reading projects without locking
 * them. The demotion never waits for anything the archive holds, so the only possible wait is the
 * archive's, behind the demotion, and no cycle can form.
 *
 * <p><b>What the outcomes must show.</b> Both operations always succeed. A task of a project
 * archived before the demotion keeps its assignee (archived projects are read-only); a task of a
 * project still active when the demotion runs loses it, audited as {@code task.unassigned}, even if
 * the archive commits right after. No open task of a project that is active at the end is held by a
 * VIEWER.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=12")
class TaskDemotionArchiveOrderIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);

  @Autowired private CreateProjectUseCase createProject;
  @Autowired private AssignProjectMemberUseCase assignMember;
  @Autowired private CreateTaskUseCase createTask;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private ProjectId project;
  private TaskId task;

  /** A project with a MANAGER and a MEMBER, and an open task held by the MEMBER. */
  @BeforeEach
  void anOpenTaskHeldByAMember() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Ordem arquivo");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    manager = person("manager", MembershipRole.MANAGER);
    member = person("member", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputado", null))
            .id();
    for (AuthenticatedIdentity participant : List.of(manager, member)) {
      assignMember.execute(
          new ProjectMemberCommand(resolver.resolve(owner, a), project, participant.identityId()));
    }
    task =
        createTask
            .execute(
                new CreateTaskCommand(
                    resolver.resolve(owner, a),
                    project,
                    "Aberta",
                    null,
                    Optional.of(member.identityId()),
                    Optional.empty()))
            .id();
  }

  /** Archive committed first: the demotion leaves the archived project's task with its assignee. */
  @RepeatedTest(3)
  void anArchiveCommittedBeforeTheDemotionKeepsTheTask() throws SQLException {
    archiveAs(manager);
    demote();

    assertThat(outcome()).isEqualTo("ARCHIVED|" + member.identityId() + "|unassigned events: 0");
  }

  /** Demotion committed first: the task loses its assignee, audited, and the archive succeeds. */
  @RepeatedTest(3)
  void aDemotionCommittedBeforeTheArchiveReleasesTheTask() throws SQLException {
    demote();
    archiveAs(manager);

    assertThat(outcome()).isEqualTo("ARCHIVED|-|unassigned events: 1");
  }

  /**
   * The demotion is stopped on the task row (it already holds the memberships); the archive, by a
   * MANAGER whose membership the demotion does not lock, runs from start to commit meanwhile:
   * nothing it needs is held. Released, the demotion completes. PostgreSQL re-reads the task row
   * the demotion waited for, but not the project it joined from its snapshot, which still showed it
   * ACTIVE: the task is released, audited, in a project archived a moment before. Consistent with
   * the rule (no VIEWER holds open work of an active project) and with read-only archived projects
   * in effect from the archive's commit on.
   */
  @RepeatedTest(3)
  void anArchiveCommittingWhileTheDemotionWaitsDoesNotBlockIt() throws Exception {
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      hold(holder, "select 1 from public.tasks where tenant_id = ? and id = ? for update", task);
      Future<?> demotion = pool.submit(this::demote);
      awaitWaiters(1, "%update public.tasks%");

      archiveAs(manager);
      assertThat(projectStatus())
          .as("the archive committed while the demotion waited")
          .isEqualTo("ARCHIVED");

      holder.rollback();
      demotion.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    assertThat(outcome()).isEqualTo("ARCHIVED|-|unassigned events: 1");
  }

  /**
   * The demotion is stopped on the task row holding the memberships, every OWNER's included; an
   * archive by the OWNER then waits for the OWNER's membership, behind the demotion. Released, the
   * demotion commits first (the project still ACTIVE: the task is released), then the archive. The
   * only wait is the archive's, which is the order ADR-006 allows; no deadlock.
   */
  @RepeatedTest(3)
  void anArchiveByAnOwnerWaitsBehindTheDemotion() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      hold(holder, "select 1 from public.tasks where tenant_id = ? and id = ? for update", task);
      Future<?> demotion = pool.submit(this::demote);
      awaitWaiters(1, "%update public.tasks%");
      Future<?> archiving = pool.submit(() -> archiveAs(owner));
      awaitWaiters(1, "%from public.memberships%");
      assertThat(projectStatus()).as("the archive is waiting, not done").isEqualTo("ACTIVE");

      holder.rollback();
      demotion.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
      archiving.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    assertThat(outcome()).isEqualTo("ARCHIVED|-|unassigned events: 1");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'project.archived'",
                a.value()))
        .containsExactly("1");
  }

  // ------------------------------------------------------------------------------ helpers

  private void demote() {
    changeRole.execute(
        new ChangeMemberRoleCommand(
            resolver.resolve(admin, a), member.identityId(), MembershipRole.VIEWER));
  }

  private void archiveAs(AuthenticatedIdentity archiver) {
    archive.execute(
        new ArchiveProjectCommand(
            resolver.resolve(archiver, a), project, VersionCondition.anyOf(Set.of(0L))));
  }

  // The project's status, the task's assignee and how many unassignments were audited for it.
  private String outcome() throws SQLException {
    return projectStatus()
        + "|"
        + text(
                "select coalesce(assignee_identity_id::text, '-') from public.tasks where id = ?",
                task.value())
            .getFirst()
        + "|unassigned events: "
        + text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'task.unassigned' and resource_id = ?",
                a.value(),
                task.toString())
            .getFirst();
  }

  private String projectStatus() throws SQLException {
    return text("select status from public.projects where id = ?", project.value()).getFirst();
  }

  private void hold(Connection holder, String sql, TaskId row) throws SQLException {
    try (PreparedStatement statement = holder.prepareStatement(sql)) {
      statement.setObject(1, a.value());
      statement.setObject(2, row.value());
      statement.executeQuery().close();
    }
  }

  private static void awaitWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (Long.parseLong(
            text(
                    "select count(*)::text from pg_stat_activity where wait_event_type = 'Lock'"
                        + " and query like ?",
                    waiting)
                .getFirst())
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contender never waited on the lock: " + waiting);
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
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
