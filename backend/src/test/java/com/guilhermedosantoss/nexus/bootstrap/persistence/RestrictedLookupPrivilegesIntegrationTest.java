package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.DATA_SCHEMA;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.LOOKUP_SCHEMA;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog;
import com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Quem pode fazer o quê com uma função de consulta restrita, e como uma função dessas é criada e
 * mudada ({@code ISO-03}, ADR-013, alternativa A2).
 *
 * <p>O modelo de privilégios em teste: a role de runtime {@code nexus_app} pode executar a consulta
 * aprovada e mais nada em volta dela (não pode alterar, substituir, apagar nem tomar a função, nem
 * assumir a role que é dona dela); a role de consulta {@code nexus_lookup} é dona da função, não
 * pode abrir sessão e só pode ser assumida pela role de migrations; a role de migrations é dona do
 * schema, cria a função, a entrega dentro de uma transação só e não pode repassar a role de
 * consulta.
 *
 * <p>Como a função é criada e mudada é provado pelo próprio Liquibase, como uma migration de
 * verdade a rodaria: a transferência dentro de um changeset, um changeset interrompido no meio, que
 * não pode deixar nada para trás, e a substituição de uma função publicada.
 *
 * <p>Toda conferência negativa verifica o SQLSTATE 42501 (privilégio insuficiente) ou o erro
 * específico que o PostgreSQL levanta, nunca "algum erro", e fica ao lado de um controle positivo.
 */
