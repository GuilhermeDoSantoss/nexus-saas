package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * How the tenant policy interacts with the query planner ({@code ISO-02}).
 *
 * <p>The policy adds {@code tenant_id = nullif(current_setting(...), '')::uuid} to every statement.
 * {@code current_setting} is a stable function, so the planner can use that predicate as an index
 * condition, but only if the index starts with {@code tenant_id}. This test fixes that property
 * with enough data (50 organisations, 400 rows each, statistics collected) for the planner to
 * prefer an index over a sequential scan: if a future change made the predicate unusable for
 * indexes (for example a volatile function in the policy, or an index without the tenant first),
 * every tenant query would read every tenant's rows and this test would fail.
 *
 * <p>The plans and execution times are written to the log for the record; they are laboratory
 * measurements on a test container, not production figures, and nothing asserts on timings.
 */
@IntegrationTest
class TenantPolicyQueryPlanIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(TenantPolicyQueryPlanIntegrationTest.class);

  private static final String SCHEMA = "fixture_tenant_query_plan";
  private static final int TENANTS = 50;
  private static final int ROWS_PER_TENANT = 400;

  private static HikariDataSource pool;
  private static JdbcClient jdbc;
  private static JdbcTenantTransactionRunner runner;
  private static final List<TenantContext> tenants = new ArrayList<>();
  private static final List<UUID> parentOfTenant = new ArrayList<>();

  @BeforeAll
  static void createAndFillTheTable() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(SCHEMA);
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      for (String sql :
          List.of(
              "set search_path = " + SCHEMA,
              """
              create table item (
                tenant_id uuid not null,
                id        uuid not null,
                parent_id uuid not null,
                note      text not null,
                primary key (tenant_id, id)
              )
              """,
              "create index item_parent on item (tenant_id, parent_id)",
              "alter table item enable row level security",
              "alter table item force row level security",
              """
              create policy item_tenant_isolation on item for all to nexus_app
                using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
                with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
              """,
              "grant select, insert, update, delete on item to nexus_app")) {
        statement.execute(sql);
      }
    }
    pool = TenantIsolationProbe.runtimePool("tenant-query-plan", 1);
    jdbc = JdbcClient.create(pool);
    runner = new JdbcTenantTransactionRunner(new JdbcTransactionManager(pool), pool);
    for (int index = 0; index < TENANTS; index++) {
      TenantContext tenant =
          new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
      UUID parent = UUID.randomUUID();
      tenants.add(tenant);
      parentOfTenant.add(parent);
      // Ten parents per tenant: the first one gets a tenth of the rows.
      runner.run(
          tenant,
          () ->
              jdbc.sql(
                      "insert into "
                          + SCHEMA
                          + ".item (tenant_id, id, parent_id, note)"
                          + " select ?, gen_random_uuid(),"
                          + " case when g % 10 = 0 then ? else gen_random_uuid() end,"
                          + " 'note-' || g from generate_series(1, ?) g")
                  .param(tenant.tenantId().value())
                  .param(parent)
                  .param(ROWS_PER_TENANT)
                  .update());
    }
    // Statistics are collected by the owner; ANALYZE reads every row whatever the policies say.
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      statement.execute("analyze " + SCHEMA + ".item");
    }
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  /** Counting a tenant's rows reads that tenant's slice of the primary key, not the table. */
  @Test
  void aWholeTableQueryOfOneTenantUsesTheTenantLeadingIndex() {
    String plan = plan(tenants.get(7), "select count(*) from " + SCHEMA + ".item");

    assertThat(plan).doesNotContain("Seq Scan").contains("Index Cond: (tenant_id = ");
  }

  /**
   * A lookup by parent, without tenant filter in the SQL, uses the (tenant_id, parent_id) index.
   */
  @Test
  void aLookupWithoutTenantFilterUsesTheCompositeIndex() {
    String plan =
        plan(
            tenants.get(11),
            "select id from "
                + SCHEMA
                + ".item where parent_id = '"
                + parentOfTenant.get(11)
                + "'");

    assertThat(plan)
        .doesNotContain("Seq Scan")
        .contains("item_parent")
        .contains("tenant_id = ")
        .contains("parent_id = ");
  }

  /**
   * Text plan with actual times, collected inside a tenant transaction as the runtime role. The
   * result is logged so the measurement is part of the test report.
   */
  private static String plan(TenantContext tenant, String query) {
    String plan =
        runner.read(
            tenant,
            () ->
                String.join(
                    "\n",
                    jdbc.sql("explain (analyze, buffers, costs off, summary on) " + query)
                        .query(String.class)
                        .list()));
    LOGGER.info("Plan for [{}] over {} rows:\n{}", query, TENANTS * ROWS_PER_TENANT, plan);
    return plan;
  }
}
