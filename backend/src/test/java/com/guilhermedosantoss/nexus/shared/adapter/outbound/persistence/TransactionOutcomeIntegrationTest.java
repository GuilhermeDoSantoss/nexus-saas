package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TransactionOutcomeUnknownException;
import com.guilhermedosantoss.nexus.testsupport.DatabaseLink;
import com.guilhermedosantoss.nexus.testsupport.DatabaseLink.Cut;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * O que o executor de transações afirma sobre uma gravação que não terminou bem (R-19): que nada
 * foi gravado, quando isso está provado, ou que não se sabe.
 *
 * <p>O executor em teste usa um pool próprio, que chega ao PostgreSQL por uma ligação que o teste
 * corta ({@link DatabaseLink}). O que ficou gravado é lido por outro pool, que não passa por ela.
 */
@IntegrationTest
class TransactionOutcomeIntegrationTest {

  /** Bem menor que o da aplicação, para o teste do silêncio não esperar os segundos dela. */
  private static final String ANSWER_LIMIT_SECONDS = "2";

  /**
   * Uma tabela cujo {@code COMMIT} é recusado com o estado que a linha pede. O gatilho é adiado: o
   * comando passa, e quem falha é a confirmação, como numa constraint adiada ou num conflito entre
   * transações serializáveis, que não se provocam aqui de outro modo.
   */
  private static final String REFUSAL_SCHEMA = "fixture_commit_refusal";

  private static final List<String> REFUSAL_SETUP =
      List.of(
          "create table fixture_commit_refusal.refusals (state text not null)",
          """
          create function fixture_commit_refusal.refuse() returns trigger
          language plpgsql as $$
          begin
            raise exception 'commit refused by the test' using errcode = new.state;
          end
          $$
          """,
          """
          create constraint trigger refuse_the_commit after insert
            on fixture_commit_refusal.refusals
            deferrable initially deferred
            for each row execute function fixture_commit_refusal.refuse()
          """,
          "grant select, insert on fixture_commit_refusal.refusals to nexus_app");

  private static DatabaseLink link;
  private static HikariDataSource fragile;
  private static HikariDataSource direct;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;
  private static JdbcTenantTransactionRunner observer;

