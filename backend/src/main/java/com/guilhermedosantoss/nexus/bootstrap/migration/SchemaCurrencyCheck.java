package com.guilhermedosantoss.nexus.bootstrap.migration;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import liquibase.Scope;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import liquibase.resource.ResourceAccessor;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Refuses to start the application on a database schema older than its code ({@code GOV-36}).
 *
 * <p>Migrations run in a separate job before the application. If that job failed, was skipped or
 * applied an older changelog, the application would otherwise serve on a schema it was not written
 * for. At startup, before the context is ready and before any request, this check reads the
 * changeset identifiers of the changelog packaged with the application and asks the database,
 * through {@code lookup.missing_changesets}, which of them are not applied. Any answer stops the
 * startup with the count and the first identifiers; the database is never changed from here.
 *
 * <p>The runtime role cannot read the migration history itself; the lookup function returns only
 * identifiers the application already holds. A schema ahead of the code (a newer changeset applied)
 * is not refused: forward-only migrations are written so that the previous release keeps working
 * during a rollout.
 */
@Component
final class SchemaCurrencyCheck implements InitializingBean {

  private static final int SHOWN = 5;

  private final JdbcClient jdbc;

  SchemaCurrencyCheck(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void afterPropertiesSet() {
    List<String> missing = missing(expectedChangesets());
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          "The database schema is behind the application: %d changeset(s) not applied, for example %s. Run the migration job first."
              .formatted(missing.size(), missing.subList(0, Math.min(SHOWN, missing.size()))));
    }
  }

  /** Which of {@code expected} ({@code id::author}) are not applied. */
  List<String> missing(List<String> expected) {
    return jdbc.sql("select * from lookup.missing_changesets(?::text[])")
        .param(expected.toArray(String[]::new))
        .query(String.class)
        .list();
  }

  /** The identifiers of every changeset of the packaged changelog, as {@code id::author}. */
  static List<String> expectedChangesets() {
    ResourceAccessor resources = new ClassLoaderResourceAccessor();
    try {
      return Scope.child(
          Map.of(Scope.Attr.resourceAccessor.name(), (Object) resources),
          () -> {
            DatabaseChangeLog changelog =
                ChangeLogParserFactory.getInstance()
                    .getParser(DatabaseMigrations.CHANGELOG, resources)
                    .parse(DatabaseMigrations.CHANGELOG, new ChangeLogParameters(), resources);
            return changelog.getChangeSets().stream().map(SchemaCurrencyCheck::key).toList();
          });
    } catch (Exception failure) {
      throw new IllegalStateException("The packaged changelog cannot be read", failure);
    }
  }

  private static String key(ChangeSet changeSet) {
    return changeSet.getId() + "::" + changeSet.getAuthor();
  }
}
