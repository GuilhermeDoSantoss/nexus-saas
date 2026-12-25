package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.activeProjects;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.assignments;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.audited;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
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
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * ENT-03, the concurrency proof of the project quota (FR-ENT-03), on PostgreSQL, as the runtime
 * role, through the real use cases and adapters.
 *
 * <p><b>How contention is made certain, not likely.</b> A separate connection locks the
 * organization's usage row; the creations start, each on its own thread, connection and
 * transaction; the test waits until PostgreSQL itself shows all of them waiting on that lock, and
 * only then releases it. They are then served one by one in lock order. No sleep decides the
 * outcome.
 *
 * <p>The runtime pool of this context holds 24 connections, more than the creations, so that each
 * has its own transaction for the whole race (the shared integration pool has 4). Every assertion
 * about the outcome reads the tables back as the superuser.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class ProjectQuotaConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);
  private static final String CREATED = "created";
  private static final String REFUSED = "refused by quota";

  @Autowired private CreateProjectUseCase create;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario quota;

  @BeforeEach
  void scenario() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    quota = new ProjectQuotaScenario(scenario, startFreePlan);
  }

  /**
   * The acceptance criterion: an organization on FREE with five free slots, twenty distinct
   * creations at once. Exactly five are created and fifteen are refused by quota, with no other
   * outcome (no timeout, no unavailability); the database holds five active projects, a counter of
   * five, five assignments and five {@code project.created} events, one per project.
   */
  @RepeatedTest(3)
  void twentyCreationsForFiveFreeSlotsCreateExactlyFive() throws Exception {
    TenantId tenant = quota.organizationOnFree("Corrida");
    TenantAccess owner = resolver.resolve(member(tenant, MembershipRole.OWNER), tenant);

    Map<String, Long> outcomes = raceOnHeldCounter(tenant, owner, 20);

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(CREATED, 5L, REFUSED, 15L));
    assertThat(counter(tenant)).isEqualTo(5);
    assertThat(activeProjects(tenant)).isEqualTo(5);
    assertThat(assignments(tenant)).isEqualTo(5);
    assertThat(audited(tenant, AuditAction.PROJECT_CREATED.code())).isEqualTo(5);
    assertThat(
            number(
                "select count(distinct name) from public.projects where tenant_id = ?",
                tenant.value()))
        .isEqualTo(5);
  }

  /** One slot left and ten creations at once, by OWNER, ADMIN and MANAGER: exactly one. */
  @Test
  void oneSlotLeftGoesToExactlyOneOfTenCreations() throws Exception {
    TenantId tenant = quota.organizationOnFree("Última vaga");
    AuthenticatedIdentity owner = member(tenant, MembershipRole.OWNER);
    ProjectQuotaScenario.occupy(tenant, owner.identityId(), 4);
    List<TenantAccess> creators =
        List.of(
            resolver.resolve(owner, tenant),
            resolver.resolve(member(tenant, MembershipRole.ADMIN), tenant),
            resolver.resolve(member(tenant, MembershipRole.MANAGER), tenant));

    Map<String, Long> outcomes =
        race(10, index -> creators.get(index % creators.size()), tenant, true);

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(CREATED, 1L, REFUSED, 9L));
    assertThat(counter(tenant)).isEqualTo(5);
    assertThat(activeProjects(tenant)).isEqualTo(5);
  }

  /**
   * Two organizations race at the same time, ten creations each, with five slots each. Each gets
   * exactly five: one organization never consumes, blocks or sees the other's quota.
   */
  @Test
  void twoOrganizationsRacingAtOnceKeepTheirOwnQuota() throws Exception {
    TenantId a = quota.organizationOnFree("Corrida A");
    TenantId b = quota.organizationOnFree("Corrida B");
    TenantAccess ownerOfA = resolver.resolve(member(a, MembershipRole.OWNER), a);
    TenantAccess ownerOfB = resolver.resolve(member(b, MembershipRole.OWNER), b);

    Map<String, Long> outcomes =
        race(20, index -> index % 2 == 0 ? ownerOfA : ownerOfB, null, false);

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(CREATED, 10L, REFUSED, 10L));
    for (TenantId tenant : List.of(a, b)) {
      assertThat(counter(tenant)).isEqualTo(5);
      assertThat(activeProjects(tenant)).isEqualTo(5);
    }
  }

  // ------------------------------------------------------------------------------ the race

  private Map<String, Long> raceOnHeldCounter(TenantId tenant, TenantAccess creator, int count)
      throws Exception {
    return race(count, index -> creator, tenant, true);
  }

  /**
   * Starts {@code count} creations together. With {@code holdCounter}, a separate connection holds
   * the usage row of {@code tenant} until PostgreSQL shows {@code count} transactions waiting on a
   * lock, then releases it; otherwise the creations only start together at a barrier.
   */
  private Map<String, Long> race(
      int count, Function<Integer, TenantAccess> creator, TenantId tenant, boolean holdCounter)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(count);
    CyclicBarrier start = new CyclicBarrier(count);
    List<Future<String>> results = new ArrayList<>();
    Connection holder = null;
    try {
      if (holdCounter) {
        holder = PostgresTestDatabase.shared().connectAsSuperuser();
        holder.setAutoCommit(false);
        try (PreparedStatement lock =
            holder.prepareStatement("select 1 from public.usage where tenant_id = ? for update")) {
          lock.setObject(1, tenant.value());
          lock.executeQuery().close();
        }
      }
      for (int index = 0; index < count; index++) {
        TenantAccess access = creator.apply(index);
        String name = "Concorrente " + index;
        results.add(
            pool.submit(() -> {
              start.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
              try {
                create.execute(new CreateProjectCommand(access, name, null));
                return CREATED;
              } catch (ProjectQuotaExceededException refused) {
                return REFUSED;
              } catch (RuntimeException other) {
                return "unexpected " + other;
              }
            }));
      }
      if (holdCounter) {
        awaitLockWaiters(count);
        holder.rollback();
      }
      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      return outcomes.stream()
          .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    } finally {
      if (holder != null) {
        holder.rollback();
        holder.close();
      }
      pool.shutdownNow();
    }
  }

  // Polls PostgreSQL until it shows the creations waiting on a lock: the wait itself is the
  // database's, the poll only observes it.
  private static void awaitLockWaiters(int expected) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (number(
            "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                + " and query like '%from public.usage%for update%'")
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The creations never all waited on the usage lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  private AuthenticatedIdentity member(TenantId tenant, MembershipRole role) {
    String subject = "corrida-" + role + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static int number(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getInt(1);
      }
    }
  }
}
