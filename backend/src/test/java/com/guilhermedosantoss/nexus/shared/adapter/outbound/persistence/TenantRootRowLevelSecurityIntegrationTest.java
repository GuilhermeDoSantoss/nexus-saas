package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.newTenant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * Row-Level Security of the tenant root, the migrated {@code tenants} table ({@code ORG-01}).
 *
 * <p>What runs: the production transaction runner, a pool connected as the runtime role {@code
 * nexus_app}, and the table exactly as Liquibase created it. The statements are written without any
 * tenant filter on purpose, so every result shows what the policy alone lets through.
 *
 * <p>What it proves, for two organizations A and B: each transaction sees exactly its own
 * organization; without a tenant, or with a malformed one, nothing is visible; a row can only be
 * created for the tenant the transaction is bound to; the runtime role cannot update, delete,
 * truncate or choose the status; a rolled back creation leaves nothing; and none of this depends on
 * the order in which one pooled session served the tenants, or on concurrency. Positive reads are
 * asserted as strictly as the negative ones, so a table that denied everything could not pass.
 */
@IntegrationTest
class TenantRootRowLevelSecurityIntegrationTest {

  /** SQLSTATE of a row rejected by a policy or of a missing privilege. */
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  private static final String INVALID_TEXT_REPRESENTATION = "22P02";

  private static final String VISIBLE_SLUGS = "select slug from public.tenants order by slug";

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;
  private static TenantContext tenantA;
  private static TenantContext tenantB;
  private static String slugA;
  private static String slugB;

