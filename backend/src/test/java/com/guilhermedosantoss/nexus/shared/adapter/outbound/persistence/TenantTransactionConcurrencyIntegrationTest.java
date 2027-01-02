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
 * Transações de tenant rodando ao mesmo tempo num pool de conexões compartilhado, e a fronteira
 * entre threads.
 *
 * <p>O pool é menor que o número de threads de propósito. As conexões passam de uma organização
 * para outra o tempo todo, que é a situação em que uma organização deixada numa conexão seria lida
 * por outra pessoa.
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
   * Doze threads rodam transações entrelaçadas de três organizações em quatro conexões. Toda
   * transação grava uma linha e depois lê a tabela sem filtro de organização. Leitura nenhuma pode
   * conter uma linha de outra organização, toda conexão tem de ter atendido mais de uma (o
   * reaproveitamento de que o teste trata), e cada organização tem de terminar com exatamente as
   * linhas gravadas para ela.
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
   * A fronteira assíncrona. Uma thread iniciada de dentro de uma transação de tenant não herda nem
   * a transação nem a organização: a guarda a recusa, o banco não lhe mostra nada, e ela só
   * consegue trabalhar abrindo a própria transação com uma organização que lhe foi dada
   * explicitamente.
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
