package com.guilhermedosantoss.nexus.bootstrap.migration;

import java.util.Map;
import java.util.function.Consumer;

/**
 * The migration job: a short-lived process that applies the changelog and exits, run before the
 * application starts (the {@code migrate} service of Compose; an init container or a release step
 * elsewhere). Exit status 0 when every changeset is applied, 1 otherwise, so the platform can keep
 * the application from starting after a failed migration.
 *
 * <p>Reads the same variables an operator sets for the database: {@code NEXUS_DB_URL}, {@code
 * NEXUS_DB_MIGRATOR_USERNAME} (default {@code nexus_migrator}) and {@code
 * NEXUS_DB_MIGRATOR_PASSWORD}. Prints one line per outcome and never the password.
 */
public final class DatabaseMigrationJob {

  private DatabaseMigrationJob() {}

  public static void main(String[] args) {
    System.exit(run(System.getenv(), System.out::println, System.err::println));
  }

  /**
   * Runs the job with {@code environment}; returns the exit status.
   *
   * @param out where the outcome is written
   * @param err where a failure is written
   */
  static int run(Map<String, String> environment, Consumer<String> out, Consumer<String> err) {
    String url = environment.get("NEXUS_DB_URL");
    String user = environment.getOrDefault("NEXUS_DB_MIGRATOR_USERNAME", "nexus_migrator");
    String password = environment.get("NEXUS_DB_MIGRATOR_PASSWORD");
    if (isBlank(url) || isBlank(user) || isBlank(password)) {
      err.accept(
          "migration job: NEXUS_DB_URL, NEXUS_DB_MIGRATOR_USERNAME and NEXUS_DB_MIGRATOR_PASSWORD"
              + " must be set");
      return 1;
    }
    try {
      DatabaseMigrations.Outcome outcome =
          DatabaseMigrations.apply(url, user, password, DatabaseMigrations.CHANGELOG);
      out.accept(
          "migration job: applied %d changeset(s); %d recorded"
              .formatted(outcome.applied(), outcome.recorded()));
      return 0;
    } catch (DatabaseMigrations.MigrationFailedException failure) {
      err.accept("migration job: " + failure.getMessage());
      return 1;
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
