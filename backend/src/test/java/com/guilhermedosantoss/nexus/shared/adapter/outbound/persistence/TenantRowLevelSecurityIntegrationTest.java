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
 * O isolamento entre organizações imposto pela Row-Level Security do PostgreSQL, de ponta a ponta
 * ({@code ISO-02}).
 *
 * <p>O que roda: o executor de transações de produção ({@link JdbcTenantTransactionRunner}), um
 * pool Hikari conectado como a role de runtime {@code nexus_app} e duas tabelas que seguem as
 * regras de base à risca (conferidas por {@link TenantIsolationCatalog} em {@link
 * #fixturesFollowTheBaseline()}): uma tabela pai e uma filha que a referencia pela chave composta
 * {@code (tenant_id, id)}. As tabelas ficam num schema de exemplo para provar a regra à parte de
 * qualquer regra de negócio; elas nunca vão para produção.
 *
 * <p>O que prova, para duas organizações A e B com dados próprios: cada uma vê e muda só as
 * próprias linhas; leituras, atualizações e remoções apontadas para a outra organização não
 * correspondem a nada, em silêncio; escritas que colocariam uma linha na outra organização são
 * recusadas; sem uma organização, nada é visível nem pode ser gravado; e nada disso depende de o
 * comando filtrar por organização, da ordem em que uma conexão do pool atendeu as organizações ou
 * de uma falha anterior.
 *
 * <p>Dois resultados são distinguidos de propósito. Um comando apontado para linhas de outra
 * organização afeta zero linhas e não levanta erro: de dentro de A, essas linhas não existem. Um
 * comando que gravaria uma linha fora da organização atual falha com o SQLSTATE 42501 ({@code WITH
 * CHECK}). Todo teste também confere o estado final das duas organizações, então uma configuração
 * que simplesmente negasse tudo não passaria: as leituras positivas são conferidas com o mesmo
 * rigor das negativas.
 *
 * <p>O pool tem uma conexão só, então toda transação de um teste reaproveita a mesma sessão do
 * PostgreSQL; é isso que torna um vazamento pelo pool observável, e não hipotético.
 */
@IntegrationTest
class TenantRowLevelSecurityIntegrationTest {

  private static final String SCHEMA = "fixture_tenant_isolation";

  /** SQLSTATE de uma linha recusada por uma política ou de um privilégio que falta. */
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
   * As regras de base como toda tabela restrita à organização tem de declará-las. Os índices
   * começam por {@code tenant_id} porque todo comando que a política toca é filtrado por ele.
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

  /** Cada organização lê exatamente as próprias linhas, pais e filhas do mesmo jeito. */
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
   * Nenhum comando abaixo filtra por organização, e um deles até cita a linha da outra pelo
   * identificador: só o banco decide o que é visível.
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

  /** Gravar dentro da própria organização funciona; gravar uma linha para a outra é recusado. */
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

  /**
   * A partir de A, as linhas de B não existem: os comandos não correspondem a nada e não levantam
   * nada.
   */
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
   * Reetiquetar uma linha própria como da outra organização seria entregá-la. {@code WITH CHECK}
   * recusa a versão nova da linha. O pai usado não tem filha, então a recusa só pode vir da
   * política, e não da foreign key.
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
   * Uma filha de A que aponta para o pai de B é recusada pela foreign key composta. As conferências
   * referenciais ignoram a Row-Level Security, então só a forma da chave impede essa associação.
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
   * Fora de uma transação de tenant (sem configuração nenhuma, ou com o valor vazio que uma
   * transação encerrada deixa para trás), nada é visível, embora as duas organizações
   * comprovadamente tenham linhas.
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
   * Um valor malformado não é tratado em silêncio como "nenhuma organização": a conversão na
   * política falha, e o comando com ela. Só código de teste consegue definir um valor desses;
   * código de produção não pode nem citar a configuração ({@code TenantSettingOwnershipTest}).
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
   * Uma transação desfeita não deixa na conexão nem as linhas nem a organização dela: o comando
   * seguinte na mesma sessão roda sem organização e não vê nada.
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

  /** Uma sessão física atende A, depois B, depois A de novo; cada uma vê só as próprias linhas. */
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
   * Um comando que falha (uma chave duplicada) aborta a transação dele; a transação seguinte, de
   * outra organização, na mesma sessão, ainda vê só as próprias linhas.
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
   * Duas organizações gravam e leem ao mesmo tempo num pool de duas conexões, forçadas a se
   * entrelaçar por uma barreira dentro das transações. Toda leitura só pode conter as linhas de
   * quem lê, e cada organização tem de terminar com exatamente as linhas que gravou.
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
   * Os comandos de uma transação de tenant rodam como a role de runtime, que não consegue desligar
   * a proteção nem contorná-la: desativar a Row-Level Security, apagar uma política, esvaziar a
   * tabela (o que ignora a Row-Level Security) e assumir a role dona falham, todos.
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

  /** As tabelas de exemplo são as regras de base, não uma aproximação delas. */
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

  /** Os rótulos visíveis para a transação atual, sem filtro de organização de propósito. */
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

  /** Contagem na sessão do pool, fora de qualquer transação de tenant. */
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
