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
 * Fixa o comportamento do PostgreSQL em que se apoia a fronteira da transação de tenant.
 *
 * <p>São fatos sobre o banco, não sobre o código da aplicação: como uma configuração local da
 * transação se comporta na confirmação e no desfazimento, o que uma conexão responde antes e
 * depois, e por que a variante no nível da sessão é proibida. São conferidos na versão fixada do
 * servidor porque todo o desenho do isolamento repousa neles; se uma atualização mudasse algum,
 * esta classe falharia antes de qualquer teste de negócio.
 *
 * <p>Cada teste usa a própria conexão JDBC simples como a role de runtime, sem pool e sem transação
 * do Spring, então nada além do PostgreSQL está sendo observado.
 */
@IntegrationTest
class TenantSettingPostgresBehaviourIntegrationTest {

  private static final String SET_LOCAL = "select set_config('app.tenant_id', ?, true)";
  private static final String SET_SESSION = "select set_config('app.tenant_id', ?, false)";
  private static final String RAW_SETTING = "select current_setting('app.tenant_id', true)";
  private static final String POLICY_VALUE =
      "select nullif(current_setting('app.tenant_id', true), '')::uuid";

  /** SQLSTATE do PostgreSQL para um texto que não pode ser convertido ao tipo pedido. */
  private static final String INVALID_TEXT_REPRESENTATION = "22P02";

  @BeforeAll
  static void createProbe() throws SQLException {
    TenantIsolationProbe.createTable();
  }

  /**
   * Uma conexão que nunca teve uma organização responde SQL NULL: a configuração ainda não existe.
   */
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
   * Depois da transação a configuração é um texto vazio, não NULL. É por isso que toda política a
   * envolve em {@code nullif(..., '')}: converter o texto vazio para {@code uuid} levantaria um
   * erro, em vez de não corresponder a linha nenhuma.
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
   * Fora de uma transação explícita, cada comando é a própria transação, então uma organização
   * "local" termina com o comando que a definiu. Definir a organização sem antes abrir uma
   * transação não protege nada, e por isso só o executor de transações pode fazê-lo.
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
   * Experimento de controle para o terceiro argumento de {@code set_config}. Com {@code false}, a
   * organização sobrevive à confirmação e fica na sessão: numa conexão do pool, a requisição
   * seguinte a herdaria. A conexão é só deste teste e é fechada no fim.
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

  /**
   * A configuração aceita uma organização numa transação só de leitura, então os caminhos de
   * leitura podem ser só de leitura.
   */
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
   * Um valor que não é um UUID faz a expressão da política falhar, então uma consulta a uma tabela
   * protegida levanta um erro. Um contexto inválido pode produzir um erro ou nenhuma linha, nunca
   * linhas.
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

      // SQLException também é Iterable, então o alvo da asserção é dito explicitamente.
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
