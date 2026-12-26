package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.liquibase.autoconfigure.LiquibaseProperties;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The statement ceiling of the runtime pool (R-17) as the running application configures it.
 *
 * <ul>
 *   <li>Every runtime connection starts with the ceiling, inside and outside tenant transactions
 *       and in the integration API's read-only transactions; the migration role and the database
 *       administrator, who runs the operator runbooks, do not get it.
 *   <li>A statement that runs past it is cancelled, its transaction rolls back whole, and the
 *       failure is a transient data access failure, which the HTTP edge answers 503.
 *   <li>A lock wait in an adapter that bounds it with {@code lock_timeout} still fails as a lock
 *       wait (55P03), not as a cancelled statement.
 *   <li>The connection that carried the cancelled statement goes back to the pool clean: the next
 *       transaction on it has the same ceiling and no tenant.
 *   <li>Runaway statements on every pooled connection at once are all cancelled, and the pool
 *       serves the next request without waiting.
 * </ul>
 *
 * <p>The slow statements sleep just past the configured value, so the proof uses the production
 * setting instead of a shortened copy of it.
 */
@IntegrationTest
class StatementTimeoutIntegrationTest {

  private static final String CEILING = "8s";
  private static final double PAST_THE_CEILING_SECONDS = 8.5;

  private final TenantTransactionRunner runner;
  private final IntegrationTransactionRunner integration;
  private final JdbcClient jdbc;
  private final DataSource dataSource;
  private final LiquibaseProperties liquibase;

  @Autowired
  StatementTimeoutIntegrationTest(
      TenantTransactionRunner runner,
      IntegrationTransactionRunner integration,
      JdbcClient jdbc,
      DataSource dataSource,
      LiquibaseProperties liquibase) {
    this.runner = runner;
    this.integration = integration;
    this.jdbc = jdbc;
    this.dataSource = dataSource;
    this.liquibase = liquibase;
  }

  @BeforeAll
  static void createProbe() throws Exception {
    TenantIsolationProbe.createTable();
  }

