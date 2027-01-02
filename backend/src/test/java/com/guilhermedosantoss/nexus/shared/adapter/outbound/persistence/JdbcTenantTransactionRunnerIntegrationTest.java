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
 * Prova, num PostgreSQL real, que uma transação de tenant mostra exatamente uma organização e que
 * nada dela sobrevive na conexão depois.
 *
 * <p><strong>Por que um pool de uma conexão só.</strong> Toda transação desta classe roda na mesma
 * conexão física. Se a organização de uma transação durasse mais que ela, o comando seguinte nessa
 * conexão a veria; assim, "nada vaza pelo pool" é observado diretamente, em vez de deduzido. Cada
 * teste também confere o identificador do processo do servidor onde o reaproveitamento importa.
 *
 * <p><strong>O que é observado.</strong> Não só a configuração da sessão: os testes leem e gravam
 * uma tabela protegida por Row-Level Security, com comandos que não levam filtro de organização. O
 * que uma transação consegue ver é decidido só pelo banco.
 *
 * <p>O contexto da aplicação não é o que se testa: as tabelas e os privilégios da role de runtime
 * já vêm do banco compartilhado, migrado pelo código do job de migração. O executor testado é
 * montado aqui, sobre um pool próprio.
 */
@IntegrationTest
class JdbcTenantTransactionRunnerIntegrationTest {

  /** SQLSTATE do PostgreSQL para uma linha recusada por uma política de Row-Level Security. */
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  /** SQLSTATE do PostgreSQL para uma escrita tentada numa transação só de leitura. */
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

  // ------------------------------------------------------- definição da organização e visibilidade

  /**
   * O primeiríssimo comando do trabalho já roda com a organização definida, e na conexão da
   * transação, mesmo passando por um cliente criado à parte.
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

  /** {@code WITH CHECK}: uma transação de A não consegue plantar uma linha que pertença a B. */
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
   * Recusa por segurança no banco: a mesma conexão, usada fora de uma transação de tenant, não vê
   * linha nenhuma nem consegue gravar uma, embora linhas de uma organização tenham sido confirmadas
   * um instante antes.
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

  // ------------------------------------------------------------ confirmação, desfazimento e falhas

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
   * Um comando falha no meio, e o trabalho engole a exceção. O PostgreSQL já abortou a transação e
   * responderia à confirmação desfazendo tudo, o que o driver JDBC não relata. Retornar normalmente
   * diria a quem chama que a primeira escrita dele foi gravada, quando não foi; então o executor
   * tem de transformar isso numa falha.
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

  /** A mesma proteção vale para uma transação que só lê. */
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

  /** A falha acontece na própria confirmação (constraint adiada), depois de o trabalho retornar. */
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
   * A sequência A, B, A numa conexão física só: cada transação vê só a organização dela, e a
   * segunda passagem de A vê o que A gravou, nunca o que B gravou no meio.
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

  /** Depois de uma transação que falhou, a próxima organização na mesma conexão começa limpa. */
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

  // ---------------------------------------------------------------------- transações só de leitura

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

  /** O modo só de leitura pertence à transação, não à conexão do pool. */
  @Test
  void theConnectionAcceptsWritesAgainAfterAReadOnlyTransaction() {
    TenantContext tenant = newTenant();

    runner.read(tenant, () -> visibleNotes(jdbc));
    runner.run(tenant, () -> insert(jdbc, tenant.tenantId(), "written after a read"));

    assertThat(runner.read(tenant, () -> visibleNotes(jdbc)))
        .containsExactly("written after a read");
  }

  // ------------------------------------------------------------------------ recusa sem um contexto

  /**
   * A única conexão do pool fica com o teste. Se o executor pedisse uma conexão antes de recusar a
   * chamada, esgotaria o tempo com outra exceção; em vez disso ele falha na hora, e o trabalho
   * nunca roda.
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

  // ---------------------------------------------------------------------- exigência sobre o driver

  /**
   * A conferência que recusa uma transação abortada em silêncio lê a situação pelo driver do
   * PostgreSQL. Um pool ou invólucro que esconda o driver não pode fazer o executor pular essa
   * conferência: a transação falha e nada é gravado, então a lacuna aparece na primeira transação,
   * e não na primeira falha engolida em produção.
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
   * Devolve uma conexão que se comporta como {@code real}, mas se recusa a ser desembrulhada, como
   * faria um pool ou proxy que não conhece a API do driver.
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

  /** Devolve o SQLSTATE da SQLException na raiz de uma falha de acesso a dados do Spring. */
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
