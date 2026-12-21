package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.DATA_SCHEMA;
import static com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture.FUNCTION;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RestrictedMembershipLookupFixture;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How the membership lookup is executed by PostgreSQL ({@code ISO-03}).
 *
 * <p>Why it matters: the lookup runs before every tenant-scoped request that needs the tenant
 * resolved (the resolver of {@code ISO-06}), so its cost is paid on the request path, and it reads
 * the only tables that grow with every customer and every member. It must find one identity by
 * {@code (issuer, subject)} through the unique index and that identity's memberships through {@code
 * memberships (identity_id)}, never by scanning either table.
 *
 * <p>What is measured: 500 organisations, 20,000 identities with three memberships each and one
 * identity in 50 organisations (a consultant or an agency, the many-organisations case), with
 * statistics collected. The plan is the generic plan of the function body, which is how PostgreSQL
 * plans the statement of a non-inlined SQL function, collected under the lookup role so that the
 * same policies apply. Plans and timings are logged for the record: they are laboratory figures on
 * a test container, not production measurements, and nothing asserts on time.
 */
@IntegrationTest
class RestrictedMembershipLookupQueryPlanIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(RestrictedMembershipLookupQueryPlanIntegrationTest.class);

  private static final String ISSUER = "https://plan.test/realms/nexus";
  private static final int TENANTS = 500;
  private static final int IDENTITIES = 20_000;
  private static final int MEMBERSHIPS_PER_IDENTITY = 3;
  private static final int CONSULTANT_ORGANISATIONS = 50;
  private static final String CONSULTANT = "plan-consultant";

  /** The statement of the function, with its parameters, exactly as in the fixture changelog. */
  private static final String BODY =
      """
      select m.tenant_id, m.role, t.status
        from %1$s.identities i
        join %1$s.memberships m on m.identity_id = i.id
        join %1$s.tenants t on t.id = m.tenant_id
       where i.issuer = $1
         and i.subject = $2
         and m.status = 'ACTIVE'
       order by m.tenant_id
      """
          .formatted(DATA_SCHEMA);

  @BeforeAll
  static void seedRepresentativeVolumes() throws SQLException {
    RestrictedMembershipLookupFixture.apply();
    // Seeded by the superuser: under FORCE no application role writes these tables without a
    // tenant. Tenants and identities get deterministic slugs and subjects under a dedicated issuer.
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      statement.execute("create temporary table plan_tenant (n int primary key, id uuid)");
      statement.execute(
          "insert into plan_tenant select n, gen_random_uuid() from generate_series(1, %d) n"
              .formatted(TENANTS));
      statement.execute(
          ("insert into %s.tenants (id, slug, status)"
                  + " select id, 'plan-org-' || n, case when n %% 50 = 0 then 'SUSPENDED'"
                  + " else 'ACTIVE' end from plan_tenant")
              .formatted(DATA_SCHEMA));
      statement.execute(
          ("insert into %s.identities (id, issuer, subject)"
                  + " select gen_random_uuid(), '%s', 'plan-subject-' || n"
                  + " from generate_series(1, %d) n")
              .formatted(DATA_SCHEMA, ISSUER, IDENTITIES));
      statement.execute(
          ("insert into %s.memberships (tenant_id, identity_id, role, status)"
                  + " select t.id, i.id, 'MEMBER', case when k = 3 then 'REVOKED' else 'ACTIVE' end"
                  + " from %s.identities i"
                  + " cross join generate_series(1, %d) k"
                  + " join plan_tenant t"
                  + "   on t.n = 1 + (abs(hashtext(i.subject)) + k * 97) %% %d"
                  + " where i.issuer = '%s'")
              .formatted(DATA_SCHEMA, DATA_SCHEMA, MEMBERSHIPS_PER_IDENTITY, TENANTS, ISSUER));
      statement.execute(
          ("insert into %s.identities (id, issuer, subject) values (gen_random_uuid(), '%s', '%s')")
              .formatted(DATA_SCHEMA, ISSUER, CONSULTANT));
      statement.execute(
          ("insert into %s.memberships (tenant_id, identity_id, role, status)"
                  + " select t.id, i.id, 'VIEWER', 'ACTIVE' from plan_tenant t, %s.identities i"
                  + " where t.n <= %d and i.issuer = '%s' and i.subject = '%s'")
              .formatted(DATA_SCHEMA, DATA_SCHEMA, CONSULTANT_ORGANISATIONS, ISSUER, CONSULTANT));
    }
    // Statistics are collected by the owner; ANALYZE reads every row whatever the policies say.
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement()) {
      for (String table : List.of("identities", "tenants", "memberships")) {
        statement.execute("analyze " + DATA_SCHEMA + "." + table);
      }
    }
  }

  /** One identity among 20,000: both large tables are reached through their indexes only. */
  @Test
  void aTypicalIdentityIsFoundThroughTheIndexesOnly() throws SQLException {
    String plan = genericPlanAsLookupRole("plan-subject-4242");

    assertThat(plan)
        .doesNotContain("Seq Scan on identities")
        .doesNotContain("Seq Scan on memberships")
        .contains("identities_issuer_subject_key")
        .contains("memberships_identity_id_idx");
  }

  /** An identity in 50 organisations: still index access, and every membership is returned. */
  @Test
  void anIdentityInManyOrganisationsIsStillServedByTheIndexes() throws SQLException {
    String plan = genericPlanAsLookupRole(CONSULTANT);

    assertThat(plan)
        .doesNotContain("Seq Scan on identities")
        .doesNotContain("Seq Scan on memberships")
        .contains("memberships_identity_id_idx");
    assertThat(callAsRuntimeRole(CONSULTANT)).hasSize(CONSULTANT_ORGANISATIONS);
  }

  /**
   * The call the application makes, as the runtime role, with its execution time logged. The
   * function is the unit the resolver pays for: one round trip, one statement.
   */
  @Test
  void theCallAsTheRuntimeRoleReturnsTheIdentitysActiveMemberships() throws SQLException {
    // Three memberships were seeded per identity; the third is REVOKED and must not be returned.
    assertThat(callAsRuntimeRole("plan-subject-17")).hasSize(MEMBERSHIPS_PER_IDENTITY - 1);
    try (Connection runtime = runtimeRole();
        Statement statement = runtime.createStatement()) {
      LOGGER.info(
          "Function call over {} identities and {} memberships:\n{}",
          IDENTITIES + 1,
          IDENTITIES * MEMBERSHIPS_PER_IDENTITY + CONSULTANT_ORGANISATIONS,
          lines(
              statement,
              "explain (analyze, costs off, summary on) select * from "
                  + FUNCTION
                  + "('"
                  + ISSUER
                  + "', 'plan-subject-17')"));
    }
  }

  /**
   * The generic plan of the function body under the lookup role, inside a transaction that is
   * rolled back. The superuser connection only assumes the lookup role, which it may as superuser;
   * the plan is the lookup role's, with its policies.
   */
  private static String genericPlanAsLookupRole(String subject) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      superuser.setAutoCommit(false);
      statement.execute("set local role nexus_lookup");
      statement.execute("set local plan_cache_mode = force_generic_plan");
      statement.execute("prepare membership_lookup(text, text) as " + BODY);
      String plan =
          lines(
              statement,
              "explain (analyze, buffers, costs off, summary on) execute membership_lookup('"
                  + ISSUER
                  + "', '"
                  + subject
                  + "')");
      superuser.rollback();
      LOGGER.info("Generic plan of the lookup body for [{}]:\n{}", subject, plan);
      return plan;
    }
  }

  private static List<String> callAsRuntimeRole(String subject) throws SQLException {
    try (Connection runtime = runtimeRole();
        Statement statement = runtime.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "select tenant_id from " + FUNCTION + "('" + ISSUER + "', '" + subject + "')")) {
      List<String> tenants = new ArrayList<>();
      while (rows.next()) {
        tenants.add(rows.getString(1));
      }
      return tenants;
    }
  }

  private static Connection runtimeRole() throws SQLException {
    return java.sql.DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(),
        PostgresTestDatabase.RUNTIME_ROLE,
        PostgresTestDatabase.shared().runtimePassword());
  }

  /** Statements are built from constants of this class; nothing comes from input. */
  private static String lines(Statement statement, String sql) throws SQLException {
    List<String> lines = new ArrayList<>();
    try (ResultSet rows = statement.executeQuery(sql)) {
      while (rows.next()) {
        lines.add(rows.getString(1));
      }
    }
    return String.join("\n", lines);
  }
}
