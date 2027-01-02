package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Prova o modelo de privilégios do banco com um PostgreSQL real: as migrations são aplicadas pela
 * role de migrations, e a aplicação fala com o banco como uma role que não pode contornar o
 * Row-Level Security nem mudar o schema.
 *
 * <p>Estes fatos são a precondição do isolamento entre organizações. Se algum deles deixar de
 * valer, toda garantia construída sobre eles cai, então são conferidos no catálogo, em vez de
 * supostos a partir do script de provisionamento.
 */
@IntegrationTest
class DatabaseFoundationIntegrationTest {

  /** O SQLSTATE do PostgreSQL para insufficient_privilege. */
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  private final JdbcClient jdbcClient;
  private final DataSource dataSource;

  @Autowired
  DatabaseFoundationIntegrationTest(JdbcClient jdbcClient, DataSource dataSource) {
    this.jdbcClient = jdbcClient;
    this.dataSource = dataSource;
  }

  /**
   * As duas identidades são conferidas: {@code current_user} pode ser mudado por {@code SET ROLE},
   * enquanto {@code session_user} é o login que se autenticou. Um pool conectado como a role de
   * migrations seria dono das tabelas, e uma dona não está sujeita ao Row-Level Security, a menos
   * que ele seja forçado.
   */
  @Test
  void runtimePoolConnectsAsTheRuntimeRole() {
    String currentUser = jdbcClient.sql("select current_user").query(String.class).single();
    String sessionUser = jdbcClient.sql("select session_user").query(String.class).single();

    assertThat(currentUser).isEqualTo(PostgresTestDatabase.RUNTIME_ROLE);
    assertThat(sessionUser).isEqualTo(PostgresTestDatabase.RUNTIME_ROLE);
  }

  @Test
  void runtimePoolIsTheExplicitlySizedHikariPool() {
    assertThat(dataSource).isInstanceOf(HikariDataSource.class);
    HikariDataSource hikari = (HikariDataSource) dataSource;

    assertThat(hikari.getPoolName()).isEqualTo("nexus-runtime");
    assertThat(hikari.getMaximumPoolSize()).isEqualTo(4);
    assertThat(hikari.getConnectionTimeout()).isEqualTo(3000);
  }

  /**
   * SUPERUSER ou BYPASSRLS em qualquer role da aplicação faria o Row-Level Security não valer nada
   * para ela, e CREATEROLE a deixaria conceder a si mesma um atributo desses. A role de migrations
   * está incluída de propósito: ser dona do schema não pode exigir poder nenhum sobre o cluster.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.MIGRATION_ROLE,
        PostgresTestDatabase.LOOKUP_ROLE
      })
  void applicationRolesCannotBypassRowLevelSecurityNorEscalate(String role) {
    Map<String, Object> attributes =
        jdbcClient
            .sql(
                """
                select rolsuper, rolbypassrls, rolcreaterole, rolcreatedb, rolreplication
                  from pg_roles
                 where rolname = :role
                """)
            .param("role", role)
            .query()
            .singleRow();

    assertThat(attributes)
        .containsEntry("rolsuper", false)
        .containsEntry("rolbypassrls", false)
        .containsEntry("rolcreaterole", false)
        .containsEntry("rolcreatedb", false)
        .containsEntry("rolreplication", false);
  }

  /**
   * A role de consulta é um recipiente de privilégios para as consultas que rodam antes de se saber
   * a organização, e não uma identidade: ninguém pode abrir uma sessão como ela.
   */
  @Test
  void lookupRoleCannotLogIn() {
    Boolean canLogin =
        jdbcClient
            .sql("select rolcanlogin from pg_roles where rolname = :role")
            .param("role", PostgresTestDatabase.LOOKUP_ROLE)
            .query(Boolean.class)
            .single();

    assertThat(canLogin).isFalse();
  }

  /**
   * Uma dona pode alterar ou apagar as políticas das próprias tabelas e fica fora delas, a menos
   * que {@code FORCE ROW LEVEL SECURITY} esteja definido, então a role de runtime não pode ser dona
   * de nada.
   */
  @Test
  void runtimeRoleOwnsNoDatabaseObject() {
    Long ownedRelations =
        jdbcClient
            .sql(
                """
                select count(*)
                  from pg_class c
                  join pg_roles r on r.oid = c.relowner
                 where r.rolname = :role
                """)
            .param("role", PostgresTestDatabase.RUNTIME_ROLE)
            .query(Long.class)
            .single();

    assertThat(ownedRelations).isZero();
  }

  /**
   * Pertencer a outra role deixaria uma conexão de runtime fazer {@code SET ROLE} para uma com mais
   * privilégios.
   */
  @Test
  void runtimeRoleIsNotMemberOfAnyOtherRole() {
    Long memberships =
        jdbcClient
            .sql(
                """
                select count(*)
                  from pg_auth_members m
                  join pg_roles r on r.oid = m.member
                 where r.rolname = :role
                """)
            .param("role", PostgresTestDatabase.RUNTIME_ROLE)
            .query(Long.class)
            .single();

    assertThat(memberships).isZero();
  }

