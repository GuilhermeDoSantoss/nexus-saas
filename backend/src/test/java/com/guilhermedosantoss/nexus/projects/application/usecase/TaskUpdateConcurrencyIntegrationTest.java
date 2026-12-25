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
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Changing tasks under concurrency (TSK-03). A separate connection holds the row every contender
 * needs first; the test waits until PostgreSQL shows them all waiting, then releases it. Racy
 * scenarios accept exactly the outcomes the lock order allows and always check the invariant at the
 * end; queued scenarios fix the order and prove the lock that decides it.
 *
 * <ul>
 *   <li>Five changes from the same version: exactly one is stored.
 *   <li>Assigning a member and demoting it to VIEWER: never a VIEWER left responsible for open
 *       work; with the demotion queued first, the assignment is refused.
 *   <li>Reopening a finished task and demoting its assignee: never an open task held by a VIEWER.
 *   <li>Changing a task and archiving its project: with the archive queued first, refused.
 *   <li>Assigning a participant and removing it from the project: never a dangling assignee.
 * </ul>
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class TaskUpdateConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";

  @Autowired private CreateTaskUseCase create;
  @Autowired private UpdateTaskUseCase update;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase createProject;
  @Autowired private AssignProjectMemberUseCase assignMember;
  @Autowired private UnassignProjectMemberUseCase unassignMember;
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
  private AuthenticatedIdentity member;
  private ProjectId project;

  @BeforeEach
  void aProjectWithAMember() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Corrida alterações");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    member = person("member", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputado", null))
            .id();
    assignMember.execute(
        new ProjectMemberCommand(resolver.resolve(owner, a), project, member.identityId()));
  }

  /**
   * Five changes sent from version 0 at once: one is stored, four answer 412, one version moves.
   */
  @RepeatedTest(3)
  void onlyOneOfFiveChangesFromTheSameVersionIsStored() throws Exception {
    TaskId task = task(Optional.empty());
    List<Callable<String>> contenders = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      String title = "Versão " + index;
      contenders.add(() -> run(() -> update.execute(change(owner, task, 0, title(title)))));
    }

    Map<String, Long> outcomes = race(taskRow(task), contenders, "%update public.tasks%");

    assertThat(outcomes)
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(DONE, 1L, StaleTaskVersionException.class.getSimpleName(), 4L));
    assertThat(number("select version from public.tasks where id = ?", task.value())).isEqualTo(1);
    assertThat(audited(task, "task.updated")).isEqualTo(1);
  }

  /**
   * Assigning the MEMBER and demoting it to VIEWER, both waiting on its membership: the demotion
   * first refuses the assignment (422); the assignment first is undone by the demotion, audited.
   * Never a VIEWER responsible for open work.
   */
  @RepeatedTest(3)
  void aDemotedMemberIsNeverLeftResponsible() throws Exception {
    TaskId task = task(Optional.empty());

    Map<String, Long> outcomes =
        race(
            membershipRow(member.identityId()),
            List.of(
                () ->
                    run(() ->
                        update.execute(change(owner, task, 0, assignee(member.identityId())))),
                () -> run(() -> demote(member.identityId()))),
            "%from public.memberships%");

    assertThat(assigneeOf(task)).isNull();
    if (outcomes.containsKey(TaskAssigneeNotEligibleException.class.getSimpleName())) {
      assertThat(audited(task, "task.assigned")).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(audited(task, "task.unassigned")).isEqualTo(1);
    }
  }

  /**
   * The demotion queued on the membership before the assignment: PostgreSQL grants it first, so the
   * assignment, waiting with its share lock, reads the VIEWER role and is refused. Without that
   * lock the assignment would read the old role and land after the demotion's cleanup.
   */
  @RepeatedTest(3)
  void anAssignmentQueuedBehindADemotionIsRefused() throws Exception {
    TaskId task = task(Optional.empty());

    List<String> outcomes =
        queued(
            membershipRow(member.identityId()),
            () -> run(() -> demote(member.identityId())),
            () -> run(() -> update.execute(change(owner, task, 0, assignee(member.identityId())))),
            "%from public.memberships%");

    assertThat(outcomes)
        .containsExactly(DONE, TaskAssigneeNotEligibleException.class.getSimpleName());
    assertThat(assigneeOf(task)).isNull();
  }

  /**
   * Reopening a finished task held by the MEMBER while it is demoted: the demotion first keeps the
   * finished task's history and refuses the reopening (422); the reopening first makes the task
   * open again, and the demotion then unassigns it. Never an open task held by a VIEWER.
   */
  @RepeatedTest(3)
  void aReopenedTaskIsNeverHeldByAViewer() throws Exception {
    TaskId task = task(Optional.of(member.identityId()));
    setStatus(task, TaskStatus.DONE);
    long version = number("select version from public.tasks where id = ?", task.value());

    race(
        membershipRow(member.identityId()),
        List.of(
            () ->
                run(() ->
                    update.execute(change(owner, task, version, status(TaskStatus.IN_PROGRESS)))),
            () -> run(() -> demote(member.identityId()))),
        "%from public.memberships%");

    String state =
        text(
                "select status || '|' || coalesce(assignee_identity_id::text, '-')"
                    + " from public.tasks where id = ?",
                task.value())
            .getFirst();
    assertThat(state).isIn("DONE|" + member.identityId(), "IN_PROGRESS|-");
  }

  /**
   * The archive queued on the project before a change of one of its tasks: the change, waiting with
   * its share lock, reads the project archived and is refused (409).
   */
  @RepeatedTest(3)
  void aChangeQueuedBehindTheArchiveIsRefused() throws Exception {
    TaskId task = task(Optional.empty());

    List<String> outcomes =
        queued(
            projectRow(),
            () ->
                run(() ->
                    archive.execute(
                        new ArchiveProjectCommand(
                            resolver.resolve(admin, a),
                            project,
                            VersionCondition.anyOf(Set.of(0L))))),
            () -> run(() -> update.execute(change(owner, task, 0, title("Depois")))),
            "%from public.projects p%");

    assertThat(outcomes).containsExactly(DONE, ProjectArchivedException.class.getSimpleName());
    assertThat(text("select title from public.tasks where id = ?", task.value()))
        .containsExactly("Disputada");
  }

  /**
   * Assigning the MEMBER while it is removed from the project, both waiting on the project: the
   * removal first refuses the assignee (422); the assignment first is undone by the removal. No
   * task is left pointing at a participation that no longer exists.
   */
  @RepeatedTest(3)
  void aRemovedParticipantIsNeverLeftResponsible() throws Exception {
    TaskId task = task(Optional.empty());

    Map<String, Long> outcomes =
        race(
            projectRow(),
            List.of(
                () ->
                    run(() ->
                        update.execute(change(owner, task, 0, assignee(member.identityId())))),
                () ->
                    run(() ->
                        unassignMember.execute(
                            new ProjectMemberCommand(
                                resolver.resolve(owner, a), project, member.identityId())))),
            "%from public.projects p%");

    assertThat(assigneeOf(task)).isNull();
    assertThat(outcomes.keySet())
        .isSubsetOf(Set.of(DONE, TaskAssigneeNotParticipantException.class.getSimpleName()));
  }

  // ------------------------------------------------------------------------------ the race

  private TaskId task(Optional<IdentityId> assignee) {
    return create
        .execute(
            new CreateTaskCommand(
                resolver.resolve(owner, a), project, "Disputada", null, assignee, Optional.empty()))
        .id();
  }

  private void demote(IdentityId person) {
    changeRole.execute(
        new ChangeMemberRoleCommand(resolver.resolve(admin, a), person, MembershipRole.VIEWER));
  }

  private UpdateTaskCommand change(
      AuthenticatedIdentity caller, TaskId task, long version, Part part) {
    return new UpdateTaskCommand(
        resolver.resolve(caller, a),
        project,
        task,
        part.title(),
        FieldChange.keep(),
        part.status(),
        part.assignee(),
        FieldChange.keep(),
        VersionCondition.anyOf(Set.of(version)));
  }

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

  private static String run(Runnable work) {
    try {
      work.run();
      return DONE;
    } catch (StaleTaskVersionException
        | TaskAssigneeNotEligibleException
        | TaskAssigneeNotParticipantException
        | ProjectArchivedException expected) {
      return expected.getClass().getSimpleName();
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  private Map<String, Long> race(
      ContestedRow lock, List<Callable<String>> contenders, String waiting) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(contenders.size());
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      lock.hold(holder);
      for (Callable<String> contender : contenders) {
        results.add(pool.submit(contender));
      }
      awaitWaiters(contenders.size(), waiting);
      holder.rollback();
      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      return outcomes.stream()
          .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    } finally {
      pool.shutdownNow();
    }
  }

  // The first contender is queued on the row before the second starts; returns both outcomes.
  private List<String> queued(
      ContestedRow lock, Callable<String> first, Callable<String> second, String waiting)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      lock.hold(holder);
      Future<String> earlier = pool.submit(first);
      awaitWaiters(1, waiting);
      Future<String> later = pool.submit(second);
      awaitWaiters(2, waiting);
      holder.rollback();
      return List.of(
          earlier.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS),
          later.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
    } finally {
      pool.shutdownNow();
    }
  }

  private static void awaitWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (number(
            "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                + " and query like ?",
            waiting)
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contenders never all waited on the lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  private ContestedRow projectRow() {
    return new ContestedRow(
        "select 1 from public.projects where tenant_id = ? and id = ? for update",
        a.value(),
        project.value());
  }

  private ContestedRow membershipRow(IdentityId identity) {
    return new ContestedRow(
        "select 1 from public.memberships where tenant_id = ? and identity_id = ? for update",
        a.value(),
        identity.value());
  }

  private ContestedRow taskRow(TaskId task) {
    return new ContestedRow(
        "select 1 from public.tasks where tenant_id = ? and id = ? for update",
        a.value(),
        task.value());
  }

  /**
   * The row every contender needs first, held {@code FOR UPDATE} by a separate connection until the
   * test releases it. The statement is constant and the identifiers are bound parameters.
   */
  private record ContestedRow(String sql, Object... parameters) {

    void hold(Connection holder) throws SQLException {
      try (PreparedStatement statement = holder.prepareStatement(sql)) {
        bind(statement, parameters);
        statement.executeQuery().close();
      }
    }
  }

  // ------------------------------------------------------------------------------ reading back

  private void setStatus(TaskId task, TaskStatus status) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement("update public.tasks set status = ? where id = ?")) {
      bind(statement, status.name(), task.value());
      statement.executeUpdate();
    }
  }

  private String assigneeOf(TaskId task) throws SQLException {
    return text("select assignee_identity_id::text from public.tasks where id = ?", task.value())
        .getFirst();
  }

  private long audited(TaskId task, String action) throws SQLException {
    return number(
        "select count(*) from public.audit_events where tenant_id = ? and resource_type = 'task'"
            + " and resource_id = ? and action = ?",
        a.value(),
        task.toString(),
        action);
  }

  private static long number(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      bind(statement, parameters);
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getLong(1);
      }
    }
  }

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      bind(statement, parameters);
      List<String> values = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          values.add(rows.getString(1));
        }
      }
      return values;
    }
  }

  private static void bind(PreparedStatement statement, Object... parameters) throws SQLException {
    for (int index = 0; index < parameters.length; index++) {
      statement.setObject(index + 1, parameters[index]);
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
}
