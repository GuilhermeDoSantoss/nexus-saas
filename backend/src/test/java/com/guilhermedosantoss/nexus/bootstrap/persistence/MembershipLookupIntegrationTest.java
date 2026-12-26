package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedLookupCatalog;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import com.guilhermedosantoss.nexus.testsupport.TenantRootDeclaration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The production membership lookup, {@code lookup.memberships_of_principal}, on the real tables
 * ({@code ORG-06}, completes {@code ISO-03}).
 *
 * <p>Setting, all synthetic: organizations A and B active, C suspended.
 *
 * <ul>
 *   <li>Person 1: OWNER of A, MEMBER of B.
 *   <li>Person 2: ADMIN of A, MANAGER of C (suspended organization); nothing in B.
 *   <li>Person 3: VIEWER of B; revoked membership in C.
 *   <li>Person 4: registered, no membership at all.
 * </ul>
 *
 * <p>The rows are prepared by the superuser (setup, not under test). Every call to the function is
 * made as the runtime role, {@code nexus_app}, the only role allowed to execute it. What it proves:
 * each person discovers exactly their active memberships, with role and organization status and
 * nothing else; revoked and missing memberships grant nothing; an unknown principal learns nothing;
 * a suspended organization is reported as such, for the tenant resolver to refuse ({@code ISO-06},
 * GOV-15); and the runtime role still cannot read the tables directly.
 */
