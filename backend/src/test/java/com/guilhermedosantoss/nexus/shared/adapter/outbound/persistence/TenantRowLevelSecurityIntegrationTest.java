package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * Tenant isolation enforced by PostgreSQL Row-Level Security, end to end ({@code ISO-02}).
 *
 * <p>What runs: the production transaction runner ({@link JdbcTenantTransactionRunner}), a Hikari
 * pool connected as the runtime role {@code nexus_app}, and two tables that follow the baseline
 * exactly (verified by {@link TenantIsolationCatalog} in {@link #fixturesFollowTheBaseline()}): a
 * parent and a child referencing it through the composite key {@code (tenant_id, id)}. The tables
 * live in a fixture schema because the application has no tenant-scoped table yet; they never ship.
 *
 * <p>What it proves, for two organisations A and B with data of their own: each sees and changes
 * only its rows; reads, updates and deletes aimed at the other organisation silently match nothing;
 * writes that would place a row in the other organisation are rejected; without a tenant nothing is
 * visible or writable; and none of this depends on the statement filtering by tenant, on the order
 * in which a pooled connection served the tenants, or on a previous failure.
 *
 * <p>Two outcomes are deliberately told apart. A statement aimed at rows of another tenant affects
 * zero rows and raises no error: from inside tenant A those rows do not exist. A statement that
 * would write a row outside the current tenant fails with SQLSTATE 42501 ({@code WITH CHECK}).
 * Every test also checks the final state of both tenants, so a configuration that simply denied
 * everything could not pass: the positive reads are asserted as strictly as the negative ones.
 *
 * <p>The pool has a single connection, so every transaction of a test reuses the same PostgreSQL
 * session; that is what makes a leak through the pool observable instead of hypothetical.
 */
@IntegrationTest
class TenantRowLevelSecurityIntegrationTest {

  private static final String SCHEMA = "fixture_tenant_isolation";

  /** SQLSTATE of a row rejected by a policy or of a missing privilege. */
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  private static final String FOREIGN_KEY_VIOLATION = "23503";
  private static final String UNIQUE_VIOLATION = "23505";
  private static final String INVALID_TEXT_REPRESENTATION = "22P02";

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;

  private static TenantContext tenantA;
  private static TenantContext tenantB;
  private static UUID parentOfA;
  private static UUID secondParentOfA;
  private static UUID parentOfB;

  @BeforeAll
  static void createFixturesAndTwoOrganisations() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(SCHEMA);
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      for (String sql : FIXTURE_DDL) {
        statement.execute(sql);
      }
    }
    pool = TenantIsolationProbe.runtimePool("tenant-row-level-security", 1);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);

    tenantA = newTenant();
    tenantB = newTenant();
    parentOfA = UUID.randomUUID();
    secondParentOfA = UUID.randomUUID();
    parentOfB = UUID.randomUUID();
    runner.run(
        tenantA,
        () -> {
          insertParent(tenantA, parentOfA, "a-parent");
          insertParent(tenantA, secondParentOfA, "a-second-parent");
          insertChild(tenantA, UUID.randomUUID(), parentOfA, "a-child");
        });
    runner.run(
        tenantB,
        () -> {
          insertParent(tenantB, parentOfB, "b-parent");
          insertChild(tenantB, UUID.randomUUID(), parentOfB, "b-child");
        });
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  /**
   * The baseline as every tenant-scoped table must declare it. Indexes start with {@code tenant_id}
   * because every statement the policy touches is filtered by it.
   */
  private static final List<String> FIXTURE_DDL =
      List.of(
          "set search_path = " + SCHEMA,
          """
          create table parent_record (
            tenant_id uuid not null,
            id        uuid not null,
            label     text not null,
            primary key (tenant_id, id)
          )
          """,
          """
          create table child_record (
            tenant_id uuid not null,
            id        uuid not null,
            parent_id uuid not null,
            note      text not null,
            primary key (tenant_id, id),
            foreign key (tenant_id, parent_id) references parent_record (tenant_id, id)
          )
          """,
          "create index child_record_parent on child_record (tenant_id, parent_id)",
          "alter table parent_record enable row level security",
          "alter table parent_record force row level security",
          "alter table child_record enable row level security",
          "alter table child_record force row level security",
          """
          create policy parent_record_tenant_isolation on parent_record for all to nexus_app
            using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
            with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
          """,
          """
          create policy child_record_tenant_isolation on child_record for all to nexus_app
            using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
            with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
          """,
          "grant select, insert, update, delete on parent_record to nexus_app",
          "grant select, insert, update, delete on child_record to nexus_app");

  /** Each organisation reads exactly its own rows, parents and children alike. */
  @Test
  void eachOrganisationSeesExactlyItsOwnRows() {
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .containsExactly("a-parent", "a-second-parent");
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::childNotes))
        .containsExactly("a-child");
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .containsExactly("b-parent");
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::childNotes))
        .containsExactly("b-child");
  }

  /**
   * No statement below filters by tenant, and one even names the other organisation's row by its
   * identifier: the database alone decides what is visible.
   */
  @Test
  void statementsWithoutTenantFilterAreStillRestrictedByTheDatabase() {
    long parentsSeenByA =
        runner.read(
            tenantA,
            () ->
                jdbc.sql("select count(*) from " + SCHEMA + ".parent_record")
                    .query(Long.class)
                    .single());
    List<String> bParentSeenByA =
        runner.read(
            tenantA,
            () ->
                jdbc.sql("select label from " + SCHEMA + ".parent_record where id = ?")
                    .param(parentOfB)
                    .query(String.class)
                    .list());

    assertThat(parentsSeenByA).isEqualTo(2);
    assertThat(bParentSeenByA).as("B's parent looked up by id from A").isEmpty();
  }

  /** Writing inside the own organisation works; writing a row for the other one is rejected. */
  @Test
  void aRowCanBeWrittenForTheOwnOrganisationOnlyAndNeverForAnother() {
    UUID ownRow = UUID.randomUUID();
    runner.run(tenantA, () -> insertParent(tenantA, ownRow, "a-written-parent"));

    Throwable forB =
        catchThrowable(
            () -> runner.run(tenantA, () -> insertParent(tenantB, UUID.randomUUID(), "planted")));

    assertThat(sqlState(forB)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .contains("a-written-parent");
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .containsExactly("b-parent");
    runner.run(tenantA, () -> deleteParent(ownRow));
  }

  /** From A, B's rows do not exist: the statements match nothing and raise nothing. */
  @Test
  void updatesAndDeletesAimedAtAnotherOrganisationAffectNoRow() {
    int updated =
        runner.execute(
            tenantA,
            () ->
                jdbc.sql("update " + SCHEMA + ".parent_record set label = 'hijacked' where id = ?")
                    .param(parentOfB)
                    .update());
    int updatedByTenant =
        runner.execute(
            tenantA,
            () ->
                jdbc.sql(
                        "update "
                            + SCHEMA
                            + ".parent_record set label = 'hijacked'"
                            + " where tenant_id = ?")
                    .param(tenantB.tenantId().value())
                    .update());
    int deletedChildren =
        runner.execute(
            tenantA,
            () ->
                jdbc.sql("delete from " + SCHEMA + ".child_record where tenant_id = ?")
                    .param(tenantB.tenantId().value())
                    .update());

    assertThat(updated).isZero();
    assertThat(updatedByTenant).isZero();
    assertThat(deletedChildren).isZero();
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .containsExactly("b-parent");
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::childNotes))
        .containsExactly("b-child");
  }

  /**
   * Re-labelling an own row as another organisation's would hand it over. {@code WITH CHECK}
   * rejects the new row version. The parent used has no child, so the rejection can only come from
   * the policy and not from the foreign key.
   */
  @Test
  void anOwnRowCannotBeMovedToAnotherOrganisation() {
    Throwable moved =
        catchThrowable(() ->
            runner.run(
                tenantA,
                () ->
                    jdbc.sql("update " + SCHEMA + ".parent_record set tenant_id = ? where id = ?")
                        .param(tenantB.tenantId().value())
                        .param(secondParentOfA)
                        .update()));

    assertThat(sqlState(moved)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .contains("a-second-parent");
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .containsExactly("b-parent");
  }

  /**
   * A child of A pointing at B's parent is rejected by the composite foreign key. Referential
   * checks ignore Row-Level Security, so only the key shape prevents this association.
   */
  @Test
  void aChildCannotReferenceAParentOfAnotherOrganisation() {
    Throwable crossReference =
        catchThrowable(() ->
            runner.run(
                tenantA, () -> insertChild(tenantA, UUID.randomUUID(), parentOfB, "dangling")));

    assertThat(sqlState(crossReference)).isEqualTo(FOREIGN_KEY_VIOLATION);
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::childNotes))
        .containsExactly("a-child");
  }

  /**
   * Outside a tenant transaction (no setting at all, or the empty value a finished transaction
   * leaves behind) nothing is visible, while both organisations demonstrably hold rows.
   */
  @Test
  void withoutTenantContextNothingIsVisible() throws SQLException {
    assertThat(countWithoutContext("parent_record")).isZero();
    assertThat(countWithoutContext("child_record")).isZero();
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .isNotEmpty();
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .isNotEmpty();
  }

  @Test
  void withoutTenantContextNothingCanBeWritten() {
    Throwable insert =
        catchThrowable(() ->
            jdbc.sql(
                    "insert into "
                        + SCHEMA
                        + ".parent_record (tenant_id, id, label)"
                        + " values (?, ?, 'orphan')")
                .param(tenantA.tenantId().value())
                .param(UUID.randomUUID())
                .update());

    assertThat(sqlState(insert)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .doesNotContain("orphan");
  }

  /**
   * A malformed tenant value is not silently treated as "no tenant": the cast in the policy fails
   * and the statement with it. Only test code can set such a value; production code cannot name the
   * setting at all ({@code TenantSettingOwnershipTest}).
   */
  @Test
  void aMalformedTenantValueFailsTheStatement() throws SQLException {
    try (Connection connection = pool.getConnection();
        Statement statement = connection.createStatement()) {
      connection.setAutoCommit(false);
      try {
        statement.execute("select set_config('app.tenant_id', 'not-a-uuid', true)");
        Throwable read =
            catchThrowable(
                () -> statement.executeQuery("select count(*) from " + SCHEMA + ".parent_record"));
        assertThat(sqlState(read)).isEqualTo(INVALID_TEXT_REPRESENTATION);
      } finally {
        connection.rollback();
        connection.setAutoCommit(true);
      }
    }
  }

  /**
   * A rolled-back transaction leaves neither its rows nor its tenant on the connection: the next
   * statement on the same session runs without tenant and sees nothing.
   */
  @Test
  void aRollbackLeavesNoTenantAndNoRowsBehind() throws SQLException {
    UUID discarded = UUID.randomUUID();
    int sessionBefore = jdbc.sql("select pg_backend_pid()").query(Integer.class).single();

    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenantA,
                () -> {
                  insertParent(tenantA, discarded, "rolled-back");
                  throw new IllegalStateException("abort after the insert");
                }));

    assertThat(failure).isInstanceOf(IllegalStateException.class);
    assertThat(jdbc.sql("select pg_backend_pid()").query(Integer.class).single())
        .as("same physical session")
        .isEqualTo(sessionBefore);
    assertThat(TenantIsolationProbe.policyTenant(jdbc)).isNull();
    assertThat(countWithoutContext("parent_record")).isZero();
    assertThat(runner.read(tenantA, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .doesNotContain("rolled-back");
  }

  /** One physical session serves A, then B, then A again; each sees only its own rows. */
  @Test
  void oneSessionServingAThenBThenAShowsEachOnlyItsOwnRows() {
    List<Integer> sessions = new ArrayList<>();
    List<List<String>> views = new ArrayList<>();
    for (TenantContext tenant : List.of(tenantA, tenantB, tenantA)) {
      runner.read(
          tenant,
          () -> {
            sessions.add(TenantIsolationProbe.backendPid(jdbc));
            views.add(parentLabels());
            return null;
          });
    }

    assertThat(Set.copyOf(sessions)).as("physical sessions used").hasSize(1);
    assertThat(views.get(0)).containsExactly("a-parent", "a-second-parent");
    assertThat(views.get(1)).containsExactly("b-parent");
    assertThat(views.get(2)).containsExactly("a-parent", "a-second-parent");
  }

  /**
   * A failed statement (a duplicate key) aborts its transaction; the next transaction, for another
   * organisation, on the same session, still sees only its own rows.
   */
  @Test
  void aFailedOperationDoesNotWeakenTheNextOne() {
    Throwable duplicate =
        catchThrowable(() -> runner.run(tenantA, () -> insertParent(tenantA, parentOfA, "again")));

    assertThat(sqlState(duplicate)).isEqualTo(UNIQUE_VIOLATION);
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::parentLabels))
        .containsExactly("b-parent");
    assertThat(TenantIsolationProbe.policyTenant(jdbc)).isNull();
  }

  /**
   * Two organisations write and read at the same time on a pool of two connections, forced to
   * interleave by a barrier inside the transactions. Every read must contain only the reader's
   * rows, and each organisation must end with exactly the rows it wrote.
   */
  @Test
  void concurrentOrganisationsKeepTheirRowsApart() throws Exception {
    TenantContext first = newTenant();
    TenantContext second = newTenant();
    int rounds = 25;
    try (HikariDataSource sharedPool = TenantIsolationProbe.runtimePool("rls-concurrency", 2)) {
      JdbcClient client = JdbcClient.create(sharedPool);
      JdbcTenantTransactionRunner concurrentRunner =
          new JdbcTenantTransactionRunner(new JdbcTransactionManager(sharedPool), sharedPool);
      CyclicBarrier bothInsideTransaction = new CyclicBarrier(2);
      ExecutorService workers = Executors.newFixedThreadPool(2);
      try {
        List<Future<List<String>>> results = new ArrayList<>();
        for (TenantContext tenant : List.of(first, second)) {
          results.add(
              workers.submit(() -> {
                List<String> foreign = new ArrayList<>();
                for (int round = 0; round < rounds; round++) {
                  String label = tenant.tenantId().value() + "-" + round;
                  List<String> seen =
                      concurrentRunner.execute(
                          tenant,
                          () -> {
                            client
                                .sql(
                                    "insert into "
                                        + SCHEMA
                                        + ".parent_record"
                                        + " (tenant_id, id, label) values (?, ?, ?)")
                                .param(tenant.tenantId().value())
                                .param(UUID.randomUUID())
                                .param(label)
                                .update();
                            await(bothInsideTransaction);
                            return client
                                .sql("select label from " + SCHEMA + ".parent_record")
                                .query(String.class)
                                .list();
                          });
                  seen.stream()
                      .filter(other -> !other.startsWith(tenant.tenantId().value().toString()))
                      .forEach(foreign::add);
                }
                return foreign;
              }));
        }
        for (Future<List<String>> result : results) {
          assertThat(result.get(60, TimeUnit.SECONDS))
              .as("rows of the other organisation")
              .isEmpty();
        }
      } finally {
        workers.shutdownNow();
      }
      for (TenantContext tenant : List.of(first, second)) {
        assertThat(
                concurrentRunner.read(
                    tenant,
                    () ->
                        client
                            .sql("select count(*) from " + SCHEMA + ".parent_record")
                            .query(Long.class)
                            .single()))
            .isEqualTo(rounds);
      }
    }
  }

  /**
   * The statements of a tenant transaction run as the runtime role, which can neither switch off
   * the protection nor step around it: disabling Row-Level Security, dropping a policy, truncating
   * (which ignores Row-Level Security) and assuming the owner role all fail.
   */
  @Test
  void theRuntimeRoleCannotSwitchOffOrBypassTheProtection() {
    assertThat(
            runner.read(
                tenantA, () -> jdbc.sql("select current_user").query(String.class).single()))
        .isEqualTo(PostgresTestDatabase.RUNTIME_ROLE);

    for (String bypass :
        List.of(
            "alter table " + SCHEMA + ".parent_record disable row level security",
            "alter table " + SCHEMA + ".parent_record no force row level security",
            "drop policy parent_record_tenant_isolation on " + SCHEMA + ".parent_record",
            "truncate " + SCHEMA + ".child_record",
            "set role " + PostgresTestDatabase.MIGRATION_ROLE)) {
      Throwable refused = catchThrowable(() -> jdbc.sql(bypass).update());
      assertThat(sqlState(refused)).as(bypass).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(runner.read(tenantB, TenantRowLevelSecurityIntegrationTest::childNotes))
        .containsExactly("b-child");
  }

  /** The fixtures are the baseline, not an approximation of it. */
  @Test
  void fixturesFollowTheBaseline() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(TenantIsolationCatalog.violations(connection, SCHEMA, Set.of())).isEmpty();
    }
  }

  private static TenantContext newTenant() {
    return new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  }

  private static void insertParent(TenantContext tenant, UUID id, String label) {
    jdbc.sql("insert into " + SCHEMA + ".parent_record (tenant_id, id, label) values (?, ?, ?)")
        .param(tenant.tenantId().value())
        .param(id)
        .param(label)
        .update();
  }

  private static void insertChild(TenantContext tenant, UUID id, UUID parentId, String note) {
    jdbc.sql(
            "insert into "
                + SCHEMA
                + ".child_record (tenant_id, id, parent_id, note)"
                + " values (?, ?, ?, ?)")
        .param(tenant.tenantId().value())
        .param(id)
        .param(parentId)
        .param(note)
        .update();
  }

  private static void deleteParent(UUID id) {
    jdbc.sql("delete from " + SCHEMA + ".parent_record where id = ?").param(id).update();
  }

  /** Labels visible to the current transaction, deliberately without any tenant filter. */
  private static List<String> parentLabels() {
    return jdbc.sql("select label from " + SCHEMA + ".parent_record order by label")
        .query(String.class)
        .list();
  }

  private static List<String> childNotes() {
    return jdbc.sql("select note from " + SCHEMA + ".child_record order by note")
        .query(String.class)
        .list();
  }

  /** Count on the pooled session outside any tenant transaction. */
  private static long countWithoutContext(String table) {
    return jdbc.sql("select count(*) from " + SCHEMA + "." + table).query(Long.class).single();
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
          "The other organisation never reached the barrier", interrupted);
    }
  }
}
