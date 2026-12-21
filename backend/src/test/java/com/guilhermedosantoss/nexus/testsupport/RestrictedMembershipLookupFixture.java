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
 * The membership lookup of ADR-013, built in fixture schemas by Liquibase ({@code ISO-03}).
 *
 * <p>Why a fixture: the function reads {@code identities}, {@code tenants} and {@code memberships},
 * which arrive with {@code IAM-04}, {@code ORG-01} and {@code ORG-02}. Creating them in the
 * application schema now would anticipate those microtasks; creating the function without them is
 * impossible. The fixture reproduces the planned model and the exact recipe, so that everything the
 * application function will depend on (ownership transfer under Liquibase, privileges, the pinned
 * {@code search_path}, read-only access, revocation, isolation) is proven against real PostgreSQL
 * today, and the application function only has to repeat a recipe that is already tested.
 *
 * <p>How it runs: the changelogs under {@code db/fixture/restricted-membership-lookup} are applied
 * by Liquibase, connected as the migration role, with their own history tables in the data fixture
 * schema; the application's history is never touched. Applying is idempotent (Liquibase skips
 * applied changesets), so every test class may call {@link #apply()}.
 */
public final class RestrictedMembershipLookupFixture {

  /** Stands in for {@code lookup}: owned by the migration role, USAGE for the runtime role. */
  public static final String LOOKUP_SCHEMA = "fixture_lookup";

  /** Stands in for {@code public}: the tables the lookup reads, and the Liquibase history. */
  public static final String DATA_SCHEMA = "fixture_membership_lookup";

  public static final String FUNCTION = LOOKUP_SCHEMA + ".memberships_of_principal";

  public static final String SIGNATURE = FUNCTION + "(text, text)";

  /**
   * What the fixture approves, in the form the catalog checks require. The application declaration
   * ({@link ApprovedLookupAccess#APPLICATION}) will hold the same entries for {@code lookup} and
   * {@code public} once the real tables exist.
   */
  public static final ApprovedLookupAccess APPROVED =
      new ApprovedLookupAccess(
          Map.of(SIGNATURE, "TABLE(tenant_id uuid, role text, tenant_status text)"),
          Map.of(
              "identities", Set.of("id", "issuer", "subject"),
              "tenants", Set.of("id", "status"),
              "memberships", Set.of("tenant_id", "identity_id", "role", "status")));

  /** Tables of the data fixture without {@code tenant_id}, global like in the planned model. */
  public static final Set<String> GLOBAL_TABLES = Set.of("identities", "tenants");

  private static final String CHANGELOG = "db/fixture/restricted-membership-lookup/changelog.yaml";

  private static final String ANALYTICS_ENABLED = "liquibase.analytics.enabled";

  private RestrictedMembershipLookupFixture() {}

  /** Creates both schemas (as the provisioning would) and applies the fixture changelog. */
  public static void apply() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(LOOKUP_SCHEMA);
    PostgresTestDatabase.shared().createFixtureSchema(DATA_SCHEMA);
    applyChangelog(CHANGELOG);
  }

  /**
   * Applies one fixture changelog as the migration role.
   *
   * @throws SQLException wrapping the Liquibase failure, so a test can assert on the SQLSTATE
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
              // The application disables this too (spring.liquibase.analytics-enabled): Liquibase
              // would otherwise send usage data to its vendor, an external call no test may make.
              ANALYTICS_ENABLED,
              false),
          () ->
              new CommandScope(UpdateCommandStep.COMMAND_NAME)
                  .addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database)
                  .addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, changelog)
                  .execute());
    } catch (SQLException exception) {
      // Connection failures are already SQL exceptions; only Liquibase failures are wrapped.
      throw exception;
    } catch (Exception exception) {
      throw new SQLException(
          "Fixture changelog failed: " + changelog, rootSqlState(exception), exception);
    }
  }

  /** The SQLSTATE of the deepest SQL exception in the cause chain, if any. */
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