  /**
   * The parameter is what makes this run after the migrations: resolving it starts the application
   * context, whose start-up runs Liquibase. Without it, a run of this class alone would reach the
   * database before {@code public.tenants} exists, and pass only when another class happened to
   * start the context first.
   */
  @BeforeAll
  static void createTwoOrganizations(@Autowired DataSource migratedApplicationDatabase) {
    pool = TenantIsolationProbe.runtimePool("tenant-root-row-level-security", 1);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
    tenantA = newTenant();
    tenantB = newTenant();
    slugA = newSlug("a");
    slugB = newSlug("b");
    runner.run(tenantA, () -> insertTenant(tenantA.tenantId().value(), slugA));
    runner.run(tenantB, () -> insertTenant(tenantB.tenantId().value(), slugB));
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  @Test
  void eachTransactionSeesExactlyItsOwnOrganization() {
    assertThat(runner.read(tenantA, TenantRootRowLevelSecurityIntegrationTest::visibleSlugs))
        .containsExactly(slugA);
    assertThat(runner.read(tenantB, TenantRootRowLevelSecurityIntegrationTest::visibleSlugs))
        .containsExactly(slugB);
  }

  /** Positive control: both rows exist, so the reads above are filtered, not empty by accident. */
  @Test
  void bothOrganizationsAreStored() throws SQLException {
    assertThat(storedSlugs(tenantA.tenantId().value(), tenantB.tenantId().value()))
        .containsExactlyInAnyOrder(slugA, slugB);
  }

  @Test
  void withoutATenantNothingIsVisible() {
    assertThat(visibleSlugs()).isEmpty();
    assertThat(TenantIsolationProbe.policyTenant(jdbc)).isNull();
  }

  /** A malformed setting fails the statement instead of matching anything. */
  @Test
  void aMalformedTenantSettingFailsClosed() throws SQLException {
    try (Connection runtime = runtimeConnection()) {
      runtime.setAutoCommit(false);
      try (Statement statement = runtime.createStatement()) {
        statement.execute("select set_config('app.tenant_id', 'not-a-uuid', true)");
        Throwable failure =
            catchThrowable(() -> statement.executeQuery("select slug from public.tenants"));
        assertThat(sqlState(failure)).isEqualTo(INVALID_TEXT_REPRESENTATION);
      } finally {
        runtime.rollback();
      }
    }
  }

  /** WITH CHECK: a transaction bound to A cannot create B, nor any organization but A. */
  @Test
  void aRowCanOnlyBeCreatedForTheBoundTenant() throws SQLException {
    UUID stranger = newTenant().tenantId().value();

    Throwable other =
        catchThrowable(() -> runner.run(tenantA, () -> insertTenant(stranger, newSlug("x"))));
    Throwable existing =
        catchThrowable(
            () -> runner.run(tenantA, () -> insertTenant(tenantB.tenantId().value(), "dup")));

    assertThat(sqlState(other)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(sqlState(existing)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(storedSlugs(stranger)).isEmpty();
  }

  /**
   * UPDATE only on (name, version), no DELETE or TRUNCATE, and INSERT only on (id, slug, name):
   * even on its own row, the runtime role cannot change the identifier, the slug, the status or the
   * creation time ({@code ORG-03} added only the name and its version).
   */
  @Test
  void theRuntimeRoleCannotChangeRemoveOrChooseTheStateOfAnOrganization() {
    UUID own = tenantA.tenantId().value();
    for (String statement :
        List.of(
            "update public.tenants set id = '" + UUID.randomUUID() + "'",
            "update public.tenants set slug = 'renamed-slug'",
            "update public.tenants set status = 'SUSPENDED'",
            "update public.tenants set created_at = now() - interval '1 year'",
            "delete from public.tenants",
            "truncate public.tenants",
            "insert into public.tenants (id, slug, name, status) values ('"
                + own
                + "', 'with-status', 'With status', 'SUSPENDED')",
            "insert into public.tenants (id, slug, name, version) values ('"
                + own
                + "', 'with-version', 'With version', 5)")) {
      Throwable failure =
          catchThrowable(() -> runner.run(tenantA, () -> jdbc.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(runner.read(tenantA, TenantRootRowLevelSecurityIntegrationTest::visibleSlugs))
        .containsExactly(slugA);
  }

  /**
   * The name and the version of the organization bound to the transaction can change ({@code
   * ORG-03}); the same statement aimed at another organization changes nothing, because the
   * canonical policy hides that row.
   */
  @Test
  void theRuntimeRoleRenamesOnlyTheOrganizationOfItsTransaction() {
    TenantContext tenantC = newTenant();
    String slugC = newSlug("c");
    runner.run(tenantC, () -> insertTenant(tenantC.tenantId().value(), slugC));

    int own =
        runner.execute(
            tenantC,
            () ->
                jdbc.sql(
                        "update public.tenants set name = 'Renomeada', version = version + 1"
                            + " where id = ? and version = 0")
                    .param(tenantC.tenantId().value())
                    .update());
    int other =
        runner.execute(
            tenantC,
            () ->
                jdbc.sql("update public.tenants set name = 'Tomada' where id = ?")
                    .param(tenantB.tenantId().value())
                    .update());

    assertThat(own).isEqualTo(1);
    assertThat(other).isZero();
    assertThat(
            runner.read(
                tenantC,
                () ->
                    jdbc.sql("select name || ' ' || version from public.tenants")
                        .query(String.class)
                        .single()))
        .isEqualTo("Renomeada 1");
    assertThat(
            runner.read(
                tenantB,
                () -> jdbc.sql("select name from public.tenants").query(String.class).single()))
        .isNotEqualTo("Tomada");
  }

  /** The database fills the state of a new organization, whatever the application sends. */
  @Test
  void aNewOrganizationStartsActiveAtVersionZeroWithTheDatabaseTime() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select status, version, created_at > now() - interval '1 hour'"
                    + " from public.tenants where id = ?")) {
      statement.setObject(1, tenantA.tenantId().value());
      try (ResultSet row = statement.executeQuery()) {
        assertThat(row.next()).isTrue();
        assertThat(row.getString(1)).isEqualTo("ACTIVE");
        assertThat(row.getLong(2)).isZero();
        assertThat(row.getBoolean(3)).isTrue();
      }
    }
  }

  @Test
  void aRolledBackCreationLeavesNothing() throws SQLException {
    TenantContext tenant = newTenant();

    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  insertTenant(tenant.tenantId().value(), newSlug("rollback"));
                  throw new IllegalStateException("failure after the insert");
                }));

    assertThat(failure).hasMessage("failure after the insert");
    assertThat(storedSlugs(tenant.tenantId().value())).isEmpty();
    assertThat(runner.read(tenant, TenantRootRowLevelSecurityIntegrationTest::visibleSlugs))
        .isEmpty();
  }

  /** One physical session serves A, B and A again: nothing of a tenant stays on the session. */
  @Test
  void aReusedSessionNeverCarriesATenantOver() {
    List<Integer> sessions = new ArrayList<>();
    List<List<String>> views = new ArrayList<>();
    for (TenantContext tenant : List.of(tenantA, tenantB, tenantA)) {
      runner.read(
          tenant,
          () -> {
            sessions.add(TenantIsolationProbe.backendPid(jdbc));
            views.add(visibleSlugs());
            return null;
          });
    }

    assertThat(Set.copyOf(sessions)).as("physical sessions used").hasSize(1);
    assertThat(views).containsExactly(List.of(slugA), List.of(slugB), List.of(slugA));
    assertThat(visibleSlugs()).isEmpty();
  }

