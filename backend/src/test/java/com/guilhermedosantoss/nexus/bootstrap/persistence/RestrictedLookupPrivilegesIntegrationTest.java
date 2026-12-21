package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.DATA_SCHEMA;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.LOOKUP_SCHEMA;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog;
import com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Who may do what with a restricted lookup function, and how such a function is created and changed
 * ({@code ISO-03}, ADR-013 alternative A2).
 *
 * <p>The privilege model under test: the runtime role {@code nexus_app} may execute the approved
 * lookup and nothing else around it (it cannot alter, replace, drop or take over the function, nor
 * assume the role that owns it); the lookup role {@code nexus_lookup} owns the function, cannot log
 * in and can be assumed by the migration role only; the migration role owns the schema, creates the
 * function and hands it over inside one transaction, and cannot pass the lookup role on.
 *
 * <p>How the function is created and changed is proven through Liquibase itself, as a real
 * migration would run it: the transfer inside one changeset, a changeset interrupted half-way that
 * must leave nothing behind, and the replacement of a published function.
 *
 * <p>Every negative assertion checks SQLSTATE 42501 (insufficient privilege) or the specific error
 * PostgreSQL raises, never "some error", and sits next to a positive control.
 */
@IntegrationTest
class RestrictedLookupPrivilegesIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String DIVISION_BY_ZERO = "22012";

  /** A lookup schema of its own for the evolution proof, created like the others. */
  private static final String EVOLUTION_SCHEMA = "fixture_lookup_evolution";

  private static final String EVOLUTION_PROBE = EVOLUTION_SCHEMA + ".version_probe(text)";

  @BeforeAll
  static void applyFixture() throws SQLException {
    RestrictedMembershipLookupFixture.apply();
  }

  /**
   * The model in the catalog: owner, SECURITY DEFINER, pinned search_path, plain stable strict SQL,
   * EXECUTE for the runtime role alone, column reads through read-only policies. The second
   * assertion shows that the tenant isolation check of {@code ISO-02} still holds on the tables the
   * lookup reads, and that it accepts the lookup's reads only because they are declared.
   */
  @Test
  void theLookupCreatedByLiquibaseMatchesTheApprovedModelExactly() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection,
                  LOOKUP_SCHEMA,
                  DATA_SCHEMA,
                  RestrictedMembershipLookupFixture.APPROVED))
          .isEmpty();
      assertThat(
              TenantIsolationCatalog.violations(
                  connection,
                  DATA_SCHEMA,
                  RestrictedMembershipLookupFixture.GLOBAL_TABLES,
                  RestrictedMembershipLookupFixture.APPROVED))
          .isEmpty();

      // Without the declaration the same catalog is a violation: acceptance comes from the
      // reviewed declaration, not from a blind spot of the checks.
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection, LOOKUP_SCHEMA, DATA_SCHEMA, ApprovedLookupAccess.NONE))
          .extracting(RestrictedLookupCatalog.Violation::rule)
          .contains(
              RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_READ_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_POLICY_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT);
      assertThat(
              TenantIsolationCatalog.violations(
                  connection, DATA_SCHEMA, RestrictedMembershipLookupFixture.GLOBAL_TABLES))
          .extracting(TenantIsolationCatalog.Violation::rule)
          .contains(
              TenantIsolationCatalog.Rule.POLICY_FOR_UNEXPECTED_ROLE,
              TenantIsolationCatalog.Rule.PRIVILEGE_FOR_UNEXPECTED_ROLE);
    }
  }

  /** The search_path the function runs with is exactly the contract, as PostgreSQL stores it. */
  @Test
  void theFunctionRunsWithThePinnedSearchPath() throws SQLException {
    assertThat(
            single(
                migrationRole(),
                "select array_to_string(proconfig, ';') from pg_proc where oid = '"
                    + SIGNATURE
                    + "'::regprocedure"))
        .isEqualTo(RestrictedLookupCatalog.PINNED_SEARCH_PATH);
  }

  /** The runtime role executes the approved function; another function in the schema, not. */
  @Test
  void theRuntimeRoleExecutesOnlyTheApprovedLookup() throws SQLException {
    String unapproved = LOOKUP_SCHEMA + ".unapproved_probe()";
    try (Connection migrator = migrationRole();
        Statement statement = migrator.createStatement()) {
      statement.execute(
          "create or replace function "
              + unapproved
              + " returns int language sql stable as 'select 1'");
    }
    try {
      try (Connection runtime = runtimeRole()) {
        assertThat(
                single(
                    runtime,
                    "select count(*) from "
                        + RestrictedMembershipLookupFixture.FUNCTION
                        + "('issuer', 'subject')"))
            .as("positive control")
            .isEqualTo("0");
        assertThat(sqlState(runtime, "select " + unapproved)).isEqualTo(INSUFFICIENT_PRIVILEGE);
      }
    } finally {
      try (Connection migrator = migrationRole();
          Statement statement = migrator.createStatement()) {
        statement.execute("drop function " + unapproved);
      }
    }
  }

  /** Not even the role that created it: once handed over, EXECUTE exists for nexus_app only. */
  @Test
  void theMigrationRoleCannotExecuteTheLookupItHandedOver() throws SQLException {
    try (Connection migrator = migrationRole()) {
      assertThat(
              sqlState(
                  migrator,
                  "select * from " + RestrictedMembershipLookupFixture.FUNCTION + "('i', 's')"))
          .isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /** The runtime role cannot change, replace, drop or take over the function, nor add another. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "alter function " + SIGNATURE + " set search_path = public",
        "alter function " + SIGNATURE + " security invoker",
        "alter function " + SIGNATURE + " owner to nexus_app",
        "drop function " + SIGNATURE,
        "create or replace function "
            + RestrictedMembershipLookupFixture.FUNCTION
            + "(p_issuer text, p_subject text)"
            + " returns table (tenant_id uuid, role text, tenant_status text)"
            + " language sql stable as 'select null::uuid, null, null'",
        "create function "
            + LOOKUP_SCHEMA
            + ".added_by_runtime() returns int"
            + " language sql as 'select 1'"
      })
  void theRuntimeRoleCannotAlterTheLookup(String statement) throws SQLException {
    try (Connection runtime = runtimeRole()) {
      assertThat(sqlState(runtime, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * GRANT and REVOKE by a role that holds EXECUTE without the grant option do not fail in
   * PostgreSQL: they raise a warning (01007 "no privileges were granted", 01006 "no privileges
   * could be revoked") and change nothing. The guarantee is therefore asserted on the result, the
   * function's ACL, and not on an error.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "grant execute on function " + SIGNATURE + " to public | 01007",
        "revoke execute on function " + SIGNATURE + " from nexus_app | 01006"
      })
  void privilegeChangesByTheRuntimeRoleHaveNoEffect(String statement, String warning)
      throws SQLException {
    try (Connection runtime = runtimeRole();
        Statement session = runtime.createStatement()) {
      session.execute(statement);
      assertThat((Throwable) session.getWarnings()).isNotNull();
      assertThat(session.getWarnings().getSQLState()).isEqualTo(warning);
    }
    try (Connection migrator = migrationRole()) {
      assertThat(
              rows(
                  migrator,
                  "select (case when a.grantee = 0 then 'public' else pg_get_userbyid(a.grantee)"
                      + " end) || ' ' || a.privilege_type"
                      + " from pg_proc p, aclexplode(p.proacl) a"
                      + " where p.oid = '"
                      + SIGNATURE
                      + "'::regprocedure and a.grantee <> p.proowner"))
          .containsExactly("nexus_app EXECUTE");
    }
  }

  /** The runtime role cannot become the lookup role or the migration role. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "set role nexus_lookup",
        "set role nexus_migrator",
        "set session authorization nexus_lookup"
      })
  void theRuntimeRoleCannotAssumeAPrivilegedRole(String statement) throws SQLException {
    try (Connection runtime = runtimeRole()) {
      assertThat(sqlState(runtime, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * Only the migration role may assume the lookup role: with SET, without INHERIT (it does not
   * carry the lookup role's reads implicitly) and without ADMIN (it cannot pass the role on). The
   * lookup role itself belongs to no role.
   */
  @Test
  void onlyTheMigrationRoleMayAssumeTheLookupRoleAndItCannotPassItOn() throws SQLException {
    try (Connection migrator = migrationRole()) {
      assertThat(
              rows(
                  migrator,
                  """
                  select pg_get_userbyid(member) || ' set=' || set_option
                         || ' inherit=' || inherit_option || ' admin=' || admin_option
                    from pg_auth_members
                   where roleid = to_regrole('nexus_lookup')
                  """))
          .containsExactly("nexus_migrator set=true inherit=false admin=false");
      assertThat(
              rows(
                  migrator,
                  "select roleid::regrole::text from pg_auth_members"
                      + " where member = to_regrole('nexus_lookup')"))
          .isEmpty();
      assertThat(sqlState(migrator, "grant nexus_lookup to nexus_app"))
          .isEqualTo(INSUFFICIENT_PRIVILEGE);

      // INHERIT FALSE: without SET ROLE the migration role does not carry the lookup role's
      // privileges, not even EXECUTE on the function the lookup role owns.
      assertThat(
              single(
                  migrator,
                  "select has_function_privilege('nexus_migrator', '"
                      + SIGNATURE
                      + "', 'EXECUTE')"))
          .isEqualTo("f");
    }
  }

  /** The lookup role reads the declared columns only, writes nothing and changes nothing. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "select slug from " + DATA_SCHEMA + ".tenants",
        "update " + DATA_SCHEMA + ".memberships set role = 'OWNER'",
        "delete from " + DATA_SCHEMA + ".memberships",
        "insert into "
            + DATA_SCHEMA
            + ".identities (id, issuer, subject)"
            + " values (gen_random_uuid(), 'i', 's')",
        "alter table " + DATA_SCHEMA + ".memberships no force row level security",
        "drop policy memberships_tenant_isolation on " + DATA_SCHEMA + ".memberships",
        "create table " + LOOKUP_SCHEMA + ".planted (id int)",
        "create temporary table planted (id int)"
      })
  void theLookupRoleCannotWriteOrChangeAnything(String statement) throws SQLException {
    try (Connection migrator = migrationRole();
        Statement session = migrator.createStatement()) {
      migrator.setAutoCommit(false);
      session.execute("set local role nexus_lookup");
      assertThat(single(migrator, "select count(*) >= 0 from " + DATA_SCHEMA + ".identities"))
          .as("positive control: the declared read works")
          .isEqualTo("t");
      assertThat(sqlState(migrator, statement)).isEqualTo(INSUFFICIENT_PRIVILEGE);
      migrator.rollback();
    }
  }

  /**
   * A published function is never edited in place: CREATE OR REPLACE by the migration role fails
   * with "must be owner". The supported change is DROP + CREATE + grant + transfer in one
   * changeset; after it the new body answers and the function again matches the approved model.
   *
   * <p>The proof uses a function and a schema of its own: replacing the membership lookup here
   * would make every other test of the fixture exercise the replacement instead of the recipe.
   */
  @Test
  void aPublishedLookupChangesOnlyByRepeatingTheWholeRecipe() throws SQLException {
    try (Connection migrator = migrationRole()) {
      assertThat(
              sqlState(
                  migrator,
                  "create or replace function "
                      + RestrictedMembershipLookupFixture.FUNCTION
                      + "(p_issuer text, p_subject text)"
                      + " returns table (tenant_id uuid, role text, tenant_status text)"
                      + " language sql stable strict security definer"
                      + " set search_path = pg_catalog, pg_temp"
                      + " as 'select null::uuid, null, null where false'"))
          .isEqualTo(INSUFFICIENT_PRIVILEGE);
    }

    PostgresTestDatabase.shared().createFixtureSchema(EVOLUTION_SCHEMA);
    RestrictedMembershipLookupFixture.applyChangelog(
        "db/fixture/restricted-membership-lookup/evolution-changelog.yaml");
    String published = evolutionProbeOid();
    assertThat(evolutionProbeVersion()).isEqualTo("published");
    try (Connection migrator = migrationRole()) {
      assertThat(
              sqlState(
                  migrator,
                  "create or replace function "
                      + EVOLUTION_PROBE
                      + " returns table (version text) language sql stable strict security definer"
                      + " set search_path = pg_catalog, pg_temp as 'select ''edited''::text'"))
          .as("the migration role cannot edit the published function in place")
          .isEqualTo(INSUFFICIENT_PRIVILEGE);
    }

    RestrictedMembershipLookupFixture.applyChangelog(
        "db/fixture/restricted-membership-lookup/evolution-replacement-changelog.yaml");

    assertThat(evolutionProbeOid())
        .as("a new function replaced the old one")
        .isNotEqualTo(published);
    assertThat(evolutionProbeVersion()).isEqualTo("replaced");
    try (Connection connection = migrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  connection,
                  EVOLUTION_SCHEMA,
                  DATA_SCHEMA,
                  new ApprovedLookupAccess(
                      Map.of(EVOLUTION_PROBE, "TABLE(version text)"),
                      RestrictedMembershipLookupFixture.APPROVED.readableColumns())))
          .isEmpty();
    }
  }

  private static String evolutionProbeOid() throws SQLException {
    try (Connection migrator = migrationRole()) {
      return single(migrator, "select '" + EVOLUTION_PROBE + "'::regprocedure::oid::text");
    }
  }

  /** Called as the runtime role: the replacement kept EXECUTE for it, and only for it. */
  private static String evolutionProbeVersion() throws SQLException {
    try (Connection runtime = runtimeRole()) {
      return single(runtime, "select version from " + EVOLUTION_SCHEMA + ".version_probe('x')");
    }
  }

  /**
   * Liquibase runs a formatted SQL changeset in one transaction: a failure between the transient
   * grant and its revoke leaves no function, no CREATE for the lookup role and no history row.
   */
  @Test
  void aTransferInterruptedByAFailureLeavesNothingBehind() throws SQLException {
    SQLException failure =
        catchThrowableOfType(
            SQLException.class,
            () ->
                RestrictedMembershipLookupFixture.applyChangelog(
                    "db/fixture/restricted-membership-lookup/interrupted-transfer-changelog.yaml"));

    assertThat((Throwable) failure).isNotNull();
    assertThat(failure.getSQLState()).isEqualTo(DIVISION_BY_ZERO);
    try (Connection migrator = migrationRole()) {
      assertThat(
              single(
                  migrator,
                  "select to_regprocedure('"
                      + LOOKUP_SCHEMA
                      + ".interrupted_lookup(text)') is null"))
          .isEqualTo("t");
      assertThat(
              single(
                  migrator,
                  "select has_schema_privilege('nexus_lookup', '" + LOOKUP_SCHEMA + "', 'CREATE')"))
          .isEqualTo("f");
      assertThat(
              single(
                  migrator,
                  "select count(*) from "
                      + DATA_SCHEMA
                      + ".databasechangelog where id = 'interrupted-lookup-transfer'"))
          .isEqualTo("0");
      assertThat(
              RestrictedLookupCatalog.violations(
                  migrator, LOOKUP_SCHEMA, DATA_SCHEMA, RestrictedMembershipLookupFixture.APPROVED))
          .isEmpty();
    }
  }

  /**
   * STABLE is not what keeps a lookup read-only. PostgreSQL rejects an INSERT, UPDATE or DELETE
   * written directly in a non-volatile SQL function, but a STABLE function may still call a
   * volatile function that writes, or {@code set_config}. The positive control shows exactly that:
   * called by the superuser, a STABLE function writes through a volatile one. What stops a lookup
   * is the lookup role's privileges: it owns the function, holds no EXECUTE on the writer and no
   * INSERT on the table, so the same call made by the runtime role fails with 42501 and writes
   * nothing.
   */
  @Test
  void privilegesNotVolatilityKeepALookupFromWriting() throws SQLException {
    String schema = "fixture_lookup_volatility";
    PostgresTestDatabase.shared().createFixtureSchema(schema);
    try (Connection migrator = migrationRole();
        Statement statement = migrator.createStatement()) {
      for (String sql :
          List.of(
              "create table if not exists %s.written (id int)",
              "create or replace function %s.volatile_writer() returns int language sql volatile"
                  + " as 'insert into %s.written values (1) returning 1'",
              "create or replace function %s.stable_reader(p text) returns int language sql stable"
                  + " strict security definer set search_path = pg_catalog, pg_temp"
                  + " as 'select %s.volatile_writer()'",
              "revoke all on function %s.stable_reader(text) from public",
              "grant execute on function %s.stable_reader(text) to nexus_app",
              "grant usage on schema %s to nexus_lookup",
              "grant create on schema %s to nexus_lookup",
              "alter function %s.stable_reader(text) owner to nexus_lookup",
              "revoke create on schema %s from nexus_lookup")) {
        statement.execute(sql.replace("%s", schema));
      }
    }
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      assertThat(single(superuser, "select " + schema + ".volatile_writer()"))
          .as("positive control: the writer writes")
          .isEqualTo("1");
      assertThat(single(superuser, "select count(*) from " + schema + ".written")).isEqualTo("1");
    }

    try (Connection runtime = runtimeRole();
        Statement statement = runtime.createStatement()) {
      SQLException refused =
          catchThrowableOfType(
              SQLException.class,
              () -> statement.execute("select " + schema + ".stable_reader('x')"));
      assertThat((Throwable) refused).isNotNull();
      assertThat(refused.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE);
      // The refusal is the lookup role's missing EXECUTE on the writer, not anything about the
      // runtime role, which may call the lookup itself.
      assertThat(refused.getMessage()).contains("permission denied for function volatile_writer");
    }
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      assertThat(single(superuser, "select count(*) from " + schema + ".written"))
          .as("nothing written through the lookup")
          .isEqualTo("1");
    }
  }

  /** The lookup role exists for ownership only: it can never open a session. */
  @Test
  void theLookupRoleCannotLogInEvenWithThePasswordOfAnotherRole() {
    SQLException refused =
        catchThrowableOfType(
            SQLException.class,
            () ->
                DriverManager.getConnection(
                        PostgresTestDatabase.shared().jdbcUrl(),
                        PostgresTestDatabase.LOOKUP_ROLE,
                        PostgresTestDatabase.shared().runtimePassword())
                    .close());
    assertThat((Throwable) refused).isNotNull();
    assertThat(refused.getSQLState()).isIn("28000", "28P01");
  }

  private static Connection migrationRole() throws SQLException {
    return PostgresTestDatabase.shared().connectAsMigrationRole();
  }

  private static Connection runtimeRole() throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(),
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.shared().runtimePassword());
  }

  /** Statements are constants of this class; nothing comes from input. */
  private static String single(Connection connection, String sql) throws SQLException {
    List<String> values = rows(connection, sql);
    assertThat(values).hasSize(1);
    return values.get(0);
  }

  private static List<String> rows(Connection connection, String sql) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(sql)) {
      while (result.next()) {
        values.add(result.getString(1));
      }
    }
    return values;
  }

  /**
   * Runs the statement inside a savepoint when the connection is in a transaction, so a test can
   * keep using the transaction after an expected failure.
   */
  private static String sqlState(Connection connection, String sql) throws SQLException {
    boolean inTransaction = !connection.getAutoCommit();
    java.sql.Savepoint savepoint = inTransaction ? connection.setSavepoint() : null;
    try (Statement statement = connection.createStatement()) {
      statement.execute(sql);
      return "00000";
    } catch (SQLException failure) {
      if (savepoint != null) {
        connection.rollback(savepoint);
      }
      return failure.getSQLState();
    }
  }
}
