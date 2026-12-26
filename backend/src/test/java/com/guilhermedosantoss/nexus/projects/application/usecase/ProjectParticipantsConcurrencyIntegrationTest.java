package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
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
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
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
 * Project participants under concurrency (PRJ-05): the same assignment requested at once, an
 * assignment racing the target's removal from the organization, an assignment racing an
 * unassignment, an assignment racing the project's archiving, and an assignment racing the caller's
 * demotion.
 *
 * <p>A separate connection holds the row every contender needs first (the project, or the target's
 * membership), the contenders start, and the test waits until PostgreSQL shows them all waiting on
 * that lock before releasing it: no sleep decides the interleaving. Each assertion accepts exactly
 * the outcomes the lock order allows and checks the invariant that matters: a member whose
 * membership ended keeps no assignment, whatever the order.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class ProjectParticipantsConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";

  @Autowired private AssignProjectMemberUseCase assign;
  @Autowired private UnassignProjectMemberUseCase unassign;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase create;
  @Autowired private RemoveMemberUseCase removeMember;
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
  private AuthenticatedIdentity target;
  private ProjectId project;

  @BeforeEach
  void anOrganization() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Corrida equipe");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    manager = person("manager", MembershipRole.MANAGER);
    target = person("target", MembershipRole.MEMBER);
    project =
        create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputa", null)).id();
  }

  /** Five assignments of the same member at once: one row, one event, five successes. */
  @RepeatedTest(3)
  void fiveIdenticalAssignmentsRecordOneRow() throws Exception {
    List<Callable<String>> contenders = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      contenders.add(() -> run(() -> assign.execute(command(owner))));
    }

    Map<String, Long> outcomes =
        race(projectLock(), contenders, "%from public.projects p%for update of p%");

    assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 5L));
    assertThat(assignments()).isEqualTo(1);
    assertThat(events(AuditAction.PROJECT_MEMBER_ASSIGNED.code())).isEqualTo(1);
  }

  /**
   * An assignment and the target's removal from the organization, both waiting on the target's
   * membership. Either the removal goes first and the assignment is refused ({@code 404
   * project.member_not_found}), or the assignment goes first and the removal deletes it. In both
   * orders the removed member keeps no assignment.
   */
  @RepeatedTest(3)
  void aMemberRemovedWhileBeingAssignedKeepsNoAssignment() throws Exception {
    Map<String, Long> outcomes =
        race(
            membershipLock(target.identityId()),
            List.of(
                () -> run(() -> assign.execute(command(owner))),
                () ->
                    run(() ->
                        removeMember.execute(
                            new RemoveMemberCommand(
                                resolver.resolve(admin, a), target.identityId())))),
            "%from public.memberships%");

    assertThat(outcomes.getOrDefault(DONE, 0L)).isBetween(1L, 2L);
    assertThat(outcomes.keySet())
        .allMatch(
            outcome -> outcome.equals(DONE) || outcome.equals("ProjectMemberNotFoundException"));
    assertThat(status(target.identityId())).isEqualTo("REVOKED");
    assertThat(assignments()).as("no assignment survives the membership").isZero();
  }

  /** Assigning and unassigning the same member at once: serialized on the project, both apply. */
  @RepeatedTest(3)
  void anAssignmentAndAnUnassignmentSerializeOnTheProject() throws Exception {
    Map<String, Long> outcomes =
        race(
            projectLock(),
            List.of(
                () -> run(() -> assign.execute(command(owner))),
                () -> run(() -> unassign.execute(command(admin)))),
            "%from public.projects p%for update of p%");

    assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
    long events =
        events(AuditAction.PROJECT_MEMBER_ASSIGNED.code())
            + events(AuditAction.PROJECT_MEMBER_UNASSIGNED.code());
    // Assigned then removed: two events, no row; removed (nothing) then assigned: one event, a row.
    assertThat(assignments() == 0 ? events == 2 : events == 1).isTrue();
  }

  /**
   * An assignment and the project's archiving, both waiting on the project: the assignment applies
   * before the archive, or is refused after it ({@code 409}). The project ends archived.
   */
  @RepeatedTest(3)
  void anAssignmentRacingTheArchiveNeverLandsOnAnArchivedProject() throws Exception {
    Map<String, Long> outcomes =
        race(
            projectLock(),
            List.of(
                () -> run(() -> assign.execute(command(owner))),
                () ->
                    run(() ->
                        archive.execute(
                            new ArchiveProjectCommand(
                                resolver.resolve(admin, a),
                                project,
                                VersionCondition.anyOf(Set.of(0L)))))),
            "%from public.projects p%for update of p%");

    assertThat(ProjectFixture.stored(a, project)).endsWith("|ARCHIVED");
    if (outcomes.containsKey("ProjectArchivedException")) {
      assertThat(assignments()).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(assignments()).isEqualTo(1);
    }
  }

  /**
   * A MANAGER assigning while an OWNER demotes it to MEMBER, both waiting on the MANAGER's
   * membership: the assignment applies before the demotion, or is refused after it ({@code 403}).
   */
  @RepeatedTest(3)
  void anAssignmentRacingTheCallersDemotionUsesTheRoleAtCommit() throws Exception {
    ProjectFixture.assign(a, project, manager.identityId());

    Map<String, Long> outcomes =
        race(
            membershipLock(manager.identityId()),
            List.of(
                () -> run(() -> assign.execute(command(manager))),
                () ->
                    run(() ->
                        changeRole.execute(
                            new ChangeMemberRoleCommand(
                                resolver.resolve(owner, a),
                                manager.identityId(),
                                MembershipRole.MEMBER)))),
            "%from public.memberships%");

    if (outcomes.containsKey(PermissionDeniedException.class.getSimpleName())) {
      assertThat(assignments()).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(assignments()).isEqualTo(1);
    }
  }

  // ------------------------------------------------------------------------------ contenders

  private ProjectMemberCommand command(AuthenticatedIdentity caller) {
    return new ProjectMemberCommand(resolver.resolve(caller, a), project, target.identityId());
  }

  // Each contender reports what happened; any exception is reported by its type, so an assertion
  // that does not expect it fails with its name.
  private static String run(Runnable work) {
    try {
      work.run();
      return DONE;
    } catch (ProjectArchivedException
        | ProjectMemberNotFoundException
        | PermissionDeniedException expected) {
      return expected.getClass().getSimpleName();
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  // ------------------------------------------------------------------------------ the race

  private String projectLock() {
    return "select 1 from public.projects where id = '" + project.value() + "' for update";
  }

  private String membershipLock(IdentityId person) {
    return "select 1 from public.memberships where tenant_id = '"
        + a.value()
        + "' and identity_id = '"
        + person.value()
        + "' for update";
  }

  private Map<String, Long> race(String lock, List<Callable<String>> contenders, String waiting)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(contenders.size());
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement statement = holder.prepareStatement(lock)) {
        statement.executeQuery().close();
      }
      for (Callable<String> contender : contenders) {
        results.add(pool.submit(contender));
      }
      awaitLockWaiters(contenders.size(), waiting);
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

  private static void awaitLockWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (number(
            "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and query like ?",
            waiting)
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contenders never all waited on the lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  // ------------------------------------------------------------------------------ reading back

  private long assignments() throws SQLException {
    return number(
        "select count(*) from public.project_members where project_id = ? and identity_id = ?",
        project.value(),
        target.identityId().value());
  }

  private long events(String action) throws SQLException {
    return number(
        "select count(*) from public.audit_events where tenant_id = ? and action = ?"
            + " and resource_id = ?",
        a.value(),
        action,
        project + ":" + target.identityId());
  }

  private String status(IdentityId person) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "select status from public.memberships where tenant_id = ? and identity_id = ?")) {
      statement.setObject(1, a.value());
      statement.setObject(2, person.value());
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getString(1);
      }
    }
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
