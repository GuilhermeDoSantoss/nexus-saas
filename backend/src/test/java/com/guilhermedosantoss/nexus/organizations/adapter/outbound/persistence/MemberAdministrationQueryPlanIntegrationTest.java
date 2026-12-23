package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Plans of the member administration statements at a representative volume ({@code ACC-02}): 20
 * organizations of 500 members each. The plans are taken as the runtime role, inside a transaction
 * bound to one organization, so Row-Level Security is part of them, and logged for the record.
 *
 * <p>What is fixed here: a page of members and the lock reach {@code memberships} through its
 * primary key {@code (tenant_id, identity_id)}, never by scanning the table, and a page reads at
 * most the rows it returns plus one. The page statements are the adapter's own text.
 */
@IntegrationTest
class MemberAdministrationQueryPlanIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(MemberAdministrationQueryPlanIntegrationTest.class);
  private static final int ORGANIZATIONS = 20;
  private static final int MEMBERS_PER_ORGANIZATION = 500;
  private static final String ISSUER = "https://plan.test.invalid/realms/members";

  private static UUID organization;
  private static UUID ownerOfIt;
  private static UUID memberOfIt;

  /** Seeded by the superuser; statistics collected by the owner of the table. */
  @BeforeAll
  static void seedRepresentativeVolumes(@Autowired DataSource migratedApplicationDatabase)
      throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      statement.execute(
          "create temporary table plan_org (n int primary key, id uuid not null default gen_random_uuid())");
      statement.execute(
          "insert into plan_org (n) select n from generate_series(1, " + ORGANIZATIONS + ") n");
      statement.execute(
          "insert into public.tenants (id, slug, name) select id, 'plan-members-' || n || '-'"
              + " || substr(id::text, 1, 8), 'Plano ' || n from plan_org");
      statement.execute(
          "create temporary table plan_person (n int primary key, id uuid not null default gen_random_uuid())");
      statement.execute(
          "insert into plan_person (n) select n from generate_series(1, "
              + ORGANIZATIONS * MEMBERS_PER_ORGANIZATION
              + ") n");
      statement.execute(
          "insert into public.identities (id, issuer, subject) select id, '"
              + ISSUER
              + "', 'plan-member-' || id from plan_person");
      statement.execute(
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " select o.id, p.id, case when p.n % "
              + MEMBERS_PER_ORGANIZATION
              + " = 1 then 'OWNER' else 'MEMBER' end"
              + " from plan_person p join plan_org o on o.n = 1 + (p.n - 1) / "
              + MEMBERS_PER_ORGANIZATION);
      try (ResultSet row =
          statement.executeQuery(
              "select o.id, (select identity_id from public.memberships m where m.tenant_id = o.id"
                  + " and role = 'OWNER'), (select identity_id from public.memberships m"
                  + " where m.tenant_id = o.id and role = 'MEMBER' limit 1)"
                  + " from plan_org o where o.n = 7")) {
        row.next();
        organization = row.getObject(1, UUID.class);
        ownerOfIt = row.getObject(2, UUID.class);
        memberOfIt = row.getObject(3, UUID.class);
      }
    }
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement()) {
      statement.execute("analyze public.memberships");
    }
  }

  @Test
  void aPageOfMembersReadsTheOrganizationsRowsThroughThePrimaryKey() throws SQLException {
    String plan =
        planAsRuntime(
            "select identity_id, role, status, created_at, revoked_at from public.memberships"
                + " where tenant_id = '"
                + organization
                + "' and status = 'ACTIVE' order by identity_id limit 51");

    assertThat(plan).contains("memberships_pkey").doesNotContain("Seq Scan on memberships");
    assertThat(plan).containsPattern("rows=51 ");
  }

  @Test
  void theNextPageStartsAtTheCursorThroughThePrimaryKey() throws SQLException {
    String plan =
        planAsRuntime(
            "select identity_id from public.memberships where tenant_id = '"
                + organization
                + "' and status = 'ACTIVE' and identity_id > '"
                + memberOfIt
                + "' order by identity_id limit 51");

    assertThat(plan).contains("memberships_pkey").doesNotContain("Seq Scan on memberships");
  }

  @Test
  void theLockReachesOnlyTheOrganizationsRowsThroughThePrimaryKey() throws SQLException {
    String plan =
        planAsRuntime(
            "select tenant_id, identity_id, role, status from public.memberships"
                + " where tenant_id = '"
                + organization
                + "' and (identity_id in ('"
                + ownerOfIt
                + "', '"
                + memberOfIt
                + "') or (role = 'OWNER' and status = 'ACTIVE')) order by identity_id for update");

    assertThat(plan).contains("LockRows").contains("memberships_pkey");
    assertThat(plan).doesNotContain("Seq Scan on memberships");
  }

  /**
   * {@code EXPLAIN ANALYZE} as the runtime role in a transaction bound to the organization, rolled
   * back afterwards (the lock statement locks rows). Statements are built from constants and
   * generated identifiers only.
   */
  private static String planAsRuntime(String sql) throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    try (Connection runtime =
            DriverManager.getConnection(
                database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
        Statement statement = runtime.createStatement()) {
      runtime.setAutoCommit(false);
      statement.execute("select set_config('app.tenant_id', '" + organization + "', true)");
      List<String> lines = new ArrayList<>();
      try (ResultSet rows =
          statement.executeQuery("explain (analyze, costs off, timing off, summary on) " + sql)) {
        while (rows.next()) {
          lines.add(rows.getString(1));
        }
      }
      runtime.rollback();
      String plan = String.join("\n", lines);
      LOGGER.info("Plan of [{}]:\n{}", sql, plan);
      return plan;
    }
  }
}
