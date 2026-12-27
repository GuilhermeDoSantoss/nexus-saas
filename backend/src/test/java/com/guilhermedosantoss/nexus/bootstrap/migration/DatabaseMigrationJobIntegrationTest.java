package com.guilhermedosantoss.nexus.bootstrap.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The migration job against real PostgreSQL clusters provisioned like new environments ({@code
 * GOV-36}): each test gets its own cluster, never the shared test database.
 *
 * <p>What it proves: an empty database is migrated completely; a second run applies nothing; a
 * changeset that fails halfway leaves nothing behind, is not recorded and releases the lock; jobs
 * started together apply each changeset exactly once; the job refuses to run without its
 * credential; and the application's startup check refuses a schema that is behind its code and
 * accepts a current one, through the runtime role, which cannot read the migration history.
 */
@Tag("integration")
class DatabaseMigrationJobIntegrationTest {

  private PostgresTestDatabase database;

  @BeforeEach
  void aNewEnvironment() {
    database = PostgresTestDatabase.provisionedWithoutMigrations();
  }

  @AfterEach
  void discardIt() {
    database.stop();
  }

  @Test
  void anEmptyDatabaseIsMigratedCompletelyAndASecondRunAppliesNothing() throws SQLException {
    int changesets = SchemaCurrencyCheck.expectedChangesets().size();
    List<String> out = new ArrayList<>();

    assertThat(DatabaseMigrationJob.run(environment(), out::add, out::add)).isZero();
    assertThat(out)
        .containsExactly(
            "migration job: applied %d changeset(s); %d recorded"
                .formatted(changesets, changesets));
    assertThat(recorded()).isEqualTo(changesets);

    out.clear();
    assertThat(DatabaseMigrationJob.run(environment(), out::add, out::add)).isZero();
    assertThat(out)
        .containsExactly(
            "migration job: applied 0 changeset(s); %d recorded".formatted(changesets));
    assertThat(recorded()).isEqualTo(changesets);
    assertThat(lockHeld()).isFalse();
  }

  /** A changeset that fails halfway changes nothing, is not recorded and frees the lock. */
  @Test
  void aFailingChangesetLeavesNothingBehindAndReleasesTheLock() throws SQLException {
    DatabaseMigrations.apply(
        database.jdbcUrl(),
        PostgresTestDatabase.MIGRATION_ROLE,
        database.migrationPassword(),
        DatabaseMigrations.CHANGELOG);
    int before = recorded();

    assertThatThrownBy(() ->
            DatabaseMigrations.apply(
                database.jdbcUrl(),
                PostgresTestDatabase.MIGRATION_ROLE,
                database.migrationPassword(),
                "db/fixture/failing-migration/changelog.sql"))
        .isInstanceOf(DatabaseMigrations.MigrationFailedException.class)
        .hasMessageContaining("division by zero")
        .hasMessageNotContaining(database.migrationPassword());

    assertThat(recorded()).isEqualTo(before);
    assertThat(probeTableExists()).as("the created table was rolled back").isFalse();
    assertThat(lockHeld()).isFalse();
  }

  /**
   * Jobs started together: one applies everything, the others wait for the lock and find nothing.
   */
  @Test
  void concurrentJobsApplyEachChangesetExactlyOnce() throws Exception {
    int changesets = SchemaCurrencyCheck.expectedChangesets().size();
    CountDownLatch start = new CountDownLatch(1);
    List<CompletableFuture<DatabaseMigrations.Outcome>> jobs = new ArrayList<>();
    for (int index = 0; index < 3; index++) {
      jobs.add(
          CompletableFuture.supplyAsync(() -> {
            try {
              start.await();
            } catch (InterruptedException interrupted) {
              Thread.currentThread().interrupt();
              throw new IllegalStateException(interrupted);
            }
            return DatabaseMigrations.apply(
                database.jdbcUrl(),
                PostgresTestDatabase.MIGRATION_ROLE,
                database.migrationPassword(),
                DatabaseMigrations.CHANGELOG);
          }));
    }
    start.countDown();

    int applied = 0;
    for (CompletableFuture<DatabaseMigrations.Outcome> job : jobs) {
      applied += job.get(5, TimeUnit.MINUTES).applied();
    }
    assertThat(applied).as("each changeset applied once, whoever applied it").isEqualTo(changesets);
    assertThat(recorded()).isEqualTo(changesets);
    assertThat(duplicatedEntries()).isZero();
    assertThat(lockHeld()).isFalse();
  }

