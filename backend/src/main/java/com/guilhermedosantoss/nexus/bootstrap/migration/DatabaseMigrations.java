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
 * Applies the Liquibase changelog with the migration role, outside the application process ({@code
 * GOV-36}: migrations run as a separate job, before the application starts).
 *
 * <p>Why a separate process: the migration role owns every schema object and could lift Row-Level
 * Security or disable the audit triggers. A long-running application holding that credential would
 * turn any compromise of the application into a compromise of the schema. Only this short-lived job
 * receives it; the application receives the runtime credential alone.
 *
 * <p>Concurrency and re-execution: the job first takes a session-level PostgreSQL advisory lock on
 * its own connection, so jobs started at the same time run one after another and the later ones
 * find nothing left to apply. Liquibase's own lock row ({@code databasechangeloglock}) is not
 * enough on its own: on an empty database the lock table does not exist yet, and two jobs would
 * race to create it and the history table (observed in the concurrency test: "relation
 * databasechangelog already exists"). The advisory lock exists before any table and is released
 * when the job ends, even if it dies, because it belongs to the session. Each changeset runs in its
 * own transaction and is recorded in {@code databasechangelog} in that transaction: a failed
 * changeset leaves no trace and no record, the lock is released, and the next run starts again from
 * it. A run with nothing pending applies nothing. Applied changesets are never changed
 * (forward-only); a checksum mismatch stops the run.
 */
public final class DatabaseMigrations {

  /** The changelog of the application, read from the classpath. */
  public static final String CHANGELOG = "db/changelog/db.changelog-master.yaml";

  // One key for every migration job of this application, in PostgreSQL's advisory lock space.
  static final long ADVISORY_LOCK_KEY = 0x4e45585553L;

  // Liquibase would otherwise send usage analytics to its vendor: an external call nobody asked
  // for.
  private static final String ANALYTICS_ENABLED = "liquibase.analytics.enabled";

  private DatabaseMigrations() {}

  /**
   * What one run did.
   *
   * @param applied changesets this run applied
   * @param recorded changesets recorded in the database after the run
   */
  public record Outcome(int applied, int recorded) {}

  /**
   * Applies every pending changeset of {@code changelog} as {@code user}.
   *
   * @throws MigrationFailedException if any changeset fails; nothing of that changeset remains
   */
  public static Outcome apply(String url, String user, String password, String changelog) {
    Objects.requireNonNull(url, "url");
    Objects.requireNonNull(user, "user");
    Objects.requireNonNull(password, "password");
    Objects.requireNonNull(changelog, "changelog");
    try (Connection connection = DriverManager.getConnection(url, user, password)) {
      // Waits for any other migration job; held until the connection closes.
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

  // Before the first run the history table does not exist yet: nothing is recorded.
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
   * A migration run that did not complete. The message names the failure without any credential;
   * the cause keeps the database's own error for the operator.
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
