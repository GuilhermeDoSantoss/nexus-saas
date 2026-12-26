package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.backendPid;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.insert;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.newTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.policyTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.visibleNotes;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.visibleTenants;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;

/**
 * Proves, against a real PostgreSQL, that a tenant transaction shows exactly one tenant and that
 * nothing of it survives on the connection afterwards.
 *
 * <p><strong>Why a pool of one connection.</strong> Every transaction of this class runs on the
 * same physical connection. If the tenant of one transaction outlived it, the next statement on
 * that connection would see it, so "no leak through the pool" is observed directly instead of being
 * inferred. Each test also checks the backend process id where the reuse matters.
 *
 * <p><strong>What is observed.</strong> Not only the session setting: the tests read and write a
 * table protected by Row-Level Security, with statements that carry no tenant filter. What a
 * transaction can see is decided by the database alone.
 *
 * <p>The application context is started only so the migrations (and with them the privileges of the
 * runtime role) are in place. The runner under test is built here over its own pool.
 */
@IntegrationTest
class JdbcTenantTransactionRunnerIntegrationTest {

  /** PostgreSQL SQLSTATE of a row rejected by a Row-Level Security policy. */
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  /** PostgreSQL SQLSTATE of a write attempted in a read-only transaction. */
  private static final String READ_ONLY_SQL_TRANSACTION = "25006";

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;