  /**
   * A visão, no catálogo, do primeiro changeset: nada é alcançável por PUBLIC, e a role de runtime
   * resolve nomes no schema, mas não cria objetos nem tabelas temporárias.
   */
  @Test
  void schemaPrivilegesAreDenyByDefault() {
    Map<String, Object> privileges =
        jdbcClient
            .sql(
                """
                select has_schema_privilege('public', 'public', 'USAGE')    as public_usage,
                       has_schema_privilege('public', 'public', 'CREATE')   as public_create,
                       has_schema_privilege('nexus_app', 'public', 'USAGE') as runtime_usage,
                       has_schema_privilege('nexus_app', 'public', 'CREATE') as runtime_create,
                       has_database_privilege('public', current_database(), 'CONNECT')
                         as public_connect,
                       has_database_privilege('nexus_app', current_database(), 'TEMPORARY')
                         as runtime_temporary
                """)
            .query()
            .singleRow();

    assertThat(privileges)
        .containsEntry("public_usage", false)
        .containsEntry("public_create", false)
        .containsEntry("runtime_usage", true)
        .containsEntry("runtime_create", false)
        .containsEntry("public_connect", false)
        .containsEntry("runtime_temporary", false);
  }

  /**
   * O comportamento que corresponde à conferência do catálogo acima: o próprio comando é recusado.
   */
  @Test
  void runtimeRoleCannotCreateSchemaObjects() {
    Throwable failure =
        catchThrowable(
            () -> jdbcClient.sql("create table public.runtime_role_probe (id integer)").update());

    assertThat(failure).isInstanceOf(DataAccessException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /**
   * As tabelas de histórico são da role de migrations e não recebem concessão nenhuma. Uma role de
   * runtime capaz de gravá-las poderia marcar um changeset como aplicado ou fazer o Liquibase
   * rodá-lo de novo.
   */
  @Test
  void runtimeRoleCannotReadTheMigrationHistory() {
    Throwable failure =
        catchThrowable(
            () -> jdbcClient.sql("select count(*) from databasechangelog").query().singleRow());

    assertThat(failure).isInstanceOf(DataAccessException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /**
   * O PostgreSQL concede EXECUTE em funções novas a PUBLIC, a menos que os privilégios padrão digam
   * outra coisa. A função de sondagem é criada dentro de uma transação que é sempre desfeita.
   */
  @Test
  void functionsCreatedByMigrationsAreNotExecutableByTheRuntimeRoleByDefault() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      connection.setAutoCommit(false);
      try {
        statement.execute(
            "create function default_privilege_probe() returns integer language sql as 'select 1'");
        try (ResultSet privilege =
            statement.executeQuery(
                "select has_function_privilege('nexus_app', 'default_privilege_probe()', 'EXECUTE'),"
                    + " has_function_privilege('public', 'default_privilege_probe()', 'EXECUTE')")) {
          assertThat(privilege.next()).isTrue();
          assertThat(privilege.getBoolean(1)).as("runtime role may execute").isFalse();
          assertThat(privilege.getBoolean(2)).as("PUBLIC may execute").isFalse();
        }
      } finally {
        connection.rollback();
      }
    }
  }

  /**
   * A credencial de runtime só vale para o banco da aplicação: o script de provisionamento revoga
   * de PUBLIC o CONNECT nos bancos de manutenção, então uma credencial vazada não serve para
   * explorar o resto do cluster.
   */
  @ParameterizedTest
  @ValueSource(strings = {"postgres", "template1"})
  void runtimeRoleCannotConnectToMaintenanceDatabases(String database) {
    PostgresTestDatabase postgres = PostgresTestDatabase.shared();

    Throwable failure =
        catchThrowable(() ->
            DriverManager.getConnection(
                    postgres.jdbcUrlForDatabase(database),
                    PostgresTestDatabase.RUNTIME_ROLE,
                    postgres.runtimePassword())
                .close());

    assertThat(failure).isInstanceOf(SQLException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /**
   * A dona da tabela de histórico mostra qual credencial rodou as migrations: se o Liquibase
   * tivesse usado o pool de runtime, a role de runtime seria a dona (e a criação teria falhado
   * antes).
   */
  @Test
  void liquibaseAppliedTheBaselineAsTheMigrationRole() throws SQLException {
    List<String> executedChangesets = new ArrayList<>();
    String historyTableOwner;

    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      try (ResultSet rows =
          statement.executeQuery(
              "select id from public.databasechangelog where exectype = 'EXECUTED'"
                  + " order by orderexecuted")) {
        while (rows.next()) {
          executedChangesets.add(rows.getString("id"));
        }
      }
      try (ResultSet owner =
          statement.executeQuery(
              // Os exemplos de teste guardam históricos próprios do Liquibase em schemas de teste:
              // só o histórico da aplicação, em public, diz quem rodou os changesets dela.
              "select tableowner from pg_tables"
                  + " where schemaname = 'public' and tablename = 'databasechangelog'")) {
        assertThat(owner.next()).isTrue();
        historyTableOwner = owner.getString("tableowner");
      }
    }

    assertThat(executedChangesets)
        .containsSubsequence(
            "platform-schema-privileges-baseline", "tenant-isolation-restricted-lookup-schema");
    assertThat(historyTableOwner).isEqualTo(PostgresTestDatabase.MIGRATION_ROLE);
  }

  private static String sqlStateOf(Throwable failure) {
    Throwable cause = failure;
    while (cause != null) {
      if (cause instanceof SQLException sqlException) {
        return sqlException.getSQLState();
      }
      cause = cause.getCause();
    }
    return null;
  }
}