  @BeforeAll
  static void aRunnerWhoseConnectionCanBeCut() throws SQLException {
    TenantIsolationProbe.createTable();
    createTheTableWhoseCommitIsRefused();
    link = DatabaseLink.to(PostgresTestDatabase.shared().jdbcUrl());
    direct = TenantIsolationProbe.runtimePool("transaction-outcome-observer", 1);
    HikariConfig config = new HikariConfig();
    config.setPoolName("transaction-outcome");
    config.setJdbcUrl(link.jdbcUrl("nexus"));
    config.setUsername(PostgresTestDatabase.RUNTIME_ROLE);
    config.setPassword(PostgresTestDatabase.shared().runtimePassword());
    config.setMaximumPoolSize(1);
    config.addDataSourceProperty("socketTimeout", ANSWER_LIMIT_SECONDS);
    fragile = new HikariDataSource(config);
    jdbc = JdbcClient.create(fragile);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(fragile), fragile);
    observer = new JdbcTenantTransactionRunner(new JdbcTransactionManager(direct), direct);
  }

  @AfterAll
  static void close() {
    fragile.close();
    direct.close();
    link.close();
  }

  @AfterEach
  void noCutIsLeftForTheNextTest() {
    link.disarm();
  }

  /**
   * Os três cortes dão a mesma resposta, porque a aplicação vê a mesma coisa nos três; o que ficou
   * gravado é diferente, e é por isso que ela não pode afirmar nada. No terceiro a conexão continua
   * aberta e muda, e quem encerra a espera é o limite do driver.
   */
  @ParameterizedTest
  @EnumSource(Cut.class)
  void aCommitWithoutAnAnswerIsReportedAsUnknown(Cut cut) {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    long started = System.nanoTime();

    link.cutNextWrite(cut);
    Throwable failure = catchThrowable(() -> write(tenant, "duvidosa"));

    assertThat(link.cuts()).isEqualTo(1);
    assertThat(failure).isInstanceOf(TransactionOutcomeUnknownException.class);
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
    assertThat(stored(tenant))
        .isEqualTo(cut == Cut.BEFORE_THE_COMMIT_ARRIVES ? List.of() : List.of("duvidosa"));
  }

  /** A conexão cortada não volta ao pool: a transação seguinte recebe outra e funciona. */
  @Test
  void theNextTransactionGetsAHealthyConnection() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    link.cutNextWrite(Cut.AFTER_THE_COMMIT_IS_APPLIED);
    catchThrowable(() -> write(tenant, "primeira"));

    write(tenant, "segunda");

    assertThat(stored(tenant)).containsExactlyInAnyOrder("primeira", "segunda");
  }

  /** O banco respondeu ao {@code COMMIT} dizendo por que o recusou: não há dúvida nenhuma. */
  @Test
  void aCommitRefusedByTheDatabaseIsNotADoubt() {
    TenantContext tenant = TenantIsolationProbe.newTenant();

    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "repetida");
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "repetida");
                }));

    assertThat(failure).isInstanceOf(DataIntegrityViolationException.class);
    assertThat(stored(tenant)).isEmpty();
  }

  /**
   * Cada estado com que o PostgreSQL recusa um {@code COMMIT} e continua atendendo: a resposta dele
   * é a prova de que nada ficou gravado, e a falha original segue para quem chamou.
   */
  @ParameterizedTest
  @ValueSource(strings = {"23505", "23514", "40001", "40P01", "25P02", "57014"})
  void aRefusalThatProvesTheRollbackIsNotADoubt(String state) {
    Throwable failure = catchThrowable(() -> commitRefusedWith(state));

    assertThat(failure)
        .isNotNull()
        .isNotInstanceOf(TransactionOutcomeUnknownException.class)
        .hasStackTraceContaining("commit refused by the test");
    assertThat(refusalsStored(state)).isZero();
  }

  /**
   * Um estado que o executor não conhece, e o que o padrão SQL reserva para "conclusão
   * desconhecida", são dúvida: conferir algo que não foi gravado custa menos que negar algo que
   * foi.
   */
  @ParameterizedTest
  @ValueSource(strings = {"40003", "XX000"})
  void aRefusalThatProvesNothingIsADoubt(String state) {
    assertThat(catchThrowable(() -> commitRefusedWith(state)))
        .isInstanceOf(TransactionOutcomeUnknownException.class)
        .hasStackTraceContaining("commit refused by the test");
  }

  /**
   * A conexão cai com o trabalho em andamento. O rollback também falha, e a resposta tem de
   * continuar sendo a do que interrompeu o trabalho: o banco está fora do ar, e nada foi gravado.
   */
  @Test
  void aConnectionLostDuringTheWorkIsAnUnavailableDatabase() {
    TenantContext tenant = TenantIsolationProbe.newTenant();

    link.cutTheStatementWith("insert into tenant_isolation_probe");
    Throwable failure = catchThrowable(() -> write(tenant, "nunca"));

    assertThat(link.cuts()).isEqualTo(1);
    assertThat(failure).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(failure.getSuppressed()).hasExactlyElementsOfTypes(TransactionSystemException.class);
    assertThat(stored(tenant)).isEmpty();
  }

  /** Uma recusa do próprio trabalho continua sendo a resposta, mesmo que o rollback se perca. */
  @Test
  void aRefusalSurvivesALostRollback() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    IllegalArgumentException refusal = new IllegalArgumentException("recusada pela regra");

    link.cutTheStatementWith("ROLLBACK");
    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "nunca");
                  throw refusal;
                }));

    assertThat(link.cuts()).isEqualTo(1);
    assertThat(failure).isSameAs(refusal);
    assertThat(stored(tenant)).isEmpty();
  }

  /**
   * Um trabalho aninhado falhou e quem o chamou engoliu a falha: a transação já está condenada e o
   * {@code COMMIT} nunca é enviado. Perder a conexão nesse ponto não cria uma dúvida.
   */
  @Test
  void aDoomedTransactionIsNeverADoubt() {
    TenantContext tenant = TenantIsolationProbe.newTenant();

    link.cutTheStatementWith("ROLLBACK");
    Throwable failure =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "nunca");
                  catchThrowable(() ->
                      runner.run(
                          tenant,
                          () -> {
                            throw new IllegalStateException("falha aninhada");
                          }));
                }));

    assertThat(link.cuts()).isEqualTo(1);
    assertThat(failure).isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(stored(tenant)).isEmpty();
  }

  static Stream<Runnable> failures() {
    return Stream.of(
        () -> {
          throw new IllegalStateException("falha depois do commit");
        },
        () -> {
          throw new NoClassDefFoundError("falha depois do commit");
        });
  }

  /** A gravação já está confirmada: o que falhar depois dela não pode virar erro nem dúvida. */
  @ParameterizedTest
  @MethodSource("failures")
  void aFailureAfterTheCommitDoesNotHideAConfirmedWrite(Runnable failure) {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    List<String> scheduled = new ArrayList<>();

    runner.run(
        tenant,
        () -> {
          TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "confirmada");
          AfterCommit.run(() -> {
            scheduled.add("executou");
            failure.run();
          });
        });

    assertThat(scheduled).containsExactly("executou");
    assertThat(stored(tenant)).containsExactly("confirmada");
  }

  /**
   * Um {@link Error} também interrompe a confirmação, e então não prova nada: aqui ele acontece
   * depois de o banco gravar. O que acontece durante o trabalho desfaz tudo e segue como está.
   */
  @Test
  void anErrorIsADoubtOnlyAfterTheCommitWasRequested() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    Error broken = new NoClassDefFoundError("classe ausente");

    Throwable duringTheWork =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "nunca");
                  throw broken;
                }));
    Throwable duringTheCommit =
        catchThrowable(() ->
            runner.run(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "gravada");
                  failOnceCommitted(broken);
                }));
    Throwable whileReading =
        catchThrowable(() ->
            runner.read(
                tenant,
                () -> {
                  failOnceCommitted(broken);
                  return null;
                }));

    assertThat(duringTheWork).isSameAs(broken);
    assertThat(duringTheCommit)
        .isInstanceOf(TransactionOutcomeUnknownException.class)
        .hasCause(broken);
    assertThat(whileReading).as("a read has nothing in doubt").isSameAs(broken);
    assertThat(stored(tenant)).containsExactly("gravada");
  }

  /** Ler não grava: perder a conexão no fim de uma leitura só pede uma nova tentativa. */
  @Test
  void aReadThatLosesItsConnectionIsAnUnavailableDatabase() {
    TenantContext tenant = TenantIsolationProbe.newTenant();

    link.cutTheStatementWith("COMMIT");
    Throwable failure =
        catchThrowable(() -> runner.read(tenant, () -> TenantIsolationProbe.visibleNotes(jdbc)));

    assertThat(link.cuts()).isEqualTo(1);
    assertThat(failure).isInstanceOf(DataAccessResourceFailureException.class);
  }

  /**
   * O limite da aplicação, como está no arquivo empacotado: existe em toda conexão, e é maior que o
   * de um comando, para um comando lento ser cancelado pelo banco, que responde, e não abandonado
   * pelo driver, que deixaria a dúvida.
   *
   * <p>É lido da conexão, e não do arquivo, porque o driver ignora sem avisar uma propriedade que o
   * pool lhe entregue como número em vez de texto, e a espera volta a ser infinita.
   */
  @Test
  void theApplicationNeverWaitsForeverForAnAnswer(@Autowired DataSource application)
      throws SQLException {
    long statementLimit =
        JdbcClient.create(application)
            .sql("select setting::bigint from pg_settings where name = 'statement_timeout'")
            .query(Long.class)
            .single();

    try (Connection connection = application.getConnection()) {
      assertThat(connection.getNetworkTimeout())
          .isEqualTo(15_000)
          .isGreaterThan((int) statementLimit);
    }
  }

  private static void createTheTableWhoseCommitIsRefused() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(REFUSAL_SCHEMA);
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      for (String sql : REFUSAL_SETUP) {
        statement.execute(sql);
      }
    }
  }

  private static void commitRefusedWith(String state) {
    runner.run(
        TenantIsolationProbe.newTenant(),
        () ->
            jdbc.sql("insert into fixture_commit_refusal.refusals (state) values (?)")
                .param(state)
                .update());
  }

  private static long refusalsStored(String state) {
    return JdbcClient.create(direct)
        .sql("select count(*) from fixture_commit_refusal.refusals where state = ?")
        .param(state)
        .query(Long.class)
        .single();
  }

  /** Sem passar por {@link AfterCommit}, que não deixaria a falha sair. */
  private static void failOnceCommitted(Error failure) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            throw failure;
          }
        });
  }

  private static void write(TenantContext tenant, String note) {
    runner.run(tenant, () -> TenantIsolationProbe.insert(jdbc, tenant.tenantId(), note));
  }

  private static List<String> stored(TenantContext tenant) {
    return observer.read(
        tenant, () -> TenantIsolationProbe.visibleNotes(JdbcClient.create(direct)));
  }
}
