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
 * As regras de uma transação de tenant que já está ativa: chamadas aninhadas, a guarda de
 * persistência e transações que o executor não abriu.
 *
 * <p>O invariante testado é que uma transação ativa nunca muda de organização e nunca confirma uma
 * parte do trabalho dela. Por isso a maioria dos testes faz o trabalho de fora <em>engolir</em> a
 * falha e depois confere que a confirmação é recusada mesmo assim: uma regra que só valesse
 * enquanto quem chama propagasse exceções não seria uma regra.
 *
 * <p>O pool tem uma conexão só. Uma chamada aninhada que tentasse abrir uma transação independente
 * precisaria de uma segunda conexão e falharia por tempo esgotado, então toda chamada aninhada que
 * dá certo aqui também prova que entrou na transação que já estava em andamento.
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

  // ---------------------------------------------------------------------------- chamadas aninhadas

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
                // Linhas ainda não confirmadas do trabalho de fora são visíveis: é a mesma
                // transação.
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
   * A regra central. O trabalho aninhado de B nunca roda, a transação continua mostrando A aos
   * comandos seguintes e, embora o trabalho de fora engula a falha, nada é confirmado.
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

  /** Quando a violação não é engolida, quem chama a recebe sem mudança. */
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

  /** Não existe sucesso parcial: um trabalho aninhado que falha derruba o de fora com ele. */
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
   * O comando falha dentro do trabalho aninhado, que engole a falha e retorna normalmente. Nada foi
   * lançado através da fronteira aninhada, e mesmo assim a confirmação mais externa tem de ser
   * recusada.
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

  /** Quem só lê não pode passar a gravar porque algum código aninhado pediu. */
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

  /** Uma leitura aninhada entra numa transação de escrita e a deixa capaz de gravar depois. */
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
   * Uma transação aberta diretamente no gerenciador de transações não tem organização definida. O
   * executor não pode adotá-la, e a tentativa condena essa transação também.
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

  // ------------------------------------------------------------------------ guarda de persistência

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

  /**
   * Um repositório a que se pede para atender B dentro da transação de A: recusado, e nada é
   * confirmado.
   */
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

  /** A amarração em memória termina com a transação, no sucesso e na falha do mesmo jeito. */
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

  /** Identificador da transação atual no banco; valores iguais significam uma transação só. */
  private static String currentTransactionId() {
    return jdbc.sql("select pg_current_xact_id()::text").query(String.class).single();
  }
}