  /**
   * Two organizations are created and read at the same time, forced to interleave inside their
   * transactions by a barrier. Each sees only itself, before and after the other commits.
   */
  @Test
  void concurrentCreationsKeepTheOrganizationsApart() throws Exception {
    List<TenantContext> tenants = List.of(newTenant(), newTenant());
    try (HikariDataSource sharedPool = TenantIsolationProbe.runtimePool("tenant-root-pair", 2)) {
      JdbcClient client = JdbcClient.create(sharedPool);
      JdbcTenantTransactionRunner concurrentRunner =
          new JdbcTenantTransactionRunner(new JdbcTransactionManager(sharedPool), sharedPool);
      CyclicBarrier bothInserted = new CyclicBarrier(2);
      ExecutorService workers = Executors.newFixedThreadPool(2);
      try {
        List<Future<List<UUID>>> seen = new ArrayList<>();
        for (TenantContext tenant : tenants) {
          seen.add(
              workers.submit(() ->
                  concurrentRunner.execute(
                      tenant,
                      () -> {
                        client
                            .sql("insert into public.tenants (id, slug, name) values (?, ?, ?)")
                            .param(tenant.tenantId().value())
                            .param(newSlug("pair"))
                            .param("Concurrent organization")
                            .update();
                        await(bothInserted);
                        return client.sql("select id from public.tenants").query(UUID.class).list();
                      })));
        }
        for (int index = 0; index < tenants.size(); index++) {
          assertThat(seen.get(index).get(30, TimeUnit.SECONDS))
              .containsExactly(tenants.get(index).tenantId().value());
        }
      } finally {
        workers.shutdownNow();
      }
    }
    for (TenantContext tenant : tenants) {
      assertThat(
              runner.read(
                  tenant, () -> jdbc.sql("select id from public.tenants").query(UUID.class).list()))
          .containsExactly(tenant.tenantId().value());
    }
  }

  /**
   * Besides the runtime role, only the lookup role reaches the table, and only as the membership
   * lookup needs (ORG-06, ADR-013): SELECT on {@code id} and {@code status}, nothing else, no table
   * privilege, no write. Name and slug stay unreadable to it. Nothing reaches PUBLIC.
   */
  @Test
  void noOtherRoleCanReachTheTableBeyondTheDeclaredLookupRead() throws SQLException {
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement();
        ResultSet row =
            statement.executeQuery(
                """
                select has_table_privilege('nexus_lookup', 'public.tenants',
                         'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER'),
                       (select string_agg(attname, ',' order by attname)
                          from pg_attribute
                         where attrelid = 'public.tenants'::regclass and attnum > 0
                           and not attisdropped
                           and has_column_privilege('nexus_lookup', attrelid, attname, 'SELECT')),
                       has_any_column_privilege('nexus_lookup', 'public.tenants',
                         'INSERT,UPDATE,REFERENCES'),
                       exists (select 1
                                 from pg_class c, aclexplode(c.relacl) acl
                                where c.oid = 'public.tenants'::regclass and acl.grantee = 0)
                """)) {
      row.next();
      assertThat(row.getBoolean(1)).as("lookup table privilege").isFalse();
      assertThat(row.getString(2))
          .as("columns the lookup role may read")
          .isEqualTo("id,name,slug,status");
      assertThat(row.getBoolean(3)).as("lookup column write privilege").isFalse();
      assertThat(row.getBoolean(4)).as("privilege granted to PUBLIC").isFalse();
    }
  }

  private static List<String> visibleSlugs() {
    return jdbc.sql(VISIBLE_SLUGS).query(String.class).list();
  }

  private static void insertTenant(UUID id, String slug) {
    jdbc.sql("insert into public.tenants (id, slug, name) values (?, ?, ?)")
        .param(id)
        .param(slug)
        .param("Organization " + slug)
        .update();
  }

  /** Read as the container superuser, whom Row-Level Security does not filter. */
  private static List<String> storedSlugs(UUID... ids) throws SQLException {
    List<String> slugs = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement("select slug from public.tenants where id = any (?)")) {
      statement.setArray(1, superuser.createArrayOf("uuid", ids));
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          slugs.add(row.getString(1));
        }
      }
    }
    return slugs;
  }

  private static Connection runtimeConnection() throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    return DriverManager.getConnection(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }

  /** Unique across tests that share the database. */
  private static String newSlug(String prefix) {
    return prefix + "-" + UUID.randomUUID().toString().substring(0, 13);
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }

  private static void await(CyclicBarrier barrier) {
    try {
      barrier.await(10, TimeUnit.SECONDS);
    } catch (Exception interrupted) {
      throw new IllegalStateException(
          "The other organization never reached the barrier", interrupted);
    }
  }
}
