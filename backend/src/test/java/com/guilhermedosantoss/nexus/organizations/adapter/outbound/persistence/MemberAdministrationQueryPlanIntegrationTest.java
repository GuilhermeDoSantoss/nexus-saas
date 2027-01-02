package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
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
 * Os planos dos comandos da administração de membros num volume representativo ({@code ACC-02}): 20
 * organizações de 500 membros cada. Os planos são obtidos como a role de runtime, dentro de uma
 * transação ligada a uma organização, então o Row-Level Security faz parte deles, e são registrados
 * no log como evidência.
 *
 * <p>O que se fixa aqui: uma página de membros e o lock chegam a {@code memberships} pela chave
 * primária {@code (tenant_id, identity_id)}, nunca varrendo a tabela, e uma página lê no máximo as
 * linhas que devolve mais uma. Os comandos da página são o próprio texto do adaptador.
 */
@IntegrationTest
class MemberAdministrationQueryPlanIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(MemberAdministrationQueryPlanIntegrationTest.class);
  private static final int ORGANIZATIONS = 20;
  private static final int MEMBERS_PER_ORGANIZATION = 500;
  private static final String ISSUER = "https://plan.test.invalid/realms/members";

  /** Todo comando é planejado e executado, sem os tempos, para o texto do plano ser estável. */
  private static final String EXPLAIN = "explain (analyze, costs off, timing off, summary on) ";

  private static UUID organization;
  private static UUID ownerOfIt;
  private static UUID memberOfIt;

  /** Carregadas pelo superusuário; as estatísticas são coletadas pela dona da tabela. */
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
            EXPLAIN
                + "select identity_id, role, status, created_at, revoked_at from public.memberships"
                + " where tenant_id = ? and status = 'ACTIVE' order by identity_id limit 51",
            organization);

    assertThat(plan).contains("memberships_pkey").doesNotContain("Seq Scan on memberships");
    assertThat(plan).containsPattern("rows=51 ");
  }

  @Test
  void theNextPageStartsAtTheCursorThroughThePrimaryKey() throws SQLException {
    String plan =
        planAsRuntime(
            EXPLAIN
                + "select identity_id from public.memberships where tenant_id = ? and status = 'ACTIVE'"
                + " and identity_id > ? order by identity_id limit 51",
            organization,
            memberOfIt);

    assertThat(plan).contains("memberships_pkey").doesNotContain("Seq Scan on memberships");
  }

  @Test
  void theLockReachesOnlyTheOrganizationsRowsThroughThePrimaryKey() throws SQLException {
    String plan =
        planAsRuntime(
            EXPLAIN
                + "select tenant_id, identity_id, role, status from public.memberships"
                + " where tenant_id = ? and (identity_id in (?, ?)"
                + " or (role = 'OWNER' and status = 'ACTIVE')) order by identity_id for update",
            organization,
            ownerOfIt,
            memberOfIt);

    assertThat(plan).contains("LockRows").contains("memberships_pkey");
    assertThat(plan).doesNotContain("Seq Scan on memberships");
  }

  /**
   * {@code EXPLAIN ANALYZE} como a role de runtime numa transação ligada à organização, desfeita
   * depois (o comando de lock trava linhas). O texto do comando é uma constante desta classe, e
   * todo valor é um parâmetro ligado, como nos adaptadores.
   */
  private static String planAsRuntime(String explainStatement, Object... parameters)
      throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    try (Connection runtime =
        DriverManager.getConnection(
            database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword())) {
      runtime.setAutoCommit(false);
      try (PreparedStatement bind =
          runtime.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
        bind.setString(1, organization.toString());
        bind.executeQuery().close();
      }
      List<String> lines = new ArrayList<>();
      try (PreparedStatement explain = runtime.prepareStatement(explainStatement)) {
        for (int index = 0; index < parameters.length; index++) {
          explain.setObject(index + 1, parameters[index]);
        }
        try (ResultSet rows = explain.executeQuery()) {
          while (rows.next()) {
            lines.add(rows.getString(1));
          }
        }
      }
      runtime.rollback();
      String plan = String.join("\n", lines);
      LOGGER.info("Plan of [{}]:\n{}", explainStatement, plan);
      return plan;
    }
  }
}
