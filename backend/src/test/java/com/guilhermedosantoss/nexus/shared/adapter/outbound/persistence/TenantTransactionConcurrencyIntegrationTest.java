package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.backendPid;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.insert;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.newTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.policyTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.visibleNotes;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.visibleTenants;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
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
 * Tenant transactions running at the same time on a shared connection pool, and the boundary
 * between threads.
 *
 * <p>The pool is deliberately smaller than the number of worker threads. Connections are handed
 * from one tenant to another continuously, which is the situation in which a tenant left on a
 * connection would be read by someone else.
 */
@IntegrationTest
class TenantTransactionConcurrencyIntegrationTest {

  private static final int POOL_SIZE = 4;
  private static final int WORKERS = 12;
  private static final int TRANSACTIONS_PER_WORKER = 40;
  private static final int TENANTS = 3;

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;

  @BeforeAll
  static void createProbeAndSharedPool() throws SQLException {
    TenantIsolationProbe.createTable();
    pool = TenantIsolationProbe.runtimePool("tenant-context-concurrency", POOL_SIZE);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  /**
   * Twelve workers run interleaved transactions for three tenants over four connections. Every
   * transaction writes a row and then reads the table without any tenant filter. No read may ever
   * contain a row of another tenant, every connection must have served more than one tenant (the
   * reuse the test is about), and each tenant must end with exactly the rows written for it.
   */
  @Test
  void concurrentTransactionsOfDifferentTenantsNeverSeeEachOthersRows() throws Exception {
    List<TenantContext> tenants = new ArrayList<>();
    for (int index = 0; index < TENANTS; index++) {
      tenants.add(newTenant());
    }
    Map<Integer, Set<UUID>> tenantsServedByConnection = new ConcurrentHashMap<>();
    List<String> crossTenantObservations = new ArrayList<>();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService workers = Executors.newFixedThreadPool(WORKERS);

    try {
      List<Future<Void>> results = new ArrayList<>();
      for (int worker = 0; worker < WORKERS; worker++) {
        int workerNumber = worker;
        Callable<Void> task =
            () -> {
              start.await();
              for (int iteration = 0; iteration < TRANSACTIONS_PER_WORKER; iteration++) {
                TenantContext tenant = tenants.get((workerNumber + iteration) % TENANTS);
                UUID expected = tenant.tenantId().value();
                String note = "worker %d transaction %d".formatted(workerNumber, iteration);
                runner.run(
                    tenant,
                    () -> {
                      insert(jdbc, tenant.tenantId(), note);
                      tenantsServedByConnection
                          .computeIfAbsent(backendPid(jdbc), pid -> ConcurrentHashMap.newKeySet())
                          .add(expected);
                      UUID bound = policyTenant(jdbc);
                      List<UUID> visible = visibleTenants(jdbc);
                      if (!expected.equals(bound) || !visible.equals(List.of(expected))) {
                        synchronized (crossTenantObservations) {
                          crossTenantObservations.add(
                              "%s: bound=%s visible=%s".formatted(note, bound, visible));
                        }
                      }
                    });
              }
              return null;
            };
        results.add(workers.submit(task));
      }
      start.countDown();
      for (Future<Void> result : results) {
        result.get(120, TimeUnit.SECONDS);
      }
    } finally {
      workers.shutdownNow();
    }

    assertThat(crossTenantObservations).isEmpty();
    assertThat(tenantsServedByConnection).hasSizeLessThanOrEqualTo(POOL_SIZE);
    assertThat(tenantsServedByConnection.values())
        .as("every pooled connection was handed from one tenant to another")
        .allSatisfy(served -> assertThat(served).hasSizeGreaterThan(1));
    Set<String> allNotes = new HashSet<>();
    for (TenantContext tenant : tenants) {
      List<String> notes = runner.read(tenant, () -> visibleNotes(jdbc));
      assertThat(notes).hasSize(WORKERS * TRANSACTIONS_PER_WORKER / TENANTS);
      allNotes.addAll(notes);
    }
    assertThat(allNotes).hasSize(WORKERS * TRANSACTIONS_PER_WORKER);
  }

  /**
   * The asynchronous boundary. A thread started from inside a tenant transaction inherits neither
   * the transaction nor the tenant: the guard refuses it, the database shows it nothing, and it can
   * only work by opening its own transaction with a tenant it was given explicitly.
   */
  @Test
  void aThreadStartedInsideATransactionInheritsNeitherTheTransactionNorTheTenant()
      throws Exception {
    TenantContext tenantA = newTenant();
    TenantContext tenantB = newTenant();
    runner.run(tenantB, () -> insert(jdbc, tenantB.tenantId(), "row of B"));
    ExecutorService otherThread = Executors.newSingleThreadExecutor();

    try {
      List<Object> seenByTheOtherThread =
          runner.execute(
              tenantA,
              () -> {
                insert(jdbc, tenantA.tenantId(), "uncommitted row of A");
                Callable<List<Object>> task =
                    () -> {
                      List<Object> observed = new ArrayList<>();
                      observed.add(catchThrowable(() -> runner.requireActive(tenantA.tenantId())));
                      observed.add(policyTenant(jdbc));
                      observed.add(visibleNotes(jdbc));
                      observed.add(runner.read(tenantB, () -> visibleNotes(jdbc)));
                      return observed;
                    };
                try {
                  return otherThread.submit(task).get(30, TimeUnit.SECONDS);
                } catch (Exception failure) {
                  throw new IllegalStateException(failure);
                }
              });

      assertThat(seenByTheOtherThread.get(0))
          .isInstanceOf(TenantTransactionViolationException.class);
      assertThat(seenByTheOtherThread.get(1)).isNull();
      assertThat(seenByTheOtherThread.get(2)).isEqualTo(List.of());
      assertThat(seenByTheOtherThread.get(3)).isEqualTo(List.of("row of B"));
    } finally {
      otherThread.shutdownNow();
    }
  }
}
