package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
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
 * Creating tasks under concurrency (TSK-02): a creation racing the project's archive, a creation
 * with an assignee racing that assignee's departure, and ten creations in the same project at once.
 * A separate connection holds the row every contender needs first and the test waits until
 * PostgreSQL shows them all waiting before releasing it; each assertion accepts exactly the
 * outcomes the lock order allows.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class TaskCreationConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";

  @Autowired private CreateTaskUseCase create;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase createProject;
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
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity member;
  private ProjectId project;

  @BeforeEach
  void aProjectWithAParticipant() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Corrida tarefas");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    member = person("member", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputado", null))
            .id();
    ProjectFixture.assign(a, project, member.identityId());
  }

  /**
   * A creation and the project's archive, both waiting on the project, in either order: the archive
   * first refuses the creation (409, no task); the creation first commits before the archive, which
   * then succeeds (one task). Nothing stored shows which committed first: {@code created_at} and
   * {@code archived_at} are both {@code now()}, the start of each transaction, not its commit, so
   * they are not compared. The order itself is proven by {@link
   * #aCreationQueuedBehindTheArchiveIsRefused()}.
   */
  @RepeatedTest(3)
  void aTaskIsNeverCreatedInAnAlreadyArchivedProject() throws Exception {
    Map<String, Long> outcomes =
        race(
            projectRow(),
            List.of(
                () -> run(() -> create.execute(command(Optional.empty()))),
                () ->
                    run(() ->
                        archive.execute(
                            new ArchiveProjectCommand(
                                resolver.resolve(admin, a),
                                project,
                                VersionCondition.anyOf(Set.of(0L)))))),
            "%from public.projects p%");

    assertThat(ProjectFixture.stored(a, project)).endsWith("|ARCHIVED");
    if (outcomes.containsKey(ProjectArchivedException.class.getSimpleName())) {
      assertThat(tasks()).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(tasks()).isEqualTo(1);
    }
  }

  /**
   * A creation assigning the member races the member's departure, both waiting on its membership:
   * the departure first refuses the assignee (422); the creation first is then unassigned by the
   * departure, audited. Either way, no task stays assigned to the departed member.
   */
  @RepeatedTest(3)
  void aDepartedMemberIsNeverLeftAsAssignee() throws Exception {
    Map<String, Long> outcomes =
        race(
            membershipRow(member.identityId()),
            List.of(
                () -> run(() -> create.execute(command(Optional.of(member.identityId())))),
                () ->
                    run(() ->
                        removeMember.execute(
                            new RemoveMemberCommand(
                                resolver.resolve(admin, a), member.identityId())))),
            "%from public.memberships%");

    assertThat(
            number(
                "select count(*) from public.tasks where tenant_id = ? and assignee_identity_id = ?",
                a.value(),
                member.identityId().value()))
        .isZero();
    if (outcomes.containsKey(TaskAssigneeNotParticipantException.class.getSimpleName())) {
      assertThat(tasks()).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(
              number(
                  "select count(*) from public.audit_events where tenant_id = ?"
                      + " and action = 'task.unassigned'",
                  a.value()))
          .isEqualTo(1);
    }
  }

  /**
   * The archive is queued on the project first, the creation after it. PostgreSQL grants the
   * project to the archive first, so the creation, which waits for the project with its share lock,
   * reads it archived and is refused (409). Without that lock the creation would not wait, read the
   * project still active and land in it after the archive.
   */
  @RepeatedTest(3)
  void aCreationQueuedBehindTheArchiveIsRefused() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      projectRow().hold(holder);
      Future<String> archiving =
          pool.submit(() ->
              run(() ->
                  archive.execute(
                      new ArchiveProjectCommand(
                          resolver.resolve(admin, a),
                          project,
                          VersionCondition.anyOf(Set.of(0L))))));
      awaitWaiters(1, "%from public.projects p%");
      Future<String> creating =
          pool.submit(() -> run(() -> create.execute(command(Optional.empty()))));
      awaitWaiters(2, "%from public.projects p%");
      holder.rollback();

      assertThat(archiving.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isEqualTo(DONE);
      assertThat(creating.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .isEqualTo(ProjectArchivedException.class.getSimpleName());
    } finally {
      pool.shutdownNow();
    }
    assertThat(tasks()).isZero();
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

  /** Ten creations in the same project at once: the share lock lets all of them through. */
  @RepeatedTest(3)
  void tenCreationsInTheSameProjectAllSucceed() throws Exception {
    List<Callable<String>> contenders = new ArrayList<>();
    for (int index = 0; index < 10; index++) {
      contenders.add(() -> run(() -> create.execute(command(Optional.empty()))));
    }

    Map<String, Long> outcomes = race(projectRow(), contenders, "%from public.projects p%");

    assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 10L));
    assertThat(tasks()).isEqualTo(10);
    assertThat(
            number(
                "select count(*) from public.audit_events where tenant_id = ?"
                    + " and action = 'task.created'",
                a.value()))
        .isEqualTo(10);
  }

  // ------------------------------------------------------------------------------ the race

  private CreateTaskCommand command(Optional<IdentityId> assignee) {
    return new CreateTaskCommand(
        resolver.resolve(owner, a), project, "Concorrente", null, assignee, Optional.empty());
  }

  private static String run(Runnable work) {
    try {
      work.run();
      return DONE;
    } catch (ProjectArchivedException | TaskAssigneeNotParticipantException expected) {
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
      long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
      while (number(
              "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                  + " and query like ?",
              waiting)
          < contenders.size()) {
        if (System.nanoTime() > deadline) {
          throw new AssertionError("The contenders never all waited on the lock");
        }
        LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
      }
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

  /**
   * The row every contender needs first, held {@code FOR UPDATE} by a separate connection until the
   * test releases it. The statement is constant and the identifiers are bound parameters.
   */
  private record ContestedRow(String sql, Object... parameters) {

    void hold(Connection holder) throws SQLException {
      try (PreparedStatement statement = holder.prepareStatement(sql)) {
        for (int index = 0; index < parameters.length; index++) {
          statement.setObject(index + 1, parameters[index]);
        }
        statement.executeQuery().close();
      }
    }
  }

  // ------------------------------------------------------------------------------ reading back

  private long tasks() throws SQLException {
    return number("select count(*) from public.tasks where project_id = ?", project.value());
  }

  private static long number(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getLong(1);
      }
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
