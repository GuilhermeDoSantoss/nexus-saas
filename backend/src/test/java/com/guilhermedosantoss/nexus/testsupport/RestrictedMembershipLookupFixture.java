package com.guilhermedosantoss.nexus.testsupport;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import liquibase.Scope;
import liquibase.command.CommandScope;
import liquibase.command.core.UpdateCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * A consulta de memberships da ADR-013, montada pelo Liquibase em schemas de exemplo ({@code
 * ISO-03}).
 *
 * <p>Por que um exemplo, se a função real existe no schema {@code lookup}: aqui a receita é provada
 * à parte das tabelas da aplicação. Um teste pode aplicá-la pela metade, quebrá-la de propósito ou
 * enchê-la com dezenas de milhares de linhas sem tocar no que os outros testes do banco
 * compartilhado leem. O exemplo repete o modelo e a receita exata (passagem da posse sob o
 * Liquibase, privilégios, {@code search_path} fixado, acesso só de leitura, revogação, isolamento)
 * num PostgreSQL real.
 *
 * <p>Como roda: os changelogs de {@code db/fixture/restricted-membership-lookup} são aplicados pelo
 * Liquibase, conectado como a role de migrations, com tabelas de histórico próprias no schema de
 * dados do exemplo; o histórico da aplicação nunca é tocado. Aplicar é idempotente (o Liquibase
 * pula changesets já aplicados), então toda classe de teste pode chamar {@link #apply()}.
 */
public final class RestrictedMembershipLookupFixture {

  /**
   * Faz as vezes de {@code lookup}: pertence à role de migrations, com USAGE para a role de
   * runtime.
   */
  public static final String LOOKUP_SCHEMA = "fixture_lookup";

  /** Faz as vezes de {@code public}: as tabelas que a consulta lê e o histórico do Liquibase. */
  public static final String DATA_SCHEMA = "fixture_membership_lookup";

  public static final String FUNCTION = LOOKUP_SCHEMA + ".memberships_of_principal";

  public static final String SIGNATURE = FUNCTION + "(text, text)";

  /**
   * O que o exemplo aprova, na forma que as conferências do catálogo exigem. A declaração da
   * aplicação ({@link ApprovedLookupAccess#APPLICATION}) tem a própria lista, para {@code lookup} e
   * {@code public}.
   */
  public static final ApprovedLookupAccess APPROVED =
      new ApprovedLookupAccess(
          Map.of(SIGNATURE, "TABLE(tenant_id uuid, role text, tenant_status text)"),
          Map.of(
              "identities", Set.of("id", "issuer", "subject"),
              "tenants", Set.of("id", "status"),
              "memberships", Set.of("tenant_id", "identity_id", "role", "status")));

  /**
   * As tabelas do schema de dados do exemplo sem {@code tenant_id}, globais como no modelo real.
   */
  public static final Set<String> GLOBAL_TABLES = Set.of("identities", "tenants");

  private static final String CHANGELOG = "db/fixture/restricted-membership-lookup/changelog.yaml";

  private static final String ANALYTICS_ENABLED = "liquibase.analytics.enabled";

  private RestrictedMembershipLookupFixture() {}

  /** Cria os dois schemas (como faria a preparação do ambiente) e aplica o changelog do exemplo. */
  public static void apply() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(LOOKUP_SCHEMA);
    PostgresTestDatabase.shared().createFixtureSchema(DATA_SCHEMA);
    applyChangelog(CHANGELOG);
  }

  /**
   * Aplica um changelog do exemplo como a role de migrations.
   *
   * @throws SQLException com a falha do Liquibase dentro, para um teste poder conferir o SQLSTATE
   */
  public static void applyChangelog(String changelog) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      Database database =
          DatabaseFactory.getInstance()
              .findCorrectDatabaseImplementation(new JdbcConnection(connection));
      database.setLiquibaseSchemaName(DATA_SCHEMA);
      Scope.child(
          Map.of(
              Scope.Attr.resourceAccessor.name(),
              new ClassLoaderResourceAccessor(),
              // O job de migração também desliga isto (DatabaseMigrations): sem isso, o Liquibase
              // enviaria dados de uso ao fornecedor dele, uma chamada externa que teste nenhum pode
              // fazer.
              ANALYTICS_ENABLED,
              false),
          () ->
              new CommandScope(UpdateCommandStep.COMMAND_NAME)
                  .addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database)
                  .addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, changelog)
                  .execute());
    } catch (SQLException exception) {
      // Falhas de conexão já são exceções SQL; só as do Liquibase são embrulhadas.
      throw exception;
    } catch (Exception exception) {
      throw new SQLException(
          "Fixture changelog failed: " + changelog, rootSqlState(exception), exception);
    }
  }

  /** O SQLSTATE da exceção SQL mais funda na cadeia de causas, se houver alguma. */
  private static String rootSqlState(Throwable failure) {
    String state = null;
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        state = sql.getSQLState();
      }
    }
    return state;
  }
}