@IntegrationTest
class RestrictedLookupPrivilegesIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String DIVISION_BY_ZERO = "22012";

  /** Um schema de consulta só para a prova da evolução, criado como os outros. */
  private static final String EVOLUTION_SCHEMA = "fixture_lookup_evolution";

  private static final String EVOLUTION_PROBE = EVOLUTION_SCHEMA + ".version_probe(text)";

  @BeforeAll
  static void applyFixture() throws SQLException {
    RestrictedMembershipLookupFixture.apply();
  }

  /**
   * O modelo no catálogo: dona, SECURITY DEFINER, search_path fixado, SQL puro, estável e estrito,
   * EXECUTE só para a role de runtime, leituras de colunas por políticas só de leitura. A segunda
   * conferência mostra que a verificação de isolamento de {@code ISO-02} continua valendo nas
   * tabelas que a consulta lê, e que só aceita as leituras dela porque estão declaradas.
   */
  @Test
  void theLookupCreatedByLiquibaseMatchesTheApprovedModelExactly() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection,
                  LOOKUP_SCHEMA,
                  DATA_SCHEMA,
                  RestrictedMembershipLookupFixture.APPROVED))
          .isEmpty();
      assertThat(
              TenantIsolationCatalog.violations(
                  connection,
                  DATA_SCHEMA,
                  RestrictedMembershipLookupFixture.GLOBAL_TABLES,
                  RestrictedMembershipLookupFixture.APPROVED))
          .isEmpty();

      // Sem a declaração, o mesmo catálogo é uma violação: a aceitação vem da declaração revisada,
      // e não de um ponto cego das conferências.
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection, LOOKUP_SCHEMA, DATA_SCHEMA, ApprovedLookupAccess.NONE))
          .extracting(RestrictedLookupCatalog.Violation::rule)
          .contains(
              RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_READ_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_POLICY_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT);
      assertThat(
              TenantIsolationCatalog.violations(
                  connection, DATA_SCHEMA, RestrictedMembershipLookupFixture.GLOBAL_TABLES))
          .extracting(TenantIsolationCatalog.Violation::rule)
          .contains(
              TenantIsolationCatalog.Rule.POLICY_FOR_UNEXPECTED_ROLE,
              TenantIsolationCatalog.Rule.PRIVILEGE_FOR_UNEXPECTED_ROLE);
    }
  }

  /** O search_path com que a função roda é exatamente o do contrato, como o PostgreSQL o guarda. */
  @Test
  void theFunctionRunsWithThePinnedSearchPath() throws SQLException {
    assertThat(
            single(
                migrationRole(),
                "select array_to_string(proconfig, ';') from pg_proc where oid = '"
                    + SIGNATURE
                    + "'::regprocedure"))
        .isEqualTo(RestrictedLookupCatalog.PINNED_SEARCH_PATH);
  }

  /** A role de runtime executa a função aprovada; outra função do schema, não. */
  @Test
  void theRuntimeRoleExecutesOnlyTheApprovedLookup() throws SQLException {
    String unapproved = LOOKUP_SCHEMA + ".unapproved_probe()";
    try (Connection migrator = migrationRole();
        Statement statement = migrator.createStatement()) {
      statement.execute(
          "create or replace function "
              + unapproved
              + " returns int language sql stable as 'select 1'");
    }
    try {
      try (Connection runtime = runtimeRole()) {
        assertThat(
                single(
                    runtime,
                    "select count(*) from "
                        + RestrictedMembershipLookupFixture.FUNCTION
                        + "('issuer', 'subject')"))
            .as("positive control")
            .isEqualTo("0");
        assertThat(sqlState(runtime, "select " + unapproved)).isEqualTo(INSUFFICIENT_PRIVILEGE);
      }
    } finally {
      try (Connection migrator = migrationRole();
          Statement statement = migrator.createStatement()) {
        statement.execute("drop function " + unapproved);
      }
    }
  }

  /** Nem a role que a criou: depois da entrega, EXECUTE só existe para nexus_app. */
  @Test
  void theMigrationRoleCannotExecuteTheLookupItHandedOver() throws SQLException {
    try (Connection migrator = migrationRole()) {
      assertThat(
              sqlState(
                  migrator,
                  "select * from " + RestrictedMembershipLookupFixture.FUNCTION + "('i', 's')"))
          .isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * A role de runtime não pode mudar, substituir, apagar nem tomar a função, nem acrescentar outra.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "alter function " + SIGNATURE + " set search_path = public",
        "alter function " + SIGNATURE + " security invoker",
        "alter function " + SIGNATURE + " owner to nexus_app",
        "drop function " + SIGNATURE,
        "create or replace function "
            + RestrictedMembershipLookupFixture.FUNCTION
            + "(p_issuer text, p_subject text)"
            + " returns table (tenant_id uuid, role text, tenant_status text)"
            + " language sql stable as 'select null::uuid, null, null'",
        "create function "
            + LOOKUP_SCHEMA
            + ".added_by_runtime() returns int"
            + " language sql as 'select 1'"
      })
  void theRuntimeRoleCannotAlterTheLookup(String statement) throws SQLException {
    try (Connection runtime = runtimeRole()) {
      assertThat(sqlState(runtime, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * GRANT e REVOKE feitos por uma role que tem EXECUTE sem a opção de concessão não falham no
   * PostgreSQL: levantam um aviso (01007 "no privileges were granted", 01006 "no privileges could
   * be revoked") e não mudam nada. Por isso a garantia é conferida no resultado, a ACL da função, e
   * não num erro.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "grant execute on function " + SIGNATURE + " to public | 01007",
        "revoke execute on function " + SIGNATURE + " from nexus_app | 01006"
      })
  void privilegeChangesByTheRuntimeRoleHaveNoEffect(String statement, String warning)
      throws SQLException {
    try (Connection runtime = runtimeRole();
        Statement session = runtime.createStatement()) {
      session.execute(statement);
      assertThat((Throwable) session.getWarnings()).isNotNull();
      assertThat(session.getWarnings().getSQLState()).isEqualTo(warning);
    }
    try (Connection migrator = migrationRole()) {
      assertThat(
              rows(
                  migrator,
                  "select (case when a.grantee = 0 then 'public' else pg_get_userbyid(a.grantee)"
                      + " end) || ' ' || a.privilege_type"
                      + " from pg_proc p, aclexplode(p.proacl) a"
                      + " where p.oid = '"
                      + SIGNATURE
                      + "'::regprocedure and a.grantee <> p.proowner"))
          .containsExactly("nexus_app EXECUTE");
    }
  }

  /** A role de runtime não pode virar a role de consulta nem a de migrations. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "set role nexus_lookup",
        "set role nexus_migrator",
        "set session authorization nexus_lookup"
      })
  void theRuntimeRoleCannotAssumeAPrivilegedRole(String statement) throws SQLException {
    try (Connection runtime = runtimeRole()) {
      assertThat(sqlState(runtime, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * Só a role de migrations pode assumir a de consulta: com SET, sem INHERIT (não leva
   * implicitamente as leituras dela) e sem ADMIN (não pode repassar a role). A própria role de
   * consulta não pertence a nenhuma outra.
   */
  @Test
  void onlyTheMigrationRoleMayAssumeTheLookupRoleAndItCannotPassItOn() throws SQLException {
    try (Connection migrator = migrationRole()) {
      assertThat(
              rows(
                  migrator,
                  """
                  select pg_get_userbyid(member) || ' set=' || set_option
                         || ' inherit=' || inherit_option || ' admin=' || admin_option
                    from pg_auth_members
                   where roleid = to_regrole('nexus_lookup')
                  """))
          .containsExactly("nexus_migrator set=true inherit=false admin=false");
      assertThat(
              rows(
                  migrator,
                  "select roleid::regrole::text from pg_auth_members"
                      + " where member = to_regrole('nexus_lookup')"))
          .isEmpty();
      assertThat(sqlState(migrator, "grant nexus_lookup to nexus_app"))
          .isEqualTo(INSUFFICIENT_PRIVILEGE);

      // INHERIT FALSE: sem SET ROLE, a role de migrations não leva os privilégios da role de
      // consulta, nem o EXECUTE na função de que esta é dona.
      assertThat(
              single(
                  migrator,
                  "select has_function_privilege('nexus_migrator', '"
                      + SIGNATURE
                      + "', 'EXECUTE')"))
          .isEqualTo("f");
    }
  }

  /** A role de consulta só lê as colunas declaradas, não grava nada e não muda nada. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "select slug from " + DATA_SCHEMA + ".tenants",
        "update " + DATA_SCHEMA + ".memberships set role = 'OWNER'",
        "delete from " + DATA_SCHEMA + ".memberships",
        "insert into "
            + DATA_SCHEMA
            + ".identities (id, issuer, subject)"
            + " values (gen_random_uuid(), 'i', 's')",
        "alter table " + DATA_SCHEMA + ".memberships no force row level security",
        "drop policy memberships_tenant_isolation on " + DATA_SCHEMA + ".memberships",
        "create table " + LOOKUP_SCHEMA + ".planted (id int)",
        "create temporary table planted (id int)"
      })
  void theLookupRoleCannotWriteOrChangeAnything(String statement) throws SQLException {
    try (Connection migrator = migrationRole();
        Statement session = migrator.createStatement()) {
      migrator.setAutoCommit(false);
      session.execute("set local role nexus_lookup");
      assertThat(single(migrator, "select count(*) >= 0 from " + DATA_SCHEMA + ".identities"))
          .as("positive control: the declared read works")
          .isEqualTo("t");
      assertThat(sqlState(migrator, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
      migrator.rollback();
    }
  }

  /**
   * Uma função publicada nunca é editada no lugar: o CREATE OR REPLACE da role de migrations falha
   * com "must be owner". A mudança prevista é DROP + CREATE + concessão + transferência num
   * changeset só; depois dela, o corpo novo responde, e a função volta a corresponder ao modelo
   * aprovado.
   *
   * <p>A prova usa uma função e um schema próprios: substituir aqui a consulta de memberships faria
   * todo outro teste do exemplo exercitar a substituição, e não a receita.
   */
  @Test
  void aPublishedLookupChangesOnlyByRepeatingTheWholeRecipe() throws SQLException {
    try (Connection migrator = migrationRole()) {
      assertThat(
              sqlState(
                  migrator,
                  "create or replace function "
                      + RestrictedMembershipLookupFixture.FUNCTION
                      + "(p_issuer text, p_subject text)"
                      + " returns table (tenant_id uuid, role text, tenant_status text)"
                      + " language sql stable strict security definer"
                      + " set search_path = pg_catalog, pg_temp"
                      + " as 'select null::uuid, null, null where false'"))
          .isEqualTo(INSUFFICIENT_PRIVILEGE);
    }

    PostgresTestDatabase.shared().createFixtureSchema(EVOLUTION_SCHEMA);
    RestrictedMembershipLookupFixture.applyChangelog(
        "db/fixture/restricted-membership-lookup/evolution-changelog.yaml");
    String published = evolutionProbeOid();
    assertThat(evolutionProbeVersion()).isEqualTo("published");
    try (Connection migrator = migrationRole()) {
      assertThat(
              sqlState(
                  migrator,
                  "create or replace function "
                      + EVOLUTION_PROBE
                      + " returns table (version text) language sql stable strict security definer"
                      + " set search_path = pg_catalog, pg_temp as 'select ''edited''::text'"))
          .as("the migration role cannot edit the published function in place")
          .isEqualTo(INSUFFICIENT_PRIVILEGE);
    }

    RestrictedMembershipLookupFixture.applyChangelog(
        "db/fixture/restricted-membership-lookup/evolution-replacement-changelog.yaml");

    assertThat(evolutionProbeOid())
        .as("a new function replaced the old one")
        .isNotEqualTo(published);
    assertThat(evolutionProbeVersion()).isEqualTo("replaced");
    try (Connection connection = migrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection,
                  EVOLUTION_SCHEMA,
                  DATA_SCHEMA,
                  new ApprovedLookupAccess(
                      Map.of(EVOLUTION_PROBE, "TABLE(version text)"),
                      RestrictedMembershipLookupFixture.APPROVED.readableColumns())))
          .isEmpty();
    }
  }

  private static String evolutionProbeOid() throws SQLException {
    try (Connection migrator = migrationRole()) {
      return single(migrator, "select '" + EVOLUTION_PROBE + "'::regprocedure::oid::text");
    }
  }

  /** Chamada como a role de runtime: a substituição manteve EXECUTE para ela, e só para ela. */
  private static String evolutionProbeVersion() throws SQLException {
    try (Connection runtime = runtimeRole()) {
      return single(runtime, "select version from " + EVOLUTION_SCHEMA + ".version_probe('x')");
    }
  }

  /**
   * O Liquibase roda um changeset de SQL formatado numa transação só: uma falha entre a concessão
   * temporária e a revogação dela não deixa função, nem CREATE para a role de consulta, nem linha
   * no histórico.
   */
  @Test
  void aTransferInterruptedByAFailureLeavesNothingBehind() throws SQLException {
    SQLException failure =
        catchThrowableOfType(
            SQLException.class,
            () ->
                RestrictedMembershipLookupFixture.applyChangelog(
                    "db/fixture/restricted-membership-lookup/interrupted-transfer-changelog.yaml"));

    assertThat((Throwable) failure).isNotNull();
    assertThat(failure.getSQLState()).isEqualTo(DIVISION_BY_ZERO);
    try (Connection migrator = migrationRole()) {
      assertThat(
              single(
                  migrator,
                  "select to_regprocedure('"
                      + LOOKUP_SCHEMA
                      + ".interrupted_lookup(text)') is null"))
          .isEqualTo("t");
      assertThat(
              single(
                  migrator,
                  "select has_schema_privilege('nexus_lookup', '" + LOOKUP_SCHEMA + "', 'CREATE')"))
          .isEqualTo("f");
      assertThat(
              single(
                  migrator,
                  "select count(*) from "
                      + DATA_SCHEMA
                      + ".databasechangelog where id = 'interrupted-lookup-transfer'"))
          .isEqualTo("0");
      assertThat(
              RestrictedLookupCatalog.violations(
                  migrator, LOOKUP_SCHEMA, DATA_SCHEMA, RestrictedMembershipLookupFixture.APPROVED))
          .isEmpty();
    }
  }

  /**
   * Não é STABLE que mantém uma consulta só de leitura. O PostgreSQL recusa um INSERT, UPDATE ou
   * DELETE escrito diretamente numa função SQL não volátil, mas uma função STABLE ainda pode chamar
   * uma volátil que grava, ou {@code set_config}. O controle positivo mostra exatamente isso:
   * chamada pelo superusuário, uma função STABLE grava por meio de uma volátil. O que segura uma
   * consulta são os privilégios da role de consulta: ela é dona da função, não tem EXECUTE na que
   * grava nem INSERT na tabela, então a mesma chamada feita pela role de runtime falha com 42501 e
   * não grava nada.
   */
  @Test
  void privilegesNotVolatilityKeepALookupFromWriting() throws SQLException {
    String schema = "fixture_lookup_volatility";
    PostgresTestDatabase.shared().createFixtureSchema(schema);
    try (Connection migrator = migrationRole();
        Statement statement = migrator.createStatement()) {
      for (String sql :
          List.of(
              "create table if not exists %s.written (id int)",
              "create or replace function %s.volatile_writer() returns int language sql volatile"
                  + " as 'insert into %s.written values (1) returning 1'",
              "create or replace function %s.stable_reader(p text) returns int language sql stable"
                  + " strict security definer set search_path = pg_catalog, pg_temp"
                  + " as 'select %s.volatile_writer()'",
              "revoke all on function %s.stable_reader(text) from public",
              "grant execute on function %s.stable_reader(text) to nexus_app",
              "grant usage on schema %s to nexus_lookup",
              "grant create on schema %s to nexus_lookup",
              "alter function %s.stable_reader(text) owner to nexus_lookup",
              "revoke create on schema %s from nexus_lookup")) {
        statement.execute(sql.replace("%s", schema));
      }
    }
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      assertThat(single(superuser, "select " + schema + ".volatile_writer()"))
          .as("positive control: the writer writes")
          .isEqualTo("1");
      assertThat(single(superuser, "select count(*) from " + schema + ".written")).isEqualTo("1");
    }

    try (Connection runtime = runtimeRole();
        Statement statement = runtime.createStatement()) {
      SQLException refused =
          catchThrowableOfType(
              SQLException.class,
              () -> statement.execute("select " + schema + ".stable_reader('x')"));
      assertThat((Throwable) refused).isNotNull();
      assertThat(refused.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE);
      // A recusa é a falta de EXECUTE da role de consulta na função que grava, e não algo da role
      // de runtime, que pode chamar a própria consulta.
      assertThat(refused.getMessage()).contains("permission denied for function volatile_writer");
    }
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      assertThat(single(superuser, "select count(*) from " + schema + ".written"))
          .as("nothing written through the lookup")
          .isEqualTo("1");
    }
  }

  /** A role de consulta só existe para ser dona: nunca pode abrir uma sessão. */
  @Test
  void theLookupRoleCannotLogInEvenWithThePasswordOfAnotherRole() {
    SQLException refused =
        catchThrowableOfType(
            SQLException.class,
            () ->
                DriverManager.getConnection(
                        PostgresTestDatabase.shared().jdbcUrl(),
                        PostgresTestDatabase.LOOKUP_ROLE,
                        PostgresTestDatabase.shared().runtimePassword())
                    .close());
    assertThat((Throwable) refused).isNotNull();
    assertThat(refused.getSQLState()).isIn("28000", "28P01");
  }

  private static Connection migrationRole() throws SQLException {
    return PostgresTestDatabase.shared().connectAsMigrationRole();
  }

  private static Connection runtimeRole() throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(),
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.shared().runtimePassword());
  }

  /** Os comandos são constantes desta classe; nada vem da entrada. */
  private static String single(Connection connection, String sql) throws SQLException {
    List<String> values = rows(connection, sql);
    assertThat(values).hasSize(1);
    return values.get(0);
  }

  private static List<String> rows(Connection connection, String sql) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(sql)) {
      while (result.next()) {
        values.add(result.getString(1));
      }
    }
    return values;
  }

  /**
   * Executa o comando dentro de um savepoint quando a conexão está numa transação, para um teste
   * poder continuar usando a transação depois de uma falha esperada.
   */
  private static String sqlState(Connection connection, String sql) throws SQLException {
    boolean inTransaction = !connection.getAutoCommit();
    java.sql.Savepoint savepoint = inTransaction ? connection.setSavepoint() : null;
    try (Statement statement = connection.createStatement()) {
      statement.execute(sql);
      return "00000";
    } catch (SQLException failure) {
      if (savepoint != null) {
        connection.rollback(savepoint);
      }
      return failure.getSQLState();
    }
  }
}
