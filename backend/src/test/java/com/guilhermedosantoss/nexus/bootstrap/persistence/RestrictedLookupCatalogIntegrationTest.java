package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_APPROVED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_PLAIN_SQL;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_SECURITY_DEFINER;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_STRICT;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_RESULT_NOT_APPROVED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_VOLATILE;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_POLICY_NOT_APPROVED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_READ_NOT_APPROVED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_ROLE_CAN_CREATE;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_SCHEMA_MISSING;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule.RELATION_IN_LOOKUP_SCHEMA;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Rule;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog.Violation;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The restricted lookup model of the migrated database, checked in the catalog ({@code ISO-03}).
 *
 * <p>The first test checks exactly what a deployment contains: the application starts (running
 * every changeset as the migration role) before it runs. Any later changeset that adds a function
 * to the lookup schema without declaring it, widens its result, leaves it executable by PUBLIC,
 * forgets the pinned search_path, or gives the lookup role a write, a whole table, an extra column,
 * an object or a CREATE fails the build here.
 *
 * <p>The other tests make the first one worth trusting: one deliberately broken object per rule,
 * next to compliant ones, and the check must report exactly the expected rules and nothing for the
 * compliant objects. Database-wide rules are proven inside a transaction that is rolled back, so
 * the shared database is never left in a broken state.
 */
@IntegrationTest
class RestrictedLookupCatalogIntegrationTest {

  private static final String LOOKUP = "fixture_lookup_violations";
  private static final String DATA = "fixture_lookup_violation_data";
  private static final String RESULT = "TABLE(value text)";
  private static final List<String> RUNTIME_ONLY = List.of("nexus_app");

  /** Every rule except the two that need a missing or foreign-owned schema, proven separately. */
  private static final Set<Rule> RULES_PROVEN_BY_THE_FIXTURE =
      EnumSet.complementOf(
          EnumSet.of(LOOKUP_SCHEMA_MISSING, LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE));

