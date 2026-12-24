package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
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
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The person's organizations ({@code ORG-03}) on PostgreSQL, as the runtime role, through the real
 * lookup, resolver, permission guard, transaction runner and audit trail.
 *
 * <p>The setup is the example of the requirement: Guilherme is OWNER of A, MANAGER of B and MEMBER
 * of C, was removed from D, and is a member of the suspended E. Every assertion about what was
 * stored is read back as the superuser, from the tables.
 */
@IntegrationTest
class OrganizationWorkspaceIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);

  @Autowired private ListMyOrganizationsUseCase listMine;
  @Autowired private GetOrganizationUseCase get;
  @Autowired private UpdateOrganizationSettingsUseCase update;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private JdbcClient runtime;

  private TenantAccessScenario scenario;
  private AuthenticatedIdentity guilherme;
  private AuthenticatedIdentity outsider;
  private TenantId a;
  private TenantId b;
  private TenantId c;
  private TenantId d;
  private TenantId e;

  @BeforeEach
  void guilhermeInFiveOrganizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    guilherme = register("guilherme");
    outsider = register("outsider");
    a = scenario.organization("Empresa A");
    b = scenario.organization("Empresa B");
    c = scenario.organization("Empresa C");
    d = scenario.organization("Empresa D");
    e = scenario.organization("Empresa E");
    scenario.grant(a, guilherme.identityId(), MembershipRole.OWNER);
    scenario.grant(b, guilherme.identityId(), MembershipRole.MANAGER);
    scenario.grant(c, guilherme.identityId(), MembershipRole.MEMBER);
    scenario.grant(d, guilherme.identityId(), MembershipRole.ADMIN);
    scenario.grant(e, guilherme.identityId(), MembershipRole.VIEWER);
    TenantAccessScenario.revoke(d, guilherme.identityId());
    TenantAccessScenario.suspend(e);
    scenario.grant(b, outsider.identityId(), MembershipRole.OWNER);
  }

  // ------------------------------------------------------------------------------------ the list

  /**
   * Scenarios 2 to 6: active memberships, each with its own role; revoked absent; suspended shown.
   */
  @Test
  void theListShowsEachActiveMembershipWithItsRoleAndTheSuspendedOneWithItsStatus() {
    List<MyOrganization> mine = listMine.execute(guilherme);

    assertThat(mine).extracting(MyOrganization::id).containsExactlyInAnyOrder(a, b, c, e);
    assertThat(mine).extracting(MyOrganization::slug).isSorted();
    assertThat(role(mine, a)).isEqualTo(TenantRole.OWNER);
    assertThat(role(mine, b)).isEqualTo(TenantRole.MANAGER);
    assertThat(role(mine, c)).isEqualTo(TenantRole.MEMBER);
    assertThat(mine)
        .filteredOn(organization -> organization.id().equals(e))
        .singleElement()
        .satisfies(organization -> {
          assertThat(organization.status()).isEqualTo(OrganizationStatus.SUSPENDED);
          assertThat(organization.role()).isEqualTo(TenantRole.VIEWER);
        });
    assertThat(mine)
        .filteredOn(organization -> organization.id().equals(a))
        .singleElement()
        .satisfies(organization -> assertThat(organization.name()).startsWith("Empresa A"));
  }

  /** Scenario 1, and the same lookup never reveals another person's organizations. */
  @Test
  void aPersonWithoutOrganizationsGetsAnEmptyListAndNobodySeesAnotherPersonsList() {
    AuthenticatedIdentity newcomer = register("newcomer");

    assertThat(listMine.execute(newcomer)).isEmpty();
    assertThat(listMine.execute(outsider)).extracting(MyOrganization::id).containsExactly(b);
    assertThat(
            listMine.execute(
                new AuthenticatedIdentity(
                    guilherme.identityId(), TestIdentityProvider.ISSUER, "someone-else")))
        .as("the lookup goes by issuer and subject, not by the identifier carried along")
        .isEmpty();
  }

  /** The runtime role reaches the names only through the lookup, never by reading the tables. */
  @Test
  void theRuntimeRoleCannotListOrganizationsWithoutTheLookup() {
    assertThat(runtime.sql("select count(*) from public.tenants").query(Long.class).single())
        .isZero();
    assertThat(runtime.sql("select count(*) from public.memberships").query(Long.class).single())
        .isZero();
  }

  // ------------------------------------------------------------------------------------ reading

  /** Scenarios 4, 6 to 9: the role is per organization; revoked, unknown and foreign are 404. */
  @Test
  void eachOrganizationIsReadWithItsOwnRoleAndNothingElseIsReachable() {
    assertThat(get.execute(resolver.resolve(guilherme, a)).role()).isEqualTo(TenantRole.OWNER);
    assertThat(get.execute(resolver.resolve(guilherme, b)).role()).isEqualTo(TenantRole.MANAGER);
    assertThat(get.execute(resolver.resolve(guilherme, c)).role()).isEqualTo(TenantRole.MEMBER);

    assertThatThrownBy(() -> resolver.resolve(guilherme, d))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(guilherme, e))
        .isInstanceOf(TenantSuspendedException.class);
    assertThatThrownBy(() -> resolver.resolve(guilherme, new TenantId(UUID.randomUUID())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(outsider, a))
        .isInstanceOf(TenantNotFoundException.class);
  }

  // ------------------------------------------------------------------------------------ settings

  @Test
  void theOwnerRenamesAndTheStoreAndTheTrailAgree() throws SQLException {
    OrganizationDetails before = get.execute(resolver.resolve(guilherme, a));

    OrganizationDetails after =
        update.execute(command(guilherme, a, "  Empresa   A Renomeada ", before.version()));

    assertThat(after.name()).isEqualTo("Empresa A Renomeada");
    assertThat(after.version()).isEqualTo(before.version() + 1);
    assertThat(stored(a)).isEqualTo("Empresa A Renomeada " + (before.version() + 1));
    assertThat(
            text(
                "select actor_identity_id || ' ' || resource_type || ' ' || resource_id"
                    + " from public.audit_events where tenant_id = ? and action = 'organization.renamed'",
                a.value()))
        .containsExactly(guilherme.identityId() + " organization " + a);
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed' and resource_id like '%Renomeada%'",
                a.value()))
        .as("the name never enters the trail")
        .containsExactly("0");
  }

  /** Scenarios 11 to 13: MANAGER and MEMBER are refused; the stored row does not move. */
  @Test
  void otherRolesAreRefusedAndNothingIsStored() throws SQLException {
    String beforeB = stored(b);
    String beforeC = stored(c);

    assertThatThrownBy(() -> update.execute(command(guilherme, b, "Tomada", 0)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> update.execute(command(guilherme, c, "Tomada", 0)))
        .isInstanceOf(PermissionDeniedException.class);

    assertThat(stored(b)).isEqualTo(beforeB);
    assertThat(stored(c)).isEqualTo(beforeC);
  }

  @Test
  void anOlderVersionIsRefusedAndWritesNothing() throws SQLException {
    update.execute(command(guilherme, a, "Primeira", 0));

    assertThatThrownBy(() -> update.execute(command(guilherme, a, "Segunda", 0)))
        .isInstanceOf(StaleOrganizationVersionException.class);
    assertThat(stored(a)).isEqualTo("Primeira 1");
  }

  /**
   * {@code API-04}, many writers: ten changes from version 0 start together at a barrier, each on
   * its own transaction and connection. The version comparison inside the update statement lets
   * exactly one commit; the nine others are failed preconditions that write nothing. The trail
   * holds exactly the one confirmed change, and a client that reads the new version changes it
   * normally.
   */
  @Test
  void tenChangesFromTheSameVersionConfirmExactlyOneAndTheNextReaderContinues() throws Exception {
    int writers = 10;
    CyclicBarrier start = new CyclicBarrier(writers);
    ExecutorService pool = Executors.newFixedThreadPool(writers);
    List<Future<Throwable>> outcomes = new ArrayList<>();
    try {
      for (int index = 0; index < writers; index++) {
        String name = "Concorrente " + index;
        outcomes.add(
            pool.submit(() -> {
              start.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
              try {
                update.execute(command(guilherme, a, name, 0));
                return null;
              } catch (RuntimeException refused) {
                return refused;
              }
            }));
      }
      List<Throwable> results = new ArrayList<>();
      for (Future<Throwable> outcome : outcomes) {
        results.add(outcome.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }

      assertThat(results).filteredOn(result -> result == null).hasSize(1);
      assertThat(results)
          .filteredOn(result -> result != null)
          .hasSize(writers - 1)
          .allSatisfy(
              result -> assertThat(result).isInstanceOf(StaleOrganizationVersionException.class));
    } finally {
      pool.shutdownNow();
    }
    assertThat(stored(a)).startsWith("Concorrente ").endsWith(" 1");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("1");

    update.execute(command(guilherme, a, "Depois da disputa", 1));
    assertThat(stored(a)).isEqualTo("Depois da disputa 2");
  }

  /** Scenario 15: the audit insert happens, then fails; the rename is rolled back with it. */
  @Test
  void aFailingAuditRollsTheRenameBack() throws SQLException {
    UpdateOrganizationSettingsUseCase failing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            transactions,
            organizations,
            memberships,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit failure injected after the insert");
            });
    String before = stored(a);

    assertThatThrownBy(() -> failing.execute(command(guilherme, a, "Nunca", 0)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(stored(a)).isEqualTo(before);
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("0");
  }

  /** Scenarios 23 and 24: the OWNER is demoted or removed between resolution and change. */
  @Test
  void anOwnerWhoLostTheRoleAfterResolutionCannotRename() throws SQLException {
    TenantAccess resolvedAsOwner = resolver.resolve(guilherme, a);
    scenario.grant(a, outsider.identityId(), MembershipRole.OWNER);
    TenantAccessScenario.changeRole(a, guilherme.identityId(), "ADMIN");

    assertThatThrownBy(() ->
            update.execute(
                new UpdateOrganizationSettingsCommand(
                    resolvedAsOwner, "Tomada", VersionCondition.absent())))
        .isInstanceOf(MembershipChangedConcurrentlyException.class);

    TenantAccess outsiderAsOwner = resolver.resolve(outsider, a);
    TenantAccessScenario.revoke(a, outsider.identityId());
    assertThatThrownBy(() ->
            update.execute(
                new UpdateOrganizationSettingsCommand(
                    outsiderAsOwner, "Tomada", VersionCondition.wildcard())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(stored(a)).endsWith(" 0");
  }

  // ------------------------------------------------------------------------------------
  // concurrency

  /**
   * The status condition of the rename statement is not redundant. Suspension has no API yet, but
   * the operator may suspend an organization by runbook ({@code GOV-21}) at any moment. Here it
   * happens after the use case has read the organization as ACTIVE and checked it in the domain,
   * and before the guarded update: the update re-reads the committed row, no longer matches {@code
   * status = 'ACTIVE'}, writes nothing, and the caller is told its precondition no longer holds.
   * Without the condition, the suspended organization would be renamed.
   */
  @Test
  void anOrganizationSuspendedDuringTheRenameIsNotRenamed() throws Exception {
    CountDownLatch read = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    UpdateOrganizationSettingsUseCase pausing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            transactions,
            new PausingBeforeRename(organizations, read, release),
            memberships,
            audit);
    ExecutorService worker = Executors.newSingleThreadExecutor();
    try {
      Future<Throwable> rename =
          worker.submit(
              () -> catchThrowable(() -> pausing.execute(command(guilherme, a, "Durante", 0))));
      assertThat(read.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      TenantAccessScenario.suspend(a);
      release.countDown();

      assertThat(rename.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .isInstanceOf(StaleOrganizationVersionException.class);
    } finally {
      release.countDown();
      worker.shutdownNow();
    }
    assertThat(stored(a)).isEqualTo("Empresa A " + a.value() + " 0");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("0");
  }

  /**
   * Scenario 14, at the store: two transactions rename from version 0. The first holds its row lock
   * until PostgreSQL shows the second waiting on it, then commits; the second's update re-reads the
   * committed row, finds version 1 and writes nothing. Exactly one rename is stored.
   */
  @Test
  void twoRenamesFromTheSameVersionStoreExactlyOne() throws Exception {
    CountDownLatch firstWrote = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    TenantContext context = new TenantContext(a, guilherme.identityId());
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      Future<OptionalLong> first =
          workers.submit(() ->
              transactions.execute(
                  context,
                  () -> {
                    OptionalLong version =
                        organizations.rename(a, OrganizationName.of("Primeira"), 0);
                    firstWrote.countDown();
                    await(releaseFirst);
                    return version;
                  }));
      assertThat(firstWrote.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      Future<OptionalLong> second =
          workers.submit(() ->
              transactions.execute(
                  context, () -> organizations.rename(a, OrganizationName.of("Segunda"), 0)));
      awaitALockWaiter();
      releaseFirst.countDown();

      assertThat(first.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).hasValue(1);
      assertThat(second.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isEmpty();
    } finally {
      releaseFirst.countDown();
      workers.shutdownNow();
    }
    assertThat(stored(a)).isEqualTo("Primeira 1");
  }

  /**
   * Scenario 14, end to end: two OWNERs rename at once from the same version. One succeeds, the
   * other gets a failed precondition; the stored name is the winner's and the trail has one event.
   */
  @Test
  void twoOwnersRenamingAtOnceGetOneSuccessAndOneFailedPrecondition() throws Exception {
    scenario.grant(a, outsider.identityId(), MembershipRole.OWNER);
    CountDownLatch firstLocked = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    UpdateOrganizationSettingsUseCase pausing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            transactions,
            organizations,
            new PausingAfterLock(memberships, firstLocked, releaseFirst),
            audit);
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      Future<Throwable> first =
          workers.submit(
              () -> catchThrowable(() -> pausing.execute(command(guilherme, a, "Da Ana", 0))));
      assertThat(firstLocked.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      Future<Throwable> second =
          workers.submit(
              () -> catchThrowable(() -> update.execute(command(outsider, a, "Do Bruno", 0))));
      awaitALockWaiter();
      releaseFirst.countDown();

      assertThat(first.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isNull();
      assertThat(second.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .isInstanceOf(StaleOrganizationVersionException.class);
    } finally {
      releaseFirst.countDown();
      workers.shutdownNow();
    }
    assertThat(stored(a)).isEqualTo("Da Ana 1");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("1");
  }

  /** Scenario 22: reads of different organizations at the same time never cross. */
  @Test
  void concurrentReadsOfDifferentOrganizationsNeverCross() throws Exception {
    TenantAccess inA = resolver.resolve(guilherme, a);
    TenantAccess inB = resolver.resolve(guilherme, b);
    ExecutorService workers = Executors.newFixedThreadPool(4);
    try {
      List<Future<Boolean>> checks = new ArrayList<>();
      for (int round = 0; round < 40; round++) {
        TenantAccess access = round % 2 == 0 ? inA : inB;
        checks.add(
            workers.submit(() -> {
              OrganizationDetails read = get.execute(access);
              return read.id().equals(access.context().tenantId()) && read.role() == access.role();
            }));
      }
      for (Future<Boolean> check : checks) {
        assertThat(check.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      }
    } finally {
      workers.shutdownNow();
    }
  }

  // ------------------------------------------------------------------------------------ helpers

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private UpdateOrganizationSettingsCommand command(
      AuthenticatedIdentity person, TenantId organization, String name, long version) {
    return new UpdateOrganizationSettingsCommand(
        resolver.resolve(person, organization), name, VersionCondition.anyOf(Set.of(version)));
  }

  private static TenantRole role(List<MyOrganization> mine, TenantId organization) {
    return mine.stream()
        .filter(candidate -> candidate.id().equals(organization))
        .findFirst()
        .orElseThrow()
        .role();
  }

  private static String stored(TenantId organization) throws SQLException {
    return text(
            "select name || ' ' || version from public.tenants where id = ?", organization.value())
        .getFirst();
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)) {
        throw new AssertionError("never released");
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  /** A condition read from PostgreSQL, bounded by a deadline; never a guess about timing. */
  private static void awaitALockWaiter() throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (Long.parseLong(
            text(
                    "select count(*)::text from pg_stat_activity"
                        + " where usename = ? and wait_event_type = 'Lock'",
                    PostgresTestDatabase.RUNTIME_ROLE)
                .getFirst())
        == 0) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The second transaction never waited for the first one's lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
    }
  }

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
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

  /**
   * The real repository, paused just before the guarded rename statement: the organization has been
   * read and checked, and the use case is about to write.
   */
  private static final class PausingBeforeRename implements OrganizationRepository {
    private final OrganizationRepository delegate;
    private final CountDownLatch read;
    private final CountDownLatch release;

    PausingBeforeRename(
        OrganizationRepository delegate, CountDownLatch read, CountDownLatch release) {
      this.delegate = delegate;
      this.read = read;
      this.release = release;
    }

    @Override
    public void add(Organization organization) {
      delegate.add(organization);
    }

    @Override
    public Optional<Organization> findById(TenantId id) {
      return delegate.findById(id);
    }

    @Override
    public OptionalLong rename(TenantId id, OrganizationName name, long expectedVersion) {
      read.countDown();
      await(release);
      return delegate.rename(id, name, expectedVersion);
    }
  }

  /** The real repository, paused after its lock until the test releases it. */
  private static final class PausingAfterLock implements MembershipRepository {
    private final MembershipRepository delegate;
    private final CountDownLatch locked;
    private final CountDownLatch release;

    PausingAfterLock(MembershipRepository delegate, CountDownLatch locked, CountDownLatch release) {
      this.delegate = delegate;
      this.locked = locked;
      this.release = release;
    }

    @Override
    public void add(Membership membership) {
      delegate.add(membership);
    }

    @Override
    public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
      return delegate.find(tenantId, identityId);
    }

    @Override
    public LockedMemberships lockForAdministration(
        TenantId tenantId, IdentityId actor, IdentityId target) {
      LockedMemberships rows = delegate.lockForAdministration(tenantId, actor, target);
      locked.countDown();
      await(release);
      return rows;
    }

    @Override
    public void update(Membership membership) {
      delegate.update(membership);
    }
  }
}
