package com.guilhermedosantoss.nexus.bootstrap.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Objects;
import liquibase.Scope;
import liquibase.command.CommandScope;
import liquibase.command.core.UpdateCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * Aplica o changelog do Liquibase com a role de migração, fora do processo da aplicação ({@code
 * GOV-36}: as migrações rodam num job à parte, antes de a aplicação subir).
 *
 * <p>Por que um processo à parte: a role de migração é dona de todos os objetos do schema e poderia
 * desligar o Row-Level Security ou os triggers de auditoria. Uma aplicação de longa duração com
 * essa credencial transformaria qualquer comprometimento dela num comprometimento do schema. Só
 * este job, de vida curta, a recebe; a aplicação recebe apenas a credencial de execução.
 *
 * <p>Concorrência e repetição: o job toma primeiro um advisory lock do PostgreSQL, no nível da
 * sessão e na própria conexão, então jobs iniciados ao mesmo tempo rodam um depois do outro, e os
 * seguintes não encontram nada a aplicar. A linha de trava do próprio Liquibase ({@code
 * databasechangeloglock}) não basta sozinha: num banco vazio, a tabela de trava ainda não existe, e
 * dois jobs disputariam a criação dela e a da tabela de histórico (observado no teste de
 * concorrência: "relation databasechangelog already exists"). O advisory lock existe antes de
 * qualquer tabela e é liberado quando o job termina, mesmo que ele morra, porque pertence à sessão.
 * Cada changeset roda em transação própria e é registrado em {@code databasechangelog} nessa mesma
 * transação: um que falha não deixa vestígio nem registro, a trava é liberada, e a execução
 * seguinte recomeça dele. Uma execução sem nada pendente não aplica nada. Changesets aplicados
 * nunca mudam (só se avança); um checksum diferente interrompe a execução.
 */
public final class DatabaseMigrations {

  /** O changelog da aplicação, lido do classpath. */
  public static final String CHANGELOG = "db/changelog/db.changelog-master.yaml";

  // Uma chave só para todo job de migração desta aplicação, no espaço de advisory locks do
  // PostgreSQL.
  static final long ADVISORY_LOCK_KEY = 0x4e45585553L;

  // Sem isto, o Liquibase enviaria dados de uso ao fabricante: uma chamada externa que ninguém
  // pediu.
  private static final String ANALYTICS_ENABLED = "liquibase.analytics.enabled";

  private DatabaseMigrations() {}

  /**
   * O que uma execução fez.
   *
   * @param applied changesets que esta execução aplicou
   * @param recorded changesets registrados no banco depois dela
   */
  public record Outcome(int applied, int recorded) {}

  /**
   * Aplica todo changeset pendente de {@code changelog} como {@code user}.
   *
   * @throws MigrationFailedException se algum changeset falhar; nada desse changeset permanece
   */
  public static Outcome apply(String url, String user, String password, String changelog) {
    Objects.requireNonNull(url, "url");
    Objects.requireNonNull(user, "user");
    Objects.requireNonNull(password, "password");
    Objects.requireNonNull(changelog, "changelog");
    try (Connection connection = DriverManager.getConnection(url, user, password)) {
      // Espera qualquer outro job de migração; fica retido até a conexão fechar.
      try (PreparedStatement lock = connection.prepareStatement("select pg_advisory_lock(?)")) {
        lock.setLong(1, ADVISORY_LOCK_KEY);
        lock.execute();
      }
      int before = recorded(connection);
      Database database =
          DatabaseFactory.getInstance()
              .findCorrectDatabaseImplementation(new JdbcConnection(connection));
      Scope.child(
          Map.of(
              Scope.Attr.resourceAccessor.name(),
              new ClassLoaderResourceAccessor(),
              ANALYTICS_ENABLED,
              false),
          () ->
              new CommandScope(UpdateCommandStep.COMMAND_NAME)
                  .addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database)
                  .addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, changelog)
                  .execute());
      int after = recorded(connection);
      return new Outcome(after - before, after);
    } catch (Exception failure) {
      throw new MigrationFailedException(failure);
    }
  }

  // Antes da primeira execução, a tabela de histórico ainda não existe: nada está registrado.
  private static int recorded(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select count(*) from pg_catalog.pg_class c"
                    + " join pg_catalog.pg_namespace n on n.oid = c.relnamespace"
                    + " where n.nspname = 'public' and c.relname = 'databasechangelog'")) {
      row.next();
      if (row.getInt(1) == 0) {
        return 0;
      }
    }
    try (Statement statement = connection.createStatement();
        ResultSet row = statement.executeQuery("select count(*) from public.databasechangelog")) {
      row.next();
      return row.getInt(1);
    }
  }

  /**
   * Uma execução de migração que não terminou. A mensagem nomeia a falha sem nenhuma credencial; a
   * causa guarda o erro do próprio banco, para quem opera.
   */
  public static final class MigrationFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    MigrationFailedException(Throwable cause) {
      super("The database migration did not complete: " + rootMessage(cause), cause);
    }

    private static String rootMessage(Throwable failure) {
      Throwable root = failure;
      while (root.getCause() != null && root.getCause() != root) {
        root = root.getCause();
      }
      return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
  }
}