@IntegrationTest
class MembershipLookupIntegrationTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  private static final String CALL = "select * from lookup.memberships_of_principal(?, ?)";

  private static UUID organizationA;
  private static UUID organizationB;
  private static UUID organizationC;
  private static String[] subjects;

  /** The parameter starts the application context first, so the tables and function exist. */
  @BeforeAll
  static void prepareOrganizationsPeopleAndMemberships(
      @Autowired DataSource migratedApplicationDatabase) throws SQLException {
    organizationA = UUID.randomUUID();
    organizationB = UUID.randomUUID();
    organizationC = UUID.randomUUID();
    subjects = new String[5];
    UUID[] people = new UUID[5];
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      for (UUID organization : List.of(organizationA, organizationB, organizationC)) {
        execute(
            superuser,
            "insert into public.tenants (id, slug, name) values (?, ?, 'Organização sintética')",
            organization,
            "lookup-" + organization.toString().substring(0, 13));
      }
      execute(
          superuser,
          "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
              + " suspension_reason = 'TERMS_VIOLATION' where id = ?",
          organizationC);
      for (int person = 1; person <= 4; person++) {
        people[person] = UUID.randomUUID();
        subjects[person] = "lookup-person-" + person + "-" + people[person];
        execute(
            superuser,
            "insert into public.identities (id, issuer, subject) values (?, ?, ?)",
            people[person],
            ISSUER,
            subjects[person]);
      }
      member(superuser, organizationA, people[1], "OWNER");
      member(superuser, organizationB, people[1], "MEMBER");
      member(superuser, organizationA, people[2], "ADMIN");
      member(superuser, organizationC, people[2], "MANAGER");
      member(superuser, organizationB, people[3], "VIEWER");
      member(superuser, organizationC, people[3], "MEMBER");
      execute(
          superuser,
          "update public.memberships set status = 'REVOKED', revoked_at = now()"
              + " where tenant_id = ? and identity_id = ?",
          organizationC,
          people[3]);
    }
  }

  @Test
  void aPersonDiscoversEachActiveMembershipWithItsOwnRole() throws SQLException {
    assertThat(lookup(subjects[1]))
        .containsExactlyInAnyOrder(
            organizationA + "|OWNER|ACTIVE", organizationB + "|MEMBER|ACTIVE");
  }

  /** A role in one organization says nothing about another: person 2 is nothing in B. */
  @Test
  void aRoleNeverReachesAnotherOrganization() throws SQLException {
    assertThat(lookup(subjects[2]))
        .containsExactlyInAnyOrder(
            organizationA + "|ADMIN|ACTIVE", organizationC + "|MANAGER|SUSPENDED")
        .noneMatch(row -> row.startsWith(organizationB.toString()));
  }

  /**
   * The organization's status is reported, not filtered: the resolver must answer "organization
   * suspended" differently from "not a member" (GOV-15), and only it may decide.
   */
  @Test
  void aSuspendedOrganizationIsReportedWithItsStatus() throws SQLException {
    assertThat(lookup(subjects[2])).contains(organizationC + "|MANAGER|SUSPENDED");
  }

  @Test
  void aRevokedMembershipGrantsNothing() throws SQLException {
    assertThat(lookup(subjects[3])).containsExactly(organizationB + "|VIEWER|ACTIVE");
  }

  @Test
  void aPersonWithoutMembershipsDiscoversNoOrganization() throws SQLException {
    assertThat(lookup(subjects[4])).isEmpty();
  }

  /** Exact match only: no pattern, no case folding, no other issuer, no NULL. */
  @Test
  void anUnknownOrApproximatePrincipalLearnsNothing() throws SQLException {
    assertThat(lookup("nobody-" + UUID.randomUUID())).isEmpty();
    assertThat(lookup(subjects[1].toUpperCase())).isEmpty();
    assertThat(lookup("%")).isEmpty();
    assertThat(lookup(ISSUER + "/", subjects[1])).isEmpty();
    assertThat(lookup(ISSUER, null)).isEmpty();
  }

  /** Three columns and nothing else: no name, slug, time, other identity or permission. */
  @Test
  void theResultCarriesOnlyOrganizationRoleAndOrganizationStatus() throws SQLException {
    try (Connection runtime = runtime();
        PreparedStatement statement = runtime.prepareStatement(CALL)) {
      statement.setString(1, ISSUER);
      statement.setString(2, subjects[1]);
      try (ResultSet rows = statement.executeQuery()) {
        ResultSetMetaData columns = rows.getMetaData();
        List<String> names = new ArrayList<>();
        for (int index = 1; index <= columns.getColumnCount(); index++) {
          names.add(columns.getColumnName(index));
        }
        assertThat(names).containsExactly("tenant_id", "role", "tenant_status");
      }
    }
  }

  /**
   * The function is the only way across organizations: the runtime role still sees no membership
   * without a tenant context, and cannot read the identities behind them at all.
   */
  @Test
  void theRuntimeRoleCannotReadTheTablesDirectly() throws SQLException {
    try (Connection runtime = runtime()) {
      assertThat(single(runtime, "select count(*) from public.memberships")).isEqualTo("0");
      assertThat(single(runtime, "select count(*) from public.tenants")).isEqualTo("0");
      assertThat(stateOf(runtime, "select subject from public.identities")).isEqualTo("42501");
    }
  }

  /**
   * The migrated schema is accepted only because the function and the reads are declared: with the
   * declaration of the identity lookup alone, the same catalog is reported by both checks.
   */
  @Test
  void theLookupIsAcceptedOnlyThroughItsDeclaration() throws SQLException {
    ApprovedLookupAccess identityLookupOnly =
        new ApprovedLookupAccess(
            Map.of("lookup.identity_of_principal(text, text)", "uuid"),
            Map.of("identities", Set.of("id", "issuer", "subject")));
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              RestrictedLookupCatalog.violations(
                  migrator, "lookup", "public", ApprovedLookupAccess.APPLICATION))
          .isEmpty();
      assertThat(
              RestrictedLookupCatalog.violations(migrator, "lookup", "public", identityLookupOnly))
          .extracting(RestrictedLookupCatalog.Violation::rule)
          .contains(
              RestrictedLookupCatalog.Rule.LOOKUP_FUNCTION_NOT_APPROVED,
              RestrictedLookupCatalog.Rule.LOOKUP_READ_NOT_APPROVED);
      assertThat(
              TenantIsolationCatalog.violations(
                  migrator,
                  "public",
                  GlobalTableDeclaration.APPLICATION.keySet(),
                  identityLookupOnly,
                  TenantRootDeclaration.APPLICATION))
          .extracting(TenantIsolationCatalog.Violation::relation)
          .contains("memberships", "tenants");
    }
  }

  private static List<String> lookup(String subject) throws SQLException {
    return lookup(ISSUER, subject);
  }

  private static List<String> lookup(String issuer, String subject) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection runtime = runtime();
        PreparedStatement statement = runtime.prepareStatement(CALL)) {
      statement.setString(1, issuer);
      statement.setString(2, subject);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          rows.add(row.getString(1) + "|" + row.getString(2) + "|" + row.getString(3));
        }
      }
    }
    return rows;
  }

  private static void member(Connection superuser, UUID tenant, UUID identity, String role)
      throws SQLException {
    execute(
        superuser,
        "insert into public.memberships (tenant_id, identity_id, role) values (?, ?, ?)",
        tenant,
        identity,
        role);
  }

  private static void execute(Connection connection, String sql, Object... parameters)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }

  private static String single(Connection connection, String sql) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet row = statement.executeQuery()) {
      row.next();
      return row.getString(1);
    }
  }

  private static String stateOf(Connection connection, String sql) {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.executeQuery().close();
      return "00000";
    } catch (SQLException failure) {
      return failure.getSQLState();
    }
  }

  private static Connection runtime() throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    return DriverManager.getConnection(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }
}
