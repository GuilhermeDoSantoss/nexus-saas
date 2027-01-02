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
 * Como o PostgreSQL executa a consulta de memberships ({@code ISO-03}).
 *
 * <p>Por que importa: a consulta roda antes de toda requisição restrita a uma organização que
 * precise resolvê-la (o resolvedor da {@code ISO-06}), então o custo dela é pago no caminho da
 * requisição, e ela lê as únicas tabelas que crescem com cada cliente e cada membro. Ela tem de
 * achar uma identidade por {@code (issuer, subject)} pelo índice único, e as memberships dessa
 * identidade por {@code memberships (identity_id)}, nunca percorrendo uma das tabelas.
 *
 * <p>O que é medido: 500 organizações, 20.000 identidades com três memberships cada e uma
 * identidade em 50 organizações (um consultor ou uma agência, o caso das muitas organizações), com
 * estatísticas coletadas. O plano é o plano genérico do corpo da função, que é como o PostgreSQL
 * planeja o comando de uma função SQL não embutida, coletado com a role de consulta para valerem as
 * mesmas políticas. Planos e tempos vão para o log como registro: são números de laboratório num
 * contêiner de teste, não medições de produção, e nada faz asserção sobre tempo.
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

  /** O comando da função, com os parâmetros dela, exatamente como no changelog do exemplo. */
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
    // Preparado pelo superusuário: sob FORCE, role nenhuma da aplicação grava estas tabelas sem uma
    // organização. Organizações e identidades recebem slugs e subjects determinísticos sob um
    // issuer próprio.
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
    // As estatísticas são coletadas pelo dono; o ANALYZE lê todas as linhas, digam o que disserem
    // as políticas.
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement()) {
      for (String table : List.of("identities", "tenants", "memberships")) {
        statement.execute("analyze " + DATA_SCHEMA + "." + table);
      }
    }
  }

  /** Uma identidade entre 20.000: as duas tabelas grandes são alcançadas só pelos índices delas. */
  @Test
  void aTypicalIdentityIsFoundThroughTheIndexesOnly() throws SQLException {
    String plan = genericPlanAsLookupRole("plan-subject-4242");

    assertThat(plan)
        .doesNotContain("Seq Scan on identities")
        .doesNotContain("Seq Scan on memberships")
        .contains("identities_issuer_subject_key")
        .contains("memberships_identity_id_idx");
  }

  /** Uma identidade em 50 organizações: ainda acesso por índice, e toda membership é devolvida. */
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
   * A chamada que a aplicação faz, como a role de runtime, com o tempo de execução no log. A função
   * é a unidade pela qual o resolvedor paga: uma ida e volta, um comando.
   */
  @Test
  void theCallAsTheRuntimeRoleReturnsTheIdentitysActiveMemberships() throws SQLException {
    // Três memberships foram preparadas por identidade; a terceira é REVOKED e não pode ser
    // devolvida.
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
   * O plano genérico do corpo da função com a role de consulta, dentro de uma transação que é
   * desfeita. A conexão de superusuário só assume a role de consulta, o que pode fazer por ser
   * superusuário; o plano é o da role de consulta, com as políticas dela.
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

  /** Os comandos são montados com constantes desta classe; nada vem de entrada. */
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
