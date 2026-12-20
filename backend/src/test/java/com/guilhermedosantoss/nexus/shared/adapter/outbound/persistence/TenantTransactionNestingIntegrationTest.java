package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.backendPid;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.insert;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.newTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.policyTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.visibleNotes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rules for a tenant transaction that is already active: nested calls, the persistence guard and
 * transactions the runner did not open.
 *
 * <p>The invariant under test is that an active transaction never changes tenant and never commits
 * a part of its work. Most tests therefore make the outer work <em>swallow</em> the failure and
 * then check that the commit is refused anyway: a rule that only held while callers propagated
 * exceptions would not be a rule.
 *
 * <p>The pool has a single connection. A nested call that tried to open an independent transaction
 * would need a second connection and fail by timeout, so every nested call that succeeds here is
 * also proof that it joined the transaction that was already running.
 */
@IntegrationTest
class TenantTransactionNestingIntegrationTest {

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTransactionManager transactionManager;
  private static JdbcTenantTransactionRunner runner;

  @BeforeAll
  static void createProbeAndSingleConnectionPool() throws SQLException {
    TenantIsolationProbe.createTable();
    pool = TenantIsolationProbe.runtimePool("tenant-context-nesting", 1);
    jdbc = JdbcClient.create(pool);
    transactionManager = new JdbcTransactionManager(pool);
    runner = new JdbcTenantTransactionRunner(transactionManager, pool);
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  // ---------------------------------------------------------------------------------------------
  // Nested calls
  // ---------------------------------------------------------------------------------------------

  @Test
  void aNestedCallOfTheSameTenantJoinsTheSameTransactionAndConnection() {
    TenantContext tenant = newTenant();
    List<Object> outer = new ArrayList<>();
    List<Object> inner = new ArrayList<>();

    runner.run(
        tenant,
        () -> {
          insert(jdbc, tenant.tenantId(), "written by the outer work");
          outer.add(backendPid(jdbc));
          outer.add(currentTransactionId());
          runner.run(
              tenant,
              () -> {
                inner.add(backendPid(jdbc));
                inner.add(currentTransactionId());
                inner.add(policyTenant(jdbc));
                // Uncommitted rows of the outer work are visible: it is the same transaction.
                inner.add(visibleNotes(jdbc));
                insert(jdbc, tenant.tenantId(), "written by the nested work");
              });
        });

    assertThat(inner.get(0)).isEqualTo(outer.get(0));
    assertThat(inner.get(1)).isEqualTo(outer.get(1));
    assertThat(inner.get(2)).isEqualTo(tenant.tenantId().value());
    assertThat(inner.get(3)).isEqualTo(List.of("written by the outer work"));
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc)))
        .containsExactly("written by the nested work", "written by the outer work");
  }

  /**
   * The central rule. The nested work of B never runs, the transaction keeps showing A to the
   * statements that follow, and although the outer work swallows the failure, nothing is committed.
   */
  @Test
  void aNestedCallOfAnotherTenantFailsAndDoomsTheWholeTransaction() {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();
    AtomicBoolean workOfBRan = new AtomicBoolean();
    AtomicReference<Throwable> nestedFailure = new AtomicReference<>();
    AtomicReference<UUID> tenantSeenAfterTheAttempt = new AtomicReference<>();

    Throwable commitFailure =
        catchThrowable(() ->
            runner.execute(
                tenantA,
                () -> {
                  insert(jdbc, tenantA.tenantId(), "written before the switch attempt");
                  nestedFailure.set(
                      catchThrowable(() -> runner.run(tenantB, () -> workOfBRan.set(true))));
                  tenantSeenAfterTheAttempt.set(policyTenant(jdbc));
                  return "the outer work swallowed the failure";
                }));

    assertThat(nestedFailure.get())
        .isInstanceOf(TenantTransactionViolationException.class)
        .hasMessageContaining(tenantA.tenantId().toString())
        .hasMessageContaining(tenantB.tenantId().toString());
    assertThat(workOfBRan).isFalse();
    assertThat(tenantSeenAfterTheAttempt.get()).isEqualTo(tenantA.tenantId().value());
    assertThat(commitFailure).isInstanceOf(UnexpectedRollbackException.class);
    assertThat(runner.read(tenantA, () -> visibleNotes(jdbc))).isEmpty();
    assertThat(runner.read(tenantB, () -> visibleNotes(jdbc))).isEmpty();
  }

  /** When the violation is not swallowed, the caller receives it unchanged. */
  @Test
  void aPropagatedTenantSwitchSurfacesAsTheViolationItself() {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();

    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenantA,
                () -> {
                  insert(jdbc, tenantA.tenantId(), "never committed");
                  runner.run(tenantB, () -> {});
                }));

    assertThat(failure).isInstanceOf(TenantTransactionViolationException.class);
    assertThat(runner.read(tenantA, () -> visibleNotes(jdbc))).isEmpty();
  }

  /** There is no partial success: nested work that fails takes the outer work down with it. */
  @Test
  void aFailureInNestedWorkDoomsTheTransactionEvenWhenTheOuterWorkSwallowsIt() {
    TenantContext tenant = newTenant();
    IllegalStateException nestedFailure = new IllegalStateException("nested work failed");
    AtomicReference<Throwable> caughtByTheOuterWork = new AtomicReference<>();

    Throwable commitFailure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  insert(jdbc, tenant.tenantId(), "written by the outer work");
                  caughtByTheOuterWork.set(
                      catchThrowable(() ->
                          runner.run(
                              tenant,
                              () -> {
                                insert(jdbc, tenant.tenantId(), "written by nested work");
                                throw nestedFailure;
                              })));
                }));

    assertThat(caughtByTheOuterWork.get()).isSameAs(nestedFailure);
    assertThat(commitFailure).isInstanceOf(UnexpectedRollbackException.class);
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).isEmpty();
  }

  /**
   * The statement fails inside nested work, which swallows it and returns normally. Nothing was
   * thrown across the nested boundary, yet the outermost commit must still be refused.
   */
  @Test
  void aStatementFailureSwallowedByNestedWorkStillPreventsTheCommit() {
    TenantContext tenant = newTenant();
    TenantContext other = newTenant();

    Throwable commitFailure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  insert(jdbc, tenant.tenantId(), "written by the outer work");
                  runner.run(
                      tenant,
                      () ->
                          catchThrowable(
                              () -> insert(jdbc, other.tenantId(), "rejected by the policy")));
                }));

    assertThat(commitFailure).isInstanceOf(UnexpectedRollbackException.class);
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc))).isEmpty();
  }

  /** A reader must not become a writer because some nested code asked for it. */
  @Test
  void readWriteWorkInsideAReadOnlyTransactionIsRejected() {
    TenantContext tenant = newTenant();
    AtomicBoolean nestedWorkRan = new AtomicBoolean();
    AtomicReference<Throwable> nestedFailure = new AtomicReference<>();

    Throwable commitFailure =
        catchThrowable(() ->
            runner.read(
                tenant,
                () -> {
                  nestedFailure.set(
                      catchThrowable(() -> runner.run(tenant, () -> nestedWorkRan.set(true))));
                  return null;
                }));

    assertThat(nestedFailure.get())
        .isInstanceOf(TenantTransactionViolationException.class)
        .hasMessageContaining("read-only");
    assertThat(nestedWorkRan).isFalse();
    assertThat(commitFailure).isInstanceOf(UnexpectedRollbackException.class);
  }

  /** A nested read joins a read-write transaction and leaves it able to write afterwards. */
  @Test
  void aNestedReadJoinsAReadWriteTransactionWithoutMakingItReadOnly() {
    TenantContext tenant = newTenant();

    List<String> seenByTheNestedRead =
        runner.execute(
            tenant,
            () -> {
              insert(jdbc, tenant.tenantId(), "before the nested read");
              List<String> seen = runner.read(tenant, () -> visibleNotes(jdbc));
              insert(jdbc, tenant.tenantId(), "after the nested read");
              return seen;
            });

    assertThat(seenByTheNestedRead).containsExactly("before the nested read");
    assertThat(runner.read(tenant, () -> visibleNotes(jdbc)))
        .containsExactly("after the nested read", "before the nested read");
  }

  /**
   * A transaction demarcated directly on the transaction manager has no tenant bound. The runner
   * must not adopt it, and the attempt dooms that transaction as well.
   */
  @Test
  void aTransactionTheRunnerDidNotOpenIsNeverAdopted() {
    TenantContext tenant = newTenant();
    AtomicBoolean workRan = new AtomicBoolean();
    AtomicReference<Throwable> runnerFailure = new AtomicReference<>();
    TransactionTemplate demarcatedOutsideTheRunner = new TransactionTemplate(transactionManager);

    Throwable commitFailure =
        catchThrowable(() ->
            demarcatedOutsideTheRunner.executeWithoutResult(status ->
                runnerFailure.set(
                    catchThrowable(() -> runner.run(tenant, () -> workRan.set(true))))));

    assertThat(runnerFailure.get())
        .isInstanceOf(TenantTransactionViolationException.class)
        .hasMessageContaining("did not open");
    assertThat(workRan).isFalse();
    assertThat(commitFailure).isInstanceOf(UnexpectedRollbackException.class);
  }

  // ---------------------------------------------------------------------------------------------
  // Persistence guard
  // ---------------------------------------------------------------------------------------------

  @Test
  void theGuardRejectsPersistenceOutsideATenantTransaction() {
    TenantContext tenant = newTenant();

    Throwable failure = catchThrowable(() -> runner.requireActive(tenant.tenantId()));

    assertThat(failure)
        .isInstanceOf(TenantTransactionViolationException.class)
        .hasMessageContaining("outside a tenant transaction");
  }

  @Test
  void theGuardAcceptsTheTenantOfTheActiveTransactionIncludingNestedAndReadOnlyOnes() {
    TenantContext tenant = newTenant();

    runner.run(
        tenant,
        () -> {
          runner.requireActive(tenant.tenantId());
          runner.run(tenant, () -> runner.requireActive(tenant.tenantId()));
        });
    runner.read(
        tenant,
        () -> {
          runner.requireActive(tenant.tenantId());
          return null;
        });
  }

  /** A repository asked to serve B inside the transaction of A: refused, and nothing commits. */
  @Test
  void theGuardRejectsAnotherTenantAndDoomsTheTransaction() {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();
    AtomicReference<Throwable> guardFailure = new AtomicReference<>();

    Throwable commitFailure =
        catchThrowable(() ->
            runner.run(
                tenantA,
                () -> {
                  insert(jdbc, tenantA.tenantId(), "written before the guard failed");
                  guardFailure.set(catchThrowable(() -> runner.requireActive(tenantB.tenantId())));
                }));

    assertThat(guardFailure.get())
        .isInstanceOf(TenantTransactionViolationException.class)
        .hasMessageContaining(tenantA.tenantId().toString())
        .hasMessageContaining(tenantB.tenantId().toString());
    assertThat(commitFailure).isInstanceOf(UnexpectedRollbackException.class);
    assertThat(runner.read(tenantA, () -> visibleNotes(jdbc))).isEmpty();
  }

  /** The in-memory binding ends with the transaction, on success and on failure alike. */
  @Test
  void theGuardSeesNoTenantOnceTheTransactionHasEnded() {
    TenantContext tenant = newTenant();

    runner.run(tenant, () -> {});
    Throwable afterCommit = catchThrowable(() -> runner.requireActive(tenant.tenantId()));
    catchThrowable(() ->
        runner.run(
            tenant,
            () -> {
              throw new IllegalStateException("work failed");
            }));
    Throwable afterRollback = catchThrowable(() -> runner.requireActive(tenant.tenantId()));

    assertThat(afterCommit).isInstanceOf(TenantTransactionViolationException.class);
    assertThat(afterRollback).isInstanceOf(TenantTransactionViolationException.class);
  }

  /** Identifier of the current database transaction; equal values mean one transaction. */
  private static String currentTransactionId() {
    return jdbc.sql("select pg_current_xact_id()::text").query(String.class).single();
  }
}
