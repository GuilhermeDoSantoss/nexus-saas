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
 * Proves the database privilege model with a real PostgreSQL: migrations are applied by the
 * migration role, and the application talks to the database as a role that can neither bypass
 * Row-Level Security nor change the schema.
 *
 * <p>These facts are the precondition for tenant isolation. If any of them stops holding, every
 * isolation guarantee built on top is void, so they are verified against the catalog instead of
 * being assumed from the provisioning script.
 */
@IntegrationTest
class DatabaseFoundationIntegrationTest {

  /** PostgreSQL SQLSTATE for insufficient_privilege. */
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  private final JdbcClient jdbcClient;
  private final DataSource dataSource;

  @Autowired
  DatabaseFoundationIntegrationTest(JdbcClient jdbcClient, DataSource dataSource) {
    this.jdbcClient = jdbcClient;
    this.dataSource = dataSource;
  }

  /**
   * Both identities are checked: {@code current_user} can be changed by {@code SET ROLE}, while
   * {@code session_user} is the login that authenticated. A pool connected as the migration role
   * would own the tables, and an owner is not subject to Row-Level Security unless it is forced.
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
   * SUPERUSER or BYPASSRLS on any application role would turn Row-Level Security into a no-op for
   * that role, and CREATEROLE would let it grant itself such an attribute. The migration role is
   * included on purpose: owning the schema must not require any cluster-level power.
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
   * The lookup role is a container of privileges for lookups that run before a tenant is known, not
   * an identity: nobody may open a session as it.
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
   * An owner can alter or drop the policies of its own tables and is exempt from them unless {@code
   * FORCE ROW LEVEL SECURITY} is set, so the runtime role must own nothing at all.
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

  /** A membership would let a runtime connection {@code SET ROLE} into a more privileged role. */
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
   * Catalog view of the baseline changeset: nothing is reachable through PUBLIC, and the runtime
   * role can resolve names in the schema but can create neither objects nor temporary tables.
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

  /** Behavioural counterpart of the catalog check above: the statement itself is refused. */
  @Test
  void runtimeRoleCannotCreateSchemaObjects() {
    Throwable failure =
        catchThrowable(
            () -> jdbcClient.sql("create table public.runtime_role_probe (id integer)").update());

    assertThat(failure).isInstanceOf(DataAccessException.class);
    assertThat(sqlStateOf(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE);
  }

  /**
   * The history tables belong to the migration role and receive no grant. A runtime role able to
   * write them could mark a changeset as applied, or make Liquibase run it again.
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
   * PostgreSQL grants EXECUTE on new functions to PUBLIC unless default privileges say otherwise.
   * The probe function is created inside a transaction that is always rolled back.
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
   * The runtime credential is valid for the application database only: CONNECT on the maintenance
   * databases is revoked from PUBLIC by the provisioning script, so a leaked credential cannot be
   * used to explore the rest of the cluster.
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
   * Ownership of the history table shows which credential ran the migrations: had Liquibase used
   * the runtime pool, the runtime role would own it (and the creation would have failed first).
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
              // Fixtures keep Liquibase histories of their own in fixture schemas: only the
              // application's history, in public, says who ran the application's changesets.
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
