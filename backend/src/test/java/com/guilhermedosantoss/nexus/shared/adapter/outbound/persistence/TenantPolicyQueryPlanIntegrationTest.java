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
 * Como a política da organização interage com o planejador de consultas ({@code ISO-02}).
 *
 * <p>A política acrescenta {@code tenant_id = nullif(current_setting(...), '')::uuid} a todo
 * comando. {@code current_setting} é uma função estável, então o planejador pode usar esse
 * predicado como condição de índice, mas só se o índice começar por {@code tenant_id}. Este teste
 * fixa essa propriedade com dados suficientes (50 organizações, 400 linhas cada, estatísticas
 * coletadas) para o planejador preferir um índice a percorrer a tabela: se uma mudança futura
 * tornasse o predicado inútil para índices (por exemplo, uma função volátil na política, ou um
 * índice sem a organização primeiro), toda consulta de uma organização leria as linhas de todas, e
 * este teste falharia.
 *
 * <p>Os planos e os tempos de execução vão para o log como registro; são medições de laboratório
 * num contêiner de teste, não números de produção, e nada faz asserção sobre tempo.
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
      // Dez pais por organização: o primeiro fica com um décimo das linhas.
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
    // As estatísticas são coletadas pelo dono; o ANALYZE lê todas as linhas, digam o que disserem
    // as políticas.
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      statement.execute("analyze " + SCHEMA + ".item");
    }
  }

  @AfterAll
  static void closePool() {
    pool.close();
  }

  /** Contar as linhas de uma organização lê a fatia dela na chave primária, não a tabela. */
  @Test
  void aWholeTableQueryOfOneTenantUsesTheTenantLeadingIndex() {
    String plan = plan(tenants.get(7), "select count(*) from " + SCHEMA + ".item");

    assertThat(plan).doesNotContain("Seq Scan").contains("Index Cond: (tenant_id = ");
  }

  /** Uma busca pelo pai, sem filtro de organização no SQL, usa o índice (tenant_id, parent_id). */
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
   * Plano em texto com os tempos medidos, coletado dentro de uma transação de tenant como a role de
   * runtime. O resultado vai para o log, para a medição fazer parte do relatório do teste.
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
