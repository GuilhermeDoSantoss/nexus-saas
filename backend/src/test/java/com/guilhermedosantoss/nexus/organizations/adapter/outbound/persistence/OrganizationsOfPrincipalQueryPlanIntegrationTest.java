package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O plano da consulta de organizações ({@code ORG-03}) num volume representativo: 1.000
 * organizações, 10.000 pessoas com três memberships cada, e uma pessoa consultora em 50
 * organizações.
 *
 * <p>O corpo de {@code lookup.organizations_of_principal} é planejado como a role de consulta
 * (aquela com que a função roda), com as políticas dela, dentro de uma transação desfeita, e
 * registrado no log. O que se fixa: identidades, memberships e organizações são alcançadas pelos
 * índices delas, nunca varrendo uma tabela, tanto para uma pessoa comum quanto para a consultora.
 */
@IntegrationTest
class OrganizationsOfPrincipalQueryPlanIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(OrganizationsOfPrincipalQueryPlanIntegrationTest.class);
  private static final String ISSUER = "https://plan.test.invalid/realms/organizations";
  private static final String CONSULTANT = "plan-organizations-consultant";

  /** O corpo da função, com os parâmetros dela, exatamente como o changeset o declara. */
  private static final String PREPARE =
      """
      prepare organizations_lookup(text, text) as
        select t.id, t.name, t.slug, t.status, m.role
          from public.identities i
          join public.memberships m on m.identity_id = i.id
          join public.tenants t on t.id = m.tenant_id
         where i.issuer = $1
           and i.subject = $2
           and m.status = 'ACTIVE'
         order by t.slug
      """;

  // EXECUTE dentro de EXPLAIN não aceita parâmetros ligados: um comando constante por caso.
  private static final String EXPLAIN_PREFIX =
      "explain (analyze, costs off, timing off, summary on) execute organizations_lookup('"
          + ISSUER
          + "', '";
  private static final String EXPLAIN_TYPICAL = EXPLAIN_PREFIX + "plan-organizations-4242')";
  private static final String EXPLAIN_CONSULTANT = EXPLAIN_PREFIX + CONSULTANT + "')";

  @BeforeAll
  static void seedRepresentativeVolumes(@Autowired DataSource migratedApplicationDatabase)
      throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      statement.execute(
          "create temporary table plan_org as select n, gen_random_uuid() as id"
              + " from generate_series(1, 1000) n");
      statement.execute(
          "insert into public.tenants (id, slug, name) select id,"
              + " 'plan-orgs-' || n || '-' || substr(id::text, 1, 8), 'Plano ' || n from plan_org");
      statement.execute(
          "insert into public.identities (id, issuer, subject) select gen_random_uuid(), '"
              + ISSUER
              + "', 'plan-organizations-' || n from generate_series(1, 10000) n");
      statement.execute(
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " select o.id, i.id, 'MEMBER' from public.identities i"
              + " cross join generate_series(0, 2) k"
              + " join plan_org o on o.n = 1 + (abs(hashtext(i.subject)) + k * 97) % 1000"
              + " where i.issuer = '"
              + ISSUER
              + "' on conflict do nothing");
      statement.execute(
          "insert into public.identities (id, issuer, subject) values (gen_random_uuid(), '"
              + ISSUER
              + "', '"
              + CONSULTANT
              + "')");
      statement.execute(
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " select o.id, i.id, 'VIEWER' from plan_org o, public.identities i"
              + " where o.n <= 50 and i.issuer = '"
              + ISSUER
              + "' and i.subject = '"
              + CONSULTANT
              + "'");
    }
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement()) {
      for (String table : List.of("identities", "tenants", "memberships")) {
        statement.execute("analyze public." + table);
      }
    }
  }

  @Test
  void aTypicalPersonIsServedByTheIndexesOnly() throws SQLException {
    String plan = planAsLookupRole(EXPLAIN_TYPICAL);

    assertThat(plan)
        .contains("identities_issuer_subject_key")
        .contains("memberships_identity_id_idx")
        .doesNotContain("Seq Scan on identities")
        .doesNotContain("Seq Scan on memberships")
        .doesNotContain("Seq Scan on tenants");
  }

  @Test
  void aConsultantInFiftyOrganizationsIsStillServedByTheIndexes() throws SQLException {
    String plan = planAsLookupRole(EXPLAIN_CONSULTANT);

    assertThat(plan)
        .contains("memberships_identity_id_idx")
        .containsPattern("rows=50 ")
        .doesNotContain("Seq Scan on memberships")
        .doesNotContain("Seq Scan on tenants");
  }

  /** O plano genérico, como a role de consulta, numa transação que é desfeita. */
  private static String planAsLookupRole(String explainStatement) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      superuser.setAutoCommit(false);
      try (Statement statement = superuser.createStatement()) {
        statement.execute("set local role nexus_lookup");
        statement.execute("set local plan_cache_mode = force_generic_plan");
        statement.execute(PREPARE);
      }
      List<String> lines = new ArrayList<>();
      try (PreparedStatement explain = superuser.prepareStatement(explainStatement)) {
        try (ResultSet rows = explain.executeQuery()) {
          while (rows.next()) {
            lines.add(rows.getString(1));
          }
        }
      }
      superuser.rollback();
      String plan = String.join("\n", lines);
      LOGGER.info("Plan of [{}]:\n{}", explainStatement, plan);
      return plan;
    }
  }
}