  @Test
  void theJobRefusesToRunWithoutItsCredential() {
    Map<String, String> withoutPassword = new HashMap<>(environment());
    withoutPassword.remove("NEXUS_DB_MIGRATOR_PASSWORD");
    List<String> err = new ArrayList<>();

    assertThat(DatabaseMigrationJob.run(withoutPassword, line -> {}, err::add)).isEqualTo(1);
    assertThat(err).singleElement().asString().contains("must be set");
  }

  /**
   * The application's startup check, through the runtime role: a current schema passes, a schema
   * missing one changeset (the job failed or did not run) stops the startup, an empty database too.
   */
  @Test
  void theStartupCheckRefusesASchemaBehindTheCode() throws SQLException {
    SchemaCurrencyCheck check = new SchemaCurrencyCheck(JdbcClient.create(runtimeDataSource()));
    DatabaseMigrations.apply(
        database.jdbcUrl(),
        PostgresTestDatabase.MIGRATION_ROLE,
        database.migrationPassword(),
        DatabaseMigrations.CHANGELOG);
    check.afterPropertiesSet();

    try (Connection admin = database.connectAsSuperuser();
        PreparedStatement forget =
            admin.prepareStatement("delete from public.databasechangelog where id = ?")) {
      forget.setString(1, "platform-missing-changesets-lookup");
      assertThat(forget.executeUpdate()).isOne();
    }
    assertThatThrownBy(check::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("1 changeset(s) not applied")
        .hasMessageContaining("platform-missing-changesets-lookup::nexus");
  }

  /**
   * The gauge behind the stuck-migration alert (OBS-07), read as the runtime role: 0 with the lock
   * free, 1 while a job that died left it taken, and not a number, never 0, when the database
   * cannot answer. The runtime role still cannot read the lock table itself.
   */
  @Test
  void theMigrationLockIsReportedThroughTheRuntimeRole() throws SQLException {
    DatabaseMigrations.apply(
        database.jdbcUrl(),
        PostgresTestDatabase.MIGRATION_ROLE,
        database.migrationPassword(),
        DatabaseMigrations.CHANGELOG);
    JdbcClient runtime = JdbcClient.create(runtimeDataSource());
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    new MigrationLockGauge(runtime).bindTo(meters);
    Gauge gauge = meters.get("nexus.migration.lock.held").gauge();

    assertThat(gauge.value()).isZero();
    setLock(true);
    assertThat(gauge.value()).isEqualTo(1);
    setLock(false);
    assertThat(gauge.value()).isZero();
    assertThatThrownBy(() ->
            runtime
                .sql("select locked from public.databasechangeloglock")
                .query(Boolean.class)
                .list())
        .hasStackTraceContaining("permission denied for table databasechangeloglock");

    database.stop();
    assertThat(gauge.value()).isNaN();
  }

  // What a killed job leaves behind: the row marked as locked, with no process holding it.
  private void setLock(boolean locked) throws SQLException {
    try (Connection admin = database.connectAsSuperuser();
        PreparedStatement update =
            admin.prepareStatement("update public.databasechangeloglock set locked = ?")) {
      update.setBoolean(1, locked);
      assertThat(update.executeUpdate()).isOne();
    }
  }

  private Map<String, String> environment() {
    return Map.of(
        "NEXUS_DB_URL", database.jdbcUrl(),
        "NEXUS_DB_MIGRATOR_USERNAME", PostgresTestDatabase.MIGRATION_ROLE,
        "NEXUS_DB_MIGRATOR_PASSWORD", database.migrationPassword());
  }

  private DriverManagerDataSource runtimeDataSource() {
    return new DriverManagerDataSource(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }

  private int recorded() throws SQLException {
    return count("select count(*) from public.databasechangelog");
  }

  private int duplicatedEntries() throws SQLException {
    return count(
        "select count(*) from (select id, author from public.databasechangelog"
            + " group by id, author having count(*) > 1) d");
  }

  private boolean lockHeld() throws SQLException {
    return count("select count(*) from public.databasechangeloglock where locked") > 0;
  }

  private boolean probeTableExists() throws SQLException {
    return count(
            "select count(*) from pg_catalog.pg_class where relname = 'failing_migration_probe'")
        > 0;
  }

  private int count(String sql) throws SQLException {
    try (Connection admin = database.connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(sql);
        ResultSet row = statement.executeQuery()) {
      row.next();
      return row.getInt(1);
    }
  }
}
