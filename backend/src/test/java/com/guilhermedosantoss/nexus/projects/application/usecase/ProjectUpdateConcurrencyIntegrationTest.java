package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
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
import java.util.Set;
import java.util.UUID;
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
 * Concurrent changes of the same project from the same version (PRJ-03, FR-PRJ-05): no change is
 * silently lost.
 *
 * <p><b>How the race is made deterministic.</b> A separate connection holds the project row; ten
 * changes, each in its own connection and transaction, all read version 0 as their precondition and
 * are started together. The test waits until PostgreSQL itself shows the ten waiting on that row
 * lock (no sleep decides the interleaving), then releases it. Exactly one change can apply to
 * version 0; every other one then finds version 1 and answers {@link StaleProjectVersionException}.
 * At the same time, organization B changes its own project, and neither organization sees the
 * other's change.
 *
 * <p>The pool is widened to 24 connections, the same property as the quota race, so both share one
 * application context.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class ProjectUpdateConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final int CHANGES = 10;
  private static final String APPLIED = "applied";
  private static final String STALE = "stale";

  @Autowired private UpdateProjectUseCase update;
  @Autowired private CreateProjectUseCase create;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity ownerOfA;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void twoOrganizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Corrida A");
    b = quota.organizationOnFree("Corrida B");
    ownerOfA = person(a);
    ownerOfB = person(b);
  }

  /**
   * Ten changes from version 0: one applied, nine stale, no other outcome. The stored name is the
   * winner's, the version is 1, one {@code project.updated} event exists, and the counter is the
   * creation's alone. B's project, changed during the race, holds B's change only.
   */
  @RepeatedTest(3)
  void tenChangesFromOneVersionApplyExactlyOnce() throws Exception {
    TenantAccess changerOfA = resolver.resolve(ownerOfA, a);
    TenantAccess changerOfB = resolver.resolve(ownerOfB, b);
    ProjectId ofA = create.execute(new CreateProjectCommand(changerOfA, "Disputado", null)).id();
    ProjectId ofB = create.execute(new CreateProjectCommand(changerOfB, "Vizinho", null)).id();

    ExecutorService pool = Executors.newFixedThreadPool(CHANGES + 1);
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("select 1 from public.projects where id = ? for update")) {
        lock.setObject(1, ofA.value());
        lock.executeQuery().close();
      }
      for (int index = 0; index < CHANGES; index++) {
        String name = "Versao " + index;
        results.add(pool.submit(() -> change(changerOfA, ofA, name)));
      }
      Future<String> neighbour = pool.submit(() -> change(changerOfB, ofB, "Mudanca de B"));
      awaitLockWaiters(CHANGES);
      holder.rollback();

      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      assertThat(neighbour.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isEqualTo(APPLIED);
      Map<String, Long> counted =
          outcomes.stream()
              .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
      assertThat(counted).containsExactlyInAnyOrderEntriesOf(Map.of(APPLIED, 1L, STALE, 9L));
    } finally {
      pool.shutdownNow();
    }

    String stored = ProjectFixture.stored(a, ofA);
    assertThat(stored).matches("Versao [0-9]\\|-\\|1\\|ACTIVE");
    assertThat(ProjectFixture.audited(a, ofA, AuditAction.PROJECT_UPDATED.code())).isEqualTo(1);
    assertThat(ProjectFixture.stored(b, ofB)).isEqualTo("Mudanca de B|-|1|ACTIVE");
    assertThat(counter(a)).isEqualTo(1);
    assertThat(counter(b)).isEqualTo(1);
  }

  private String change(TenantAccess access, ProjectId project, String name) {
    try {
      update.execute(
          new UpdateProjectCommand(
              access,
              project,
              FieldChange.to(name),
              FieldChange.keep(),
              VersionCondition.anyOf(Set.of(0L))));
      return APPLIED;
    } catch (StaleProjectVersionException stale) {
      return STALE;
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  // Polls PostgreSQL until it shows the changes waiting on a lock: the wait itself is the
  // database's, the poll only observes it.
  private static void awaitLockWaiters(int expected) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (number(
            "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                + " and query like '%from public.projects p%for update of p%'")
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The changes never all waited on the project lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  private AuthenticatedIdentity person(TenantId tenant) {
    String subject = "corrida-owner-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static int number(String sql) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql);
        ResultSet rows = statement.executeQuery()) {
      rows.next();
      return rows.getInt(1);
    }
  }
}