  @Test
  void theMigratedDatabaseConformsToTheRestrictedLookupModel() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection, "lookup", "public", ApprovedLookupAccess.APPLICATION))
          .isEmpty();
    }
  }

  @Test
  void theCheckReportsEveryKindOfViolationAndNothingForCompliantObjects() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(LOOKUP);
    PostgresTestDatabase.shared().createFixtureSchema(DATA);
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      createViolationFixtures(connection);

      Map<String, Set<Rule>> reported =
          grouped(
              RestrictedLookupCatalog.violations(connection, LOOKUP, DATA, fixtureDeclaration()));

      assertThat(reported)
          .containsExactlyInAnyOrderEntriesOf(
              Map.ofEntries(
                  Map.entry(LOOKUP, Set.of(LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED)),
                  Map.entry(DATA, Set.of(LOOKUP_ROLE_CAN_CREATE)),
                  Map.entry("planted_table", Set.of(RELATION_IN_LOOKUP_SCHEMA)),
                  // Owned by the lookup role without being approved: both rules apply.
                  Map.entry(
                      function("unapproved"),
                      Set.of(LOOKUP_FUNCTION_NOT_APPROVED, LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT)),
                  Map.entry(function("wider_result"), Set.of(LOOKUP_FUNCTION_RESULT_NOT_APPROVED)),
                  Map.entry(
                      function("owned_by_migrator"),
                      Set.of(LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE)),
                  Map.entry(
                      function("invoker_rights"), Set.of(LOOKUP_FUNCTION_NOT_SECURITY_DEFINER)),
                  Map.entry(
                      function("hijackable_path"), Set.of(LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED)),
                  Map.entry(
                      function("without_path"), Set.of(LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED)),
                  Map.entry(function("procedural"), Set.of(LOOKUP_FUNCTION_NOT_PLAIN_SQL)),
                  Map.entry(function("volatile_lookup"), Set.of(LOOKUP_FUNCTION_VOLATILE)),
                  Map.entry(function("not_strict"), Set.of(LOOKUP_FUNCTION_NOT_STRICT)),
                  Map.entry(
                      function("executable_by_public"),
                      Set.of(LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED)),
                  Map.entry(function("not_granted"), Set.of(LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED)),
                  Map.entry("read_whole_table", Set.of(LOOKUP_READ_NOT_APPROVED)),
                  Map.entry("read_undeclared_column", Set.of(LOOKUP_READ_NOT_APPROVED)),
                  Map.entry("write_granted", Set.of(LOOKUP_READ_NOT_APPROVED)),
                  Map.entry("policy_for_all", Set.of(LOOKUP_POLICY_NOT_APPROVED)),
                  Map.entry("policy_on_undeclared_table", Set.of(LOOKUP_POLICY_NOT_APPROVED)),
                  Map.entry("policy_shared_with_runtime", Set.of(LOOKUP_POLICY_NOT_APPROVED)),
                  Map.entry(
                      DATA + ".owned_by_lookup", Set.of(LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT))));

      Set<Rule> proven = EnumSet.noneOf(Rule.class);
      reported.values().forEach(proven::addAll);
      assertThat(proven).as("every rule has a fixture").isEqualTo(RULES_PROVEN_BY_THE_FIXTURE);
    }
  }

  /** A deployment whose provisioning predates the lookup schema is reported, not ignored. */
  @Test
  void aMissingLookupSchemaIsReported() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection, "fixture_lookup_absent", "public", ApprovedLookupAccess.APPLICATION))
          .containsExactly(new Violation("fixture_lookup_absent", LOOKUP_SCHEMA_MISSING, ""));
    }
  }

  /**
   * Database-wide state, broken inside a transaction that is rolled back: a lookup schema owned by
   * another role, and TEMPORARY granted to the lookup role on the database.
   */
  @Test
  void databaseWideViolationsAreReportedAndNeverLeftBehind() throws SQLException {
    String foreign = "fixture_lookup_foreign_owner";
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      superuser.setAutoCommit(false);
      statement.execute("create schema " + foreign);
      statement.execute(
          "do $$ begin execute format('grant temporary on database %I to nexus_lookup',"
              + " current_database()); end $$");

      List<Violation> violations =
          RestrictedLookupCatalog.violations(
              superuser, foreign, "public", ApprovedLookupAccess.APPLICATION);

      assertThat(violations)
          .containsExactlyInAnyOrder(
              new Violation(foreign, LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE, "postgres"),
              new Violation(RestrictedLookupCatalog.DATABASE, LOOKUP_ROLE_CAN_CREATE, "TEMPORARY"));
      superuser.rollback();
    }
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection, "lookup", "public", ApprovedLookupAccess.APPLICATION))
          .as("nothing left behind")
          .isEmpty();
    }
  }

  private static ApprovedLookupAccess fixtureDeclaration() {
    Map<String, String> functions = new HashMap<>();
    for (String name :
        List.of(
            "compliant",
            "wider_result",
            "owned_by_migrator",
            "invoker_rights",
            "hijackable_path",
            "without_path",
            "procedural",
            "volatile_lookup",
            "not_strict",
            "executable_by_public",
            "not_granted")) {
      functions.put(function(name), RESULT);
    }
    return new ApprovedLookupAccess(
        functions,
        Map.of(
            "approved_read", Set.of("id", "status"),
            "read_undeclared_column", Set.of("id"),
            "write_granted", Set.of("id"),
            "policy_for_all", Set.of("id"),
            "policy_shared_with_runtime", Set.of("id")));
  }

  /**
   * Every function is compliant except for the one property its name states; most are handed over
   * to the lookup role with the transient CREATE of ADR-013.
   */
  private static void createViolationFixtures(Connection connection) throws SQLException {
    List<String> statements = new ArrayList<>();
    statements.add("set search_path = " + LOOKUP + ", " + DATA);

    String compliantClauses =
        "language sql stable strict security definer set search_path = pg_catalog, pg_temp";
    statements.addAll(
        lookup("compliant", RESULT, compliantClauses, "select p_value", RUNTIME_ONLY, true));
    statements.addAll(
        lookup("unapproved", RESULT, compliantClauses, "select p_value", RUNTIME_ONLY, true));
    statements.addAll(
        lookup(
            "wider_result",
            "TABLE(value text, extra text)",
            compliantClauses,
            "select p_value, p_value",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "owned_by_migrator", RESULT, compliantClauses, "select p_value", RUNTIME_ONLY, false));
    statements.addAll(
        lookup(
            "invoker_rights",
            RESULT,
            "language sql stable strict set search_path = pg_catalog, pg_temp",
            "select p_value",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "hijackable_path",
            RESULT,
            "language sql stable strict security definer set search_path = pg_catalog, public",
            "select p_value",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "without_path",
            RESULT,
            "language sql stable strict security definer",
            "select p_value",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "procedural",
            RESULT,
            "language plpgsql stable strict security definer"
                + " set search_path = pg_catalog, pg_temp",
            "begin return query select p_value; end",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "volatile_lookup",
            RESULT,
            "language sql volatile strict security definer set search_path = pg_catalog, pg_temp",
            "select p_value",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "not_strict",
            RESULT,
            "language sql stable security definer set search_path = pg_catalog, pg_temp",
            "select p_value",
            RUNTIME_ONLY,
            true));
    statements.addAll(
        lookup(
            "executable_by_public",
            RESULT,
            compliantClauses,
            "select p_value",
            List.of("nexus_app", "public"),
            true));
    statements.addAll(
        lookup("not_granted", RESULT, compliantClauses, "select p_value", List.of(), true));
    statements.add("create table " + LOOKUP + ".planted_table (id int)");
    statements.add("grant usage on schema " + LOOKUP + " to nexus_lookup");

    // Data schema: one table per read rule, next to a compliant declared read.
    for (String table :
        List.of(
            "approved_read",
            "read_whole_table",
            "read_undeclared_column",
            "write_granted",
            "policy_for_all",
            "policy_on_undeclared_table",
            "policy_shared_with_runtime",
            "owned_by_lookup")) {
      statements.add(
          "create table %s.%s (id uuid primary key, status text, secret text)"
              .formatted(DATA, table));
      statements.add("alter table %s.%s enable row level security".formatted(DATA, table));
      statements.add("alter table %s.%s force row level security".formatted(DATA, table));
    }
    statements.add("grant select (id, status) on approved_read to nexus_lookup");
    statements.add(readPolicy("approved_read", "for select to nexus_lookup"));
    statements.add("grant select on read_whole_table to nexus_lookup");
    statements.add("grant select (id, secret) on read_undeclared_column to nexus_lookup");
    statements.add("grant select (id), update (id) on write_granted to nexus_lookup");
    statements.add("grant select (id) on policy_for_all to nexus_lookup");
    statements.add(readPolicy("policy_for_all", "for all to nexus_lookup"));
    statements.add(readPolicy("policy_on_undeclared_table", "for select to nexus_lookup"));
    statements.add("grant select (id) on policy_shared_with_runtime to nexus_lookup");
    statements.add(
        readPolicy("policy_shared_with_runtime", "for select to nexus_lookup, nexus_app"));
    statements.add("grant create on schema " + DATA + " to nexus_lookup");
    statements.add("alter table owned_by_lookup owner to nexus_lookup");

    try (Statement statement = connection.createStatement()) {
      for (String sql : statements) {
        statement.execute(sql);
      }
    }
  }

  /**
   * The ADR-013 recipe for one function, with switches for the two steps a broken changeset could
   * get wrong: whom EXECUTE is granted to, and whether the function is handed over.
   */
  private static List<String> lookup(
      String name,
      String result,
      String clauses,
      String body,
      List<String> executeGrantees,
      boolean transfer) {
    String signature = function(name);
    String returns = result.replaceFirst("^TABLE", "table");
    List<String> statements = new ArrayList<>();
    statements.add(
        "create function %s.%s(p_value text) returns %s %s as $$ %s $$"
            .formatted(LOOKUP, name, returns, clauses, body));
    statements.add("revoke all on function %s from public".formatted(signature));
    // Granted while the migration role still owns the function, as the recipe requires.
    for (String grantee : executeGrantees) {
      statements.add("grant execute on function %s to %s".formatted(signature, grantee));
    }
    if (transfer) {
      statements.add("grant create on schema %s to nexus_lookup".formatted(LOOKUP));
      statements.add("alter function %s owner to nexus_lookup".formatted(signature));
      statements.add("revoke create on schema %s from nexus_lookup".formatted(LOOKUP));
    }
    return statements;
  }

  private static String readPolicy(String table, String clause) {
    return "create policy %s_lookup_read on %s %s using (true)".formatted(table, table, clause);
  }

  private static String function(String name) {
    return LOOKUP + "." + name + "(text)";
  }

  private static Map<String, Set<Rule>> grouped(List<Violation> violations) {
    return violations.stream()
        .collect(groupingBy(Violation::subject, mapping(Violation::rule, toSet())));
  }
}