  @Test
  void everyRuntimeConnectionStartsWithTheCeilingAndTheMigrationRoleDoesNot() throws Exception {
    TenantContext tenant = TenantIsolationProbe.newTenant();

    assertThat(runner.read(tenant, this::statementTimeout)).isEqualTo(CEILING);
    assertThat(statementTimeout()).as("outside a tenant transaction").isEqualTo(CEILING);
    try (Connection migrator =
            DriverManager.getConnection(
                liquibase.getUrl(), liquibase.getUser(), liquibase.getPassword());
        Statement statement = migrator.createStatement();
        ResultSet result = statement.executeQuery("show statement_timeout")) {
      result.next();
      assertThat(result.getString(1)).as("migration role").isEqualTo("0");
    }
    // The operator runbooks (service principal links, organization suspension) run as the database
    // administrator, outside the runtime pool: no ceiling cuts an administrative procedure.
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = administrator.createStatement();
        ResultSet result = statement.executeQuery("show statement_timeout")) {
      result.next();
      assertThat(result.getString(1)).as("database administrator").isEqualTo("0");
    }
  }

  /** The integration API's read-only transactions (API-07) run on the same pool and ceiling. */
  @Test
  void aRunawayStatementOfAnIntegrationReadIsCancelledToo() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    IntegrationAccess access =
        new IntegrationAccess(
            tenant.tenantId(),
            new ServicePrincipal("https://id.example.test/realms/nexus", "client"));

    assertThat(integration.read(access, this::statementTimeout)).isEqualTo(CEILING);
    assertThatThrownBy(() -> integration.read(access, () -> sleep(PAST_THE_CEILING_SECONDS)))
        .isInstanceOf(TransientDataAccessException.class)
        .rootCause()
        .hasMessageContaining("canceling statement due to statement timeout");
  }

  @Test
  void aStatementPastTheCeilingIsCancelledAndItsTransactionRollsBackWhole() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    long started = System.nanoTime();

    assertThatThrownBy(() ->
            runner.execute(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "written before");
                  return sleep(PAST_THE_CEILING_SECONDS);
                }))
        .isInstanceOf(TransientDataAccessException.class)
        .rootCause()
        .hasMessageContaining("canceling statement due to statement timeout");

    // The cancellation itself is proven by the message above; the duration proves the statement ran
    // up to the ceiling. The upper bound is loose so that a slow CI runner cannot fail it.
    Duration took = Duration.ofNanos(System.nanoTime() - started);
    assertThat(took).isBetween(Duration.ofSeconds(8), Duration.ofSeconds(12));
    assertThat(runner.read(tenant, () -> TenantIsolationProbe.visibleNotes(jdbc)))
        .as("the insert before the cancelled statement rolled back with it")
        .isEmpty();
  }

  @Test
  void aBoundedLockWaitStillFailsAsALockWaitBelowTheCeiling() throws Exception {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    runner.run(tenant, () -> TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "contended"));

    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      try (PreparedStatement bind =
          holder.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
        bind.setString(1, tenant.tenantId().toString());
        bind.execute();
      }
      try (Statement lock = holder.createStatement()) {
        lock.execute("select 1 from tenant_isolation_probe for update");
      }

      assertThatThrownBy(() ->
              runner.execute(
                  tenant,
                  () -> {
                    jdbc.sql("set local lock_timeout = '1s'").update();
                    return jdbc.sql("select 1 from tenant_isolation_probe for update")
                        .query(Integer.class)
                        .list();
                  }))
          .rootCause()
          .hasMessageContaining("lock timeout");
      holder.rollback();
    }
  }

  @Test
  void theConnectionOfACancelledStatementReturnsToThePoolClean() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    TenantContext next = TenantIsolationProbe.newTenant();
    assertThatThrownBy(() -> runner.execute(tenant, () -> sleep(PAST_THE_CEILING_SECONDS)))
        .isInstanceOf(TransientDataAccessException.class);

    // The test pool is small (4); four more transactions are certain to reuse that connection.
    for (int i = 0; i < 4; i++) {
      Map<String, Object> state =
          runner.read(
              next,
              () ->
                  Map.of(
                      "timeout", statementTimeout(),
                      "tenant", TenantIsolationProbe.policyTenant(jdbc)));
      assertThat(state).containsEntry("timeout", CEILING);
      assertThat(state).containsEntry("tenant", next.tenantId().value());
    }
    assertThat(statementTimeout()).isEqualTo(CEILING);
    assertThat(
            jdbc.sql("select current_setting('app.tenant_id', true)").query(String.class).single())
        .as("no tenant left on a pooled connection")
        .isNullOrEmpty();
  }

  /**
   * A saturated pool frees itself: as many runaway statements as the pool has connections are all
   * cancelled at the ceiling, and the application serves the next transaction right after. Without
   * the ceiling every later request would wait for a free connection until its own timeout.
   */
  @Test
  void runawayStatementsOnEveryPooledConnectionAreAllCancelledAndThePoolRecovers()
      throws Exception {
    int poolSize = 4;
    TenantContext tenant = TenantIsolationProbe.newTenant();
    ExecutorService threads = Executors.newFixedThreadPool(poolSize);
    try {
      List<Future<Throwable>> runaways = new ArrayList<>();
      for (int i = 0; i < poolSize; i++) {
        runaways.add(
            threads.submit(() -> {
              try {
                runner.read(tenant, () -> sleep(PAST_THE_CEILING_SECONDS));
                return null;
              } catch (RuntimeException failure) {
                return failure;
              }
            }));
      }
      for (Future<Throwable> runaway : runaways) {
        assertThat(runaway.get(20, TimeUnit.SECONDS))
            .isInstanceOf(TransientDataAccessException.class);
      }
    } finally {
      threads.shutdownNow();
    }

    long started = System.nanoTime();
    assertThat(runner.read(tenant, this::statementTimeout)).isEqualTo(CEILING);
    assertThat(Duration.ofNanos(System.nanoTime() - started))
        .as("served without waiting for a connection")
        .isLessThan(Duration.ofSeconds(1));
  }

  private String statementTimeout() {
    return jdbc.sql("show statement_timeout").query(String.class).single();
  }

  private Object sleep(double seconds) {
    return jdbc.sql("select pg_sleep(?)").param(seconds).query(Object.class).single();
  }
}