  @BeforeAll
  static void createProbeAndSingleConnectionPool() throws SQLException {
    TenantIsolationProbe.createTable();
    pool = TenantIsolationProbe.runtimePool("tenant-context-single-connection", 1);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  // ---------------------------------------------------------------------------------------------
  // Binding and visibility
  // ---------------------------------------------------------------------------------------------

  /**
   * The very first statement the work issues already runs with the tenant bound, and it runs on the
   * connection of the transaction even though it goes through a separately created client.
   */
  @Test
  void theTenantIsBoundBeforeTheWorkIssuesItsFirstStatement() {
    TenantContext tenant = newTenant();
    JdbcClient anotherClientOfTheSamePool = JdbcClient.create(pool);

    List<Object> observed =
        runner.execute(
            tenant,
            () ->
                List.of(
                    policyTenant(jdbc),
                    backendPid(jdbc),
                    policyTenant(anotherClientOfTheSamePool),
                    backendPid(anotherClientOfTheSamePool)));

    assertThat(observed.get(0)).isEqualTo(tenant.tenantId().value());
    assertThat(observed.get(2)).isEqualTo(tenant.tenantId().value());
    assertThat(observed.get(3)).isEqualTo(observed.get(1));
  }

  @Test
  void aTenantSeesItsOwnRowsAndNeverThoseOfAnotherTenant() {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();
    runner.run(tenantA, () -> insert(jdbc, tenantA.tenantId(), "row of A"));
    runner.run(tenantB, () -> insert(jdbc, tenantB.tenantId(), "row of B"));

    assertThat(runner.read(tenantA, () -> visibleNotes(jdbc))).containsExactly("row of A");
    assertThat(runner.read(tenantB, () -> visibleNotes(jdbc))).containsExactly("row of B");
    assertThat(runner.read(tenantA, () -> visibleTenants(jdbc)))
        .containsExactly(tenantA.tenantId().value());
  }

  /** {@code WITH CHECK}: a transaction of A cannot plant a row that belongs to B. */
  @Test
  void writingARowOfAnotherTenantIsRejectedByTheDatabase() {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();

    Throwable failure =
        catchThrowable(
            () -> runner.run(tenantA, () -> insert(jdbc, tenantB.tenantId(), "planted in B")));

    assertThat(failure).isInstanceOf(DataAccessException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(runner.read(tenantB, () -> visibleNotes(jdbc))).isEmpty();
  }

  /**
   * Fail closed at the database: the same connection, used outside a tenant transaction, sees no
   * row at all and cannot write one, although rows of a tenant were committed a moment before.
   */
  @Test
  void withoutATenantTransactionNoRowIsVisibleAndNoRowCanBeWritten() {
    TenantContext tenant = newTenant();
    runner.run(tenant, () -> insert(jdbc, tenant.tenantId(), "committed"));

    assertThat(policyTenant(jdbc)).isNull();
    assertThat(visibleNotes(jdbc)).isEmpty();
    Throwable failure = catchThrowable(() -> insert(jdbc, tenant.tenantId(), "no context"));
    assertThat(failure).isInstanceOf(DataAccessException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  // ---------------------------------------------------------------------------------------------
  // Commit, rollback and failures
  // ---------------------------------------------------------------------------------------------

  @Test
  void commitPersistsTheWorkAndLeavesNoTenantOnTheConnection() {
    TenantContext tenant = newTenant();

    int pidOfTheTransaction =
        runner.execute(
            tenant,
            () -> {
              insert(jdbc, tenant.tenantId(), "kept");
              return backendPid(jdbc);
            });

    assertThat(backendPid(jdbc)).isEqualTo(pidOfTheTransaction);
    assertThat(policyTenant(jdbc)).isNull();
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).containsExactly("kept");
  }

  @Test
  void anExceptionInTheWorkRollsBackAndLeavesNoTenantOnTheConnection() {
    TenantContext tenant = newTenant();
    IllegalStateException workFailure = new IllegalStateException("work failed after writing");
    int[] pidOfTheTransaction = new int[1];

    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  insert(jdbc, tenant.tenantId(), "discarded");
                  pidOfTheTransaction[0] = backendPid(jdbc);
                  throw workFailure;
                }));

    assertThat(failure).isSameAs(workFailure);
    assertThat(backendPid(jdbc)).isEqualTo(pidOfTheTransaction[0]);
    assertThat(policyTenant(jdbc)).isNull();
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).isEmpty();
  }

  /**
   * A statement fails in the middle and the work swallows the exception. PostgreSQL has already
   * aborted the transaction and would answer the commit with a rollback that the JDBC driver does
   * not report. Returning normally would tell the caller that its first write was persisted when it
   * was not, so the runner must turn that into a failure.
   */
  @Test
  void aSwallowedStatementFailureCannotTurnIntoASilentCommit() {
    TenantContext tenant = newTenant();
    TenantContext other = newTenant();
    AtomicBoolean statementFailed = new AtomicBoolean();

    Throwable failure =
        catchThrowable(() ->
            runner.execute(
                tenant,
                () -> {
                  insert(jdbc, tenant.tenantId(), "written before the failure");
                  Throwable swallowed =
                      catchThrowable(
                          () -> insert(jdbc, other.tenantId(), "rejected by the policy"));
                  statementFailed.set(swallowed instanceof DataAccessException);
                  return "the work believes it succeeded";
                }));

    assertThat(statementFailed).isTrue();
    assertThat(failure)
        .isInstanceOf(UnexpectedRollbackException.class)
        .hasMessageContaining("aborted the transaction");
    assertThat(policyTenant(jdbc)).isNull();
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).isEmpty();
  }

  /** The same protection applies to a transaction that only reads. */
  @Test
  void aSwallowedStatementFailureIsReportedInAReadOnlyTransactionToo() {
    TenantContext tenant = newTenant();

    Throwable failure =
        catchThrowable(() ->
            runner.read(
                tenant,
                () -> {
                  catchThrowable(() -> insert(jdbc, tenant.tenantId(), "write by a reader"));
                  return "the work believes it succeeded";
                }));

    assertThat(failure).isInstanceOf(UnexpectedRollbackException.class);
    assertThat(policyTenant(jdbc)).isNull();
  }

  /** The failure happens in the commit itself (deferred constraint), after the work returned. */
  @Test
  void aFailureAtCommitRollsBackAndLeavesNoTenantOnTheConnection() {
    TenantContext tenant = newTenant();

    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  insert(jdbc, tenant.tenantId(), "duplicate");
                  insert(jdbc, tenant.tenantId(), "duplicate");
                }));

    assertThat(failure).isInstanceOf(DuplicateKeyException.class);
    assertThat(policyTenant(jdbc)).isNull();
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).isEmpty();
  }

  /**
   * The sequence A, B, A on one physical connection: each transaction sees only its tenant, and the
   * second visit of A sees what A wrote, never what B wrote in between.
   */
  @Test
  void oneConnectionServesTenantsInSequenceWithoutCarryingAnythingOver() {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();
    List<Integer> pids = new ArrayList<>();

    runner.run(
        tenantA,
        () -> {
          insert(jdbc, tenantA.tenantId(), "A first visit");
          pids.add(backendPid(jdbc));
        });
    List<String> seenByB =
        runner.execute(
            tenantB,
            () -> {
              insert(jdbc, tenantB.tenantId(), "B visit");
              pids.add(backendPid(jdbc));
              return visibleNotes(jdbc);
            });
    List<String> seenByAOnReturn =
        runner.execute(
            tenantA,
            () -> {
              pids.add(backendPid(jdbc));
              return visibleNotes(jdbc);
            });

    assertThat(pids).hasSize(3);
    assertThat(pids.stream().distinct()).hasSize(1);
    assertThat(seenByB).containsExactly("B visit");
    assertThat(seenByAOnReturn).containsExactly("A first visit");
  }

  /** After a failed transaction the next tenant on the same connection starts clean. */
  @Test
  void theTenantOfAFailedTransactionIsNotInheritedByTheNextOne() {
    TenantContext failing = newTenant();
    TenantContext next = newTenant();
    runner.run(failing, () -> insert(jdbc, failing.tenantId(), "committed earlier"));

    catchThrowable(() ->
        runner.run(
            failing,
            () -> {
              throw new IllegalStateException("fails with the tenant bound");
            }));

    assertThat(visibleNotes(jdbc)).isEmpty();
    assertThat(runner.read(next, () -> visibleNotes(jdbc))).isEmpty();
    assertThat(runner.read(next, () -> policyTenant(jdbc))).isEqualTo(next.tenantId().value());
  }

  // ---------------------------------------------------------------------------------------------
  // Read-only transactions
  // ---------------------------------------------------------------------------------------------

  @Test
  void aReadOnlyTransactionReadsTheTenantAndRejectsWritesInTheDatabase() {
    TenantContext tenant = newTenant();
    runner.run(tenant, () -> insert(jdbc, tenant.tenantId(), "existing"));

    List<String> read = runner.read(tenant, () -> visibleNotes(jdbc));
    Throwable failure =
        catchThrowable(() ->
            runner.read(
                tenant,
                () -> {
                  insert(jdbc, tenant.tenantId(), "written by a reader");
                  return null;
                }));

    assertThat(read).containsExactly("existing");
    assertThat(failure).isInstanceOf(DataAccessException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(READ_ONLY_SQL_TRANSACTION);
  }

  /** The read-only mode belongs to the transaction, not to the pooled connection. */
  @Test
  void theConnectionAcceptsWritesAgainAfterAReadOnlyTransaction() {
    TenantContext tenant = newTenant();

    runner.read(tenant, () -> visibleNotes(jdbc));
    runner.run(tenant, () -> insert(jdbc, tenant.tenantId(), "written after a read"));

    assertThat(runner.read(tenant, () -> visibleNotes(jdbc)))
        .containsExactly("written after a read");
  }

  // ---------------------------------------------------------------------------------------------
  // Fail closed without a context
  // ---------------------------------------------------------------------------------------------

  /**
   * The only connection of the pool is held by the test. If the runner asked for a connection
   * before rejecting the call, it would time out with a different exception; instead it fails at
   * once and the work never runs.
   */
  @Test
  void aMissingContextIsRejectedBeforeAnyConnectionIsTaken() throws SQLException {
    AtomicBoolean workRan = new AtomicBoolean();

    Throwable onExecute;
    Throwable onRead;
    Connection onlyConnectionOfThePool = pool.getConnection();
    try {
      onExecute = catchThrowable(() -> runner.execute(null, () -> workRan.getAndSet(true)));
      onRead =
          catchThrowable(() -> runner.read((TenantContext) null, () -> workRan.getAndSet(true)));
    } finally {
      onlyConnectionOfThePool.close();
    }

    assertThat(onExecute)
        .isInstanceOf(TenantTransactionViolationException.class)
        .hasMessageContaining("without a tenant context");
    assertThat(onRead).isInstanceOf(TenantTransactionViolationException.class);
    assertThat(workRan).isFalse();
  }

  @Test
  void workIsMandatory() {
    assertThatNullPointerException().isThrownBy(() -> runner.execute(newTenant(), null));
  }

  // ---------------------------------------------------------------------------------------------
  // Driver requirement
  // ---------------------------------------------------------------------------------------------

  /**
   * The check that refuses a silently aborted transaction reads the state from the PostgreSQL
   * driver. A pool or wrapper that hides the driver must not make the runner skip that check: the
   * transaction fails and nothing is persisted, so the gap is found at the first transaction
   * instead of at the first swallowed failure in production.
   */
  @Test
  void aConnectionThatHidesTheDriverFailsTheTransactionInsteadOfSkippingTheCheck() {
    DataSource opaque =
        new DelegatingDataSource(pool) {
          @Override
          public Connection getConnection() throws SQLException {
            return hidingTheDriver(super.getConnection());
          }
        };
    JdbcClient opaqueJdbc = JdbcClient.create(opaque);
    JdbcTenantTransactionRunner opaqueRunner =
        new JdbcTenantTransactionRunner(new JdbcTransactionManager(opaque), opaque);
    TenantContext tenant = newTenant();

    Throwable failure =
        catchThrowable(() ->
            opaqueRunner.run(tenant, () -> insert(opaqueJdbc, tenant.tenantId(), "not committed")));

    assertThat(failure)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("requires a PostgreSQL connection");
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).isEmpty();
  }

  /**
   * Returns a connection that behaves like {@code real} but refuses to be unwrapped, as a pool or
   * proxy unaware of the driver API would.
   */
  private static Connection hidingTheDriver(Connection real) {
    return (Connection)
        Proxy.newProxyInstance(
            Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, method, arguments) -> {
              if (method.getName().equals("unwrap")) {
                throw new SQLException("Not a wrapper for " + arguments[0]);
              }
              if (method.getName().equals("isWrapperFor")) {
                return false;
              }
              try {
                return method.invoke(real, arguments);
              } catch (InvocationTargetException failure) {
                throw failure.getCause();
              }
            });
  }

  /** Returns the SQLSTATE of the SQLException at the root of a Spring data access failure. */
  private static String sqlStateOf(Throwable failure) {
    Throwable cause = failure;
    while (cause != null) {
      if (cause instanceof SQLException sqlException) {
        return sqlException.getSQLState();
      }
      cause = cause.getCause();
    }
    throw new AssertionError("No SQLException in the cause chain of " + failure, failure);
  }
}
