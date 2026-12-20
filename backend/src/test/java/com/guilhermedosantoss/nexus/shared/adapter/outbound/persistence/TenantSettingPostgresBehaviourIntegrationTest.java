package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Pins the PostgreSQL behaviour the tenant transaction boundary is built on.
 *
 * <p>These are facts about the database, not about the application code: how a transaction-local
 * setting behaves at commit and rollback, what a connection reports before and after, and why the
 * session-level variant is forbidden. They are checked on the pinned server version because the
 * whole isolation design rests on them; if an upgrade changed any of them, this class fails before
 * any business test does.
 *
 * <p>Each test uses its own plain JDBC connection as the runtime role, with no pool and no Spring
 * transaction, so nothing but PostgreSQL is being observed.
 */
@IntegrationTest
class TenantSettingPostgresBehaviourIntegrationTest {

  private static final String SET_LOCAL = "select set_config('app.tenant_id', ?, true)";
  private static final String SET_SESSION = "select set_config('app.tenant_id', ?, false)";
  private static final String RAW_SETTING = "select current_setting('app.tenant_id', true)";
  private static final String POLICY_VALUE =
      "select nullif(current_setting('app.tenant_id', true), '')::uuid";

  /** PostgreSQL SQLSTATE of text that cannot be converted to the requested type. */
  private static final String INVALID_TEXT_REPRESENTATION = "22P02";

  @BeforeAll
  static void createProbe() throws SQLException {
    TenantIsolationProbe.createTable();
  }

  /** A connection that never had a tenant reports SQL NULL: the setting does not exist yet. */
  @Test
  void aFreshConnectionHasNoTenant() throws SQLException {
    try (Connection connection = connectAsRuntimeRole()) {
      assertThat(queryText(connection, RAW_SETTING)).isNull();
      assertThat(queryObject(connection, POLICY_VALUE)).isNull();
    }
  }

  @Test
  void aTransactionLocalTenantIsVisibleInsideItsTransaction() throws SQLException {
    String tenant = UUID.randomUUID().toString();
    try (Connection connection = connectAsRuntimeRole()) {
      connection.setAutoCommit(false);

      assertThat(queryText(connection, SET_LOCAL, tenant)).isEqualTo(tenant);
      assertThat(queryText(connection, RAW_SETTING)).isEqualTo(tenant);
      assertThat(queryObject(connection, POLICY_VALUE)).isEqualTo(UUID.fromString(tenant));
      connection.rollback();
    }
  }

  /**
   * After the transaction the setting is an empty string, not NULL. This is why every policy wraps
   * it in {@code nullif(..., '')}: casting the empty string to {@code uuid} would raise an error
   * instead of matching no row.
   */
  @Test
  void commitDiscardsATransactionLocalTenantAndLeavesAnEmptyString() throws SQLException {
    try (Connection connection = connectAsRuntimeRole()) {
      connection.setAutoCommit(false);
      queryText(connection, SET_LOCAL, UUID.randomUUID().toString());
      connection.commit();

      assertThat(queryText(connection, RAW_SETTING)).isEmpty();
      assertThat(queryObject(connection, POLICY_VALUE)).isNull();
      connection.rollback();
    }
  }

  @Test
  void rollbackDiscardsATransactionLocalTenant() throws SQLException {
    try (Connection connection = connectAsRuntimeRole()) {
      connection.setAutoCommit(false);
      queryText(connection, SET_LOCAL, UUID.randomUUID().toString());
      connection.rollback();

      assertThat(queryText(connection, RAW_SETTING)).isEmpty();
      assertThat(queryObject(connection, POLICY_VALUE)).isNull();
      connection.rollback();
    }
  }

  /**
   * Outside an explicit transaction each statement is its own transaction, so a "local" tenant ends
   * with the statement that set it. Binding the tenant without opening a transaction first protects
   * nothing, which is why only the transaction runner may do it.
   */
  @Test
  void aTransactionLocalTenantSetInAutocommitDoesNotReachTheNextStatement() throws SQLException {
    String tenant = UUID.randomUUID().toString();
    try (Connection connection = connectAsRuntimeRole()) {
      assertThat(connection.getAutoCommit()).isTrue();

      assertThat(queryText(connection, SET_LOCAL, tenant)).isEqualTo(tenant);
      assertThat(queryText(connection, RAW_SETTING)).isEmpty();
    }
  }

  /**
   * Control experiment for the third argument of {@code set_config}. With {@code false} the tenant
   * survives the commit and stays on the session: on a pooled connection it would be inherited by
   * the next request. The connection is private to this test and closed at the end.
   */
  @Test
  void aSessionLevelTenantWouldSurviveCommitWhichIsWhyItIsForbidden() throws SQLException {
    String tenant = UUID.randomUUID().toString();
    try (Connection connection = connectAsRuntimeRole()) {
      connection.setAutoCommit(false);
      queryText(connection, SET_SESSION, tenant);
      connection.commit();

      assertThat(queryText(connection, RAW_SETTING)).isEqualTo(tenant);
      connection.rollback();
    }
  }

  /** The setting accepts a tenant in a read-only transaction, so read paths can be read-only. */
  @Test
  void aTenantCanBeBoundInAReadOnlyTransaction() throws SQLException {
    String tenant = UUID.randomUUID().toString();
    try (Connection connection = connectAsRuntimeRole()) {
      connection.setReadOnly(true);
      connection.setAutoCommit(false);

      assertThat(queryText(connection, SET_LOCAL, tenant)).isEqualTo(tenant);
      assertThat(queryObject(connection, POLICY_VALUE)).isEqualTo(UUID.fromString(tenant));
      connection.rollback();
    }
  }

  /**
   * A value that is not a UUID makes the policy expression fail, so a query against a protected
   * table raises an error. An invalid context can produce an error or no rows, never rows.
   */
  @Test
  void aMalformedTenantMakesProtectedQueriesFailInsteadOfReturningRows() throws SQLException {
    try (Connection connection = connectAsRuntimeRole()) {
      connection.setAutoCommit(false);
      queryText(connection, SET_LOCAL, "not-a-uuid");

      SQLException failure =
          catchThrowableOfType(
              SQLException.class,
              () -> queryObject(connection, "select count(*) from tenant_isolation_probe"));

      // SQLException is also an Iterable, so the assertion target is stated explicitly.
      assertThat((Throwable) failure).isNotNull();
      assertThat(failure.getSQLState()).isEqualTo(INVALID_TEXT_REPRESENTATION);
      connection.rollback();
    }
  }

  private static Connection connectAsRuntimeRole() throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    return DriverManager.getConnection(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }

  private static String queryText(Connection connection, String sql, String... parameters)
      throws SQLException {
    return (String) queryObject(connection, sql, parameters);
  }

  private static Object queryObject(Connection connection, String sql, String... parameters)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setString(index + 1, parameters[index]);
      }
      try (ResultSet resultSet = statement.executeQuery()) {
        assertThat(resultSet.next()).isTrue();
        return resultSet.getObject(1);
      }
    }
  }
}
