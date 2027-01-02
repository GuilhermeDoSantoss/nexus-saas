package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.FOREIGN_KEY_WITHOUT_TENANT_ID;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.MISSING_TENANT_POLICY;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.NON_CANONICAL_TENANT_POLICY;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.OWNER_NOT_MIGRATION_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.POLICY_FOR_UNEXPECTED_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.PRIVILEGE_FOR_UNEXPECTED_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.PRIVILEGE_GRANTED_TO_PUBLIC;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RLS_NOT_ENABLED;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RLS_NOT_FORCED;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RUNTIME_PRIVILEGE_NOT_ALLOWED;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.TENANT_ID_NOT_UUID;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.TENANT_ID_NULLABLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.UNDECLARED_GLOBAL_TABLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.VIEW_WITHOUT_SECURITY_INVOKER;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Violation;
import com.guilhermedosantoss.nexus.testsupport.TenantRootDeclaration;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A base de Row-Level Security do schema migrado, conferida no catálogo ({@code ISO-02}).
 *
 * <p>O banco compartilhado já chega com todo changeset aplicado pelo código do job de migração,
 * como a role de migrations, então o primeiro teste confere exatamente o que uma implantação
 * conteria. Qualquer changeset que crie uma tabela restrita à organização sem a base completa, ou
 * uma tabela global que ninguém declarou, reprova o build aqui, antes de qualquer teste funcional
 * ter a chance de passar por acaso.
 *
 * <p>O segundo teste é o que torna o primeiro digno de confiança: monta uma relação quebrada de
 * propósito por regra num schema de teste e exige que a conferência aponte exatamente essa regra, e
 * nada para as relações em conformidade.
 */
@IntegrationTest
class TenantIsolationCatalogIntegrationTest {

  private static final String APPLICATION_SCHEMA = "public";

  /**
   * As tabelas do schema da aplicação sem {@code tenant_id} que são globais de propósito. Vêm de
   * {@link GlobalTableDeclaration#APPLICATION}, onde cada uma leva a finalidade dela e o acesso
   * exato da role de runtime, imposto por {@code GlobalTableCatalogIntegrationTest}: um nome não
   * pode ser aceito aqui sem essa declaração.
   */
  private static final Set<String> DECLARED_GLOBAL_TABLES =
      GlobalTableDeclaration.APPLICATION.keySet();

  private static final String VIOLATIONS = "fixture_catalog_violations";

  /**
   * As leituras de consulta aprovadas para o exemplo ({@code ISO-03}): {@code approved_lookup_read}
   * é a forma em conformidade e não pode ser apontada; as outras duas tabelas estão declaradas, mas
   * recebem uma política para todo comando e uma coluna não declarada, que têm de ser.
   */
  private static final ApprovedLookupAccess LOOKUP_READS =
      new ApprovedLookupAccess(
          Map.of(),
          Map.of(
              "approved_lookup_read", Set.of("id"),
              "lookup_policy_for_all", Set.of("id"),
              "lookup_undeclared_column", Set.of("id")));

  @Test
  void theMigratedApplicationSchemaConformsToTheTenantIsolationBaseline() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      List<Violation> violations =
          TenantIsolationCatalog.violations(
              connection,
              APPLICATION_SCHEMA,
              DECLARED_GLOBAL_TABLES,
              ApprovedLookupAccess.APPLICATION,
              TenantRootDeclaration.APPLICATION);

      assertThat(violations).as("tenant isolation baseline of %s", APPLICATION_SCHEMA).isEmpty();
    }
  }

  /**
   * Relações fora do schema da aplicação escapariam da conferência acima. Só os schemas de teste
   * que esta JVM criou podem ter relações; o schema de consulta de {@code ISO-03} só tem funções, o
   * que {@code RestrictedLookupCatalogIntegrationTest} também impõe com uma regra própria.
   */
  @Test
  void noApplicationRelationLivesOutsideTheCheckedSchema() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(relationsOutsideTheCheckedSchema(connection)).isEmpty();
    }
  }

  /**
   * A exclusão é o conjunto exato dos schemas de teste, nunca um padrão de nomes: um schema que só
   * parece de teste, ou qualquer outro schema novo, é apontado. É montado dentro de uma transação
   * que é desfeita, então nada sobra para os outros testes.
   */
  @Test
  void aRelationInAnUnverifiedSchemaIsReportedWhateverTheSchemaIsCalled() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      superuser.setAutoCommit(false);
      try {
        statement.execute("create schema fixture_named_like_a_fixture");
        statement.execute("create table fixture_named_like_a_fixture.hidden (id uuid)");
        statement.execute("create schema reporting");
        statement.execute("create view reporting.shadow as select 1 as id");

        assertThat(relationsOutsideTheCheckedSchema(superuser))
            .containsExactlyInAnyOrder("fixture_named_like_a_fixture.hidden", "reporting.shadow");
      } finally {
        superuser.rollback();
      }
    }
  }

  /**
   * Tabelas, visões, visões materializadas e tabelas externas em qualquer schema que não seja o da
   * aplicação, os do sistema e os de teste criados por {@link
   * PostgresTestDatabase#createFixtureSchema}. O conjunto de teste é lido depois do catálogo, e
   * cada nome é registrado antes de o schema dele existir, então um criado ao mesmo tempo nunca é
   * apontado.
   */
  private static List<String> relationsOutsideTheCheckedSchema(Connection connection)
      throws SQLException {
    List<String[]> found = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows =
            statement.executeQuery(
                """
                select n.nspname, n.nspname || '.' || c.relname
                  from pg_class c
                  join pg_namespace n on n.oid = c.relnamespace
                 where c.relkind in ('r', 'p', 'v', 'm', 'f')
                   and n.nspname not in ('public', 'pg_catalog', 'information_schema')
                   and n.nspname not like 'pg\\_%'
                """)) {
      while (rows.next()) {
        found.add(new String[] {rows.getString(1), rows.getString(2)});
      }
    }
    Set<String> fixtures = PostgresTestDatabase.shared().fixtureSchemas();
    return found.stream()
        .filter(relation -> !fixtures.contains(relation[0]))
        .map(relation -> relation[1])
        .toList();
  }

  /**
   * Cada exemplo quebra uma regra (duas onde o PostgreSQL faz uma implicar a outra). A conferência
   * tem de apontar exatamente as regras esperadas por relação: um aviso que falta é um ponto cego;
   * um a mais é ruído que ensina as pessoas a ignorar a conferência.
   */
  @Test
  void theCheckReportsEveryKindOfViolationAndNothingForCompliantRelations() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(VIOLATIONS);
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      createViolationFixtures(connection);

      Map<String, Set<Rule>> reported =
          TenantIsolationCatalog.violations(
                  connection, VIOLATIONS, Set.of("declared_global"), LOOKUP_READS)
              .stream()
              .collect(groupingBy(Violation::relation, mapping(Violation::rule, toSet())));

      assertThat(reported)
          .containsExactlyInAnyOrderEntriesOf(
              Map.ofEntries(
                  Map.entry("rls_not_enabled", Set.of(RLS_NOT_ENABLED)),
                  Map.entry("rls_not_forced", Set.of(RLS_NOT_FORCED)),
                  Map.entry("owned_by_other_role", Set.of(OWNER_NOT_MIGRATION_ROLE)),
                  // Uma coluna de chave primária é NOT NULL por definição: um tenant que aceita
                  // nulo só pode existir numa tabela cuja chave não começa com ele.
                  Map.entry(
                      "tenant_nullable",
                      Set.of(TENANT_ID_NULLABLE, PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID)),
                  // A política canônica nem pode ser criada sobre uma coluna de texto.
                  Map.entry(
                      "tenant_as_text", Set.of(TENANT_ID_NOT_UUID, NON_CANONICAL_TENANT_POLICY)),
                  Map.entry("key_without_tenant", Set.of(PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID)),
                  Map.entry("no_policy", Set.of(MISSING_TENANT_POLICY)),
                  Map.entry("no_with_check", Set.of(NON_CANONICAL_TENANT_POLICY)),
                  Map.entry("setting_without_nullif", Set.of(NON_CANONICAL_TENANT_POLICY)),
                  Map.entry("extra_permissive_policy", Set.of(NON_CANONICAL_TENANT_POLICY)),
                  Map.entry("policy_to_public", Set.of(NON_CANONICAL_TENANT_POLICY)),
                  Map.entry("policy_for_lookup", Set.of(POLICY_FOR_UNEXPECTED_ROLE)),
                  Map.entry("truncate_granted", Set.of(RUNTIME_PRIVILEGE_NOT_ALLOWED)),
                  Map.entry("granted_to_public", Set.of(PRIVILEGE_GRANTED_TO_PUBLIC)),
                  Map.entry("granted_to_lookup", Set.of(PRIVILEGE_FOR_UNEXPECTED_ROLE)),
                  Map.entry("column_granted_to_lookup", Set.of(PRIVILEGE_FOR_UNEXPECTED_ROLE)),
                  // Tabelas declaradas, mas não na forma declarada: continuam apontadas.
                  Map.entry("lookup_policy_for_all", Set.of(POLICY_FOR_UNEXPECTED_ROLE)),
                  Map.entry("lookup_undeclared_column", Set.of(PRIVILEGE_FOR_UNEXPECTED_ROLE)),
                  Map.entry("restrictive_only", Set.of(MISSING_TENANT_POLICY)),
                  Map.entry("child_by_id_only", Set.of(FOREIGN_KEY_WITHOUT_TENANT_ID)),
                  Map.entry("undeclared_global", Set.of(UNDECLARED_GLOBAL_TABLE)),
                  Map.entry("databasechangelog", Set.of(RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING)),
                  Map.entry("view_as_owner", Set.of(VIEW_WITHOUT_SECURITY_INVOKER)),
                  Map.entry(
                      "materialized_copy", Set.of(UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME)),
                  Map.entry(
                      "read_all_tenants()",
                      Set.of(SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME))));
    }
  }

  /**
   * As relações em conformidade ({@code compliant_parent}, {@code compliant_child}, {@code
   * restrictive_extra}, {@code view_as_invoker}, {@code declared_global}, {@code
   * approved_lookup_read}) são criadas ao lado das quebradas, então o mapa esperado acima também
   * prova que não são apontadas.
   */
  private static void createViolationFixtures(Connection connection) throws SQLException {
    String canonical = "tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid";
    List<String> statements = new ArrayList<>();
    statements.add("set search_path = " + VIOLATIONS);
    // A base em conformidade, reaproveitada por várias variantes quebradas abaixo.
    statements.addAll(compliantTable("compliant_parent", canonical, ", unique (id)"));
    statements.addAll(compliantTable("compliant_child", canonical, ", parent_id uuid not null"));
    statements.add(
        "alter table compliant_child add foreign key (tenant_id, parent_id)"
            + " references compliant_parent (tenant_id, id)");
    statements.addAll(compliantTable("restrictive_extra", canonical, ""));
    statements.add(
        "create policy narrower on restrictive_extra as restrictive for all to nexus_app"
            + " using (true)");

    statements.addAll(
        List.of(
            "create table rls_not_enabled (tenant_id uuid not null, id uuid not null,"
                + " primary key (tenant_id, id))",
            "alter table rls_not_enabled force row level security",
            policy("rls_not_enabled", canonical),
            "grant select, insert, update, delete on rls_not_enabled to nexus_app"));
    statements.addAll(compliantTable("rls_not_forced", canonical, ""));
    statements.add("alter table rls_not_forced no force row level security");
    // A role de migrations pode entregar um objeto a nexus_lookup (pertence a ela com SET), mas a
    // nova dona precisa de CREATE no schema: concedido e retirado em volta da transferência, como a
    // ADR-013 prescreve para as funções de consulta.
    statements.addAll(compliantTable("owned_by_other_role", canonical, ""));
    statements.add("grant create on schema " + VIOLATIONS + " to nexus_lookup");
    statements.add("alter table owned_by_other_role owner to nexus_lookup");
    statements.add("revoke create on schema " + VIOLATIONS + " from nexus_lookup");

    statements.addAll(
        List.of(
            "create table tenant_nullable (tenant_id uuid, id uuid primary key)",
            "alter table tenant_nullable enable row level security",
            "alter table tenant_nullable force row level security",
            policy("tenant_nullable", canonical),
            "create table tenant_as_text (tenant_id text not null, id uuid not null,"
                + " primary key (tenant_id, id))",
            "alter table tenant_as_text enable row level security",
            "alter table tenant_as_text force row level security",
            "create policy p on tenant_as_text for all to nexus_app"
                + " using (tenant_id = current_setting('app.tenant_id', true))"
                + " with check (tenant_id = current_setting('app.tenant_id', true))",
            "create table key_without_tenant (tenant_id uuid not null, id uuid primary key)",
            "alter table key_without_tenant enable row level security",
            "alter table key_without_tenant force row level security",
            policy("key_without_tenant", canonical),
            "create table no_policy (tenant_id uuid not null, id uuid not null,"
                + " primary key (tenant_id, id))",
            "alter table no_policy enable row level security",
            "alter table no_policy force row level security",
            "grant select on no_policy to nexus_app"));

    statements.addAll(
        tableWithPolicy("no_with_check", "for all to nexus_app using (" + canonical + ")"));
    statements.addAll(
        tableWithPolicy(
            "setting_without_nullif",
            "for all to nexus_app using (tenant_id = current_setting('app.tenant_id')::uuid)"
                + " with check (tenant_id = current_setting('app.tenant_id')::uuid)"));
    statements.addAll(compliantTable("extra_permissive_policy", canonical, ""));
    statements.add(
        "create policy everything on extra_permissive_policy for select to nexus_app using (true)");
    statements.addAll(
        tableWithPolicy(
            "policy_to_public",
            "for all to public using (" + canonical + ") with check (" + canonical + ")"));
    statements.addAll(compliantTable("policy_for_lookup", canonical, ""));
    statements.add(
        "create policy lookup_reads on policy_for_lookup for select to nexus_lookup using (true)");

    statements.addAll(compliantTable("approved_lookup_read", canonical, ""));
    statements.add("grant select (id) on approved_lookup_read to nexus_lookup");
    statements.add(
        "create policy lookup_read on approved_lookup_read for select to nexus_lookup using (true)");
    statements.addAll(compliantTable("lookup_policy_for_all", canonical, ""));
    statements.add("grant select (id) on lookup_policy_for_all to nexus_lookup");
    statements.add(
        "create policy lookup_read on lookup_policy_for_all for all to nexus_lookup using (true)");
    statements.addAll(compliantTable("lookup_undeclared_column", canonical, ""));
    statements.add("grant select (id, tenant_id) on lookup_undeclared_column to nexus_lookup");
    statements.add(
        "create policy lookup_read on lookup_undeclared_column for select to nexus_lookup"
            + " using (true)");

    statements.addAll(compliantTable("truncate_granted", canonical, ""));
    statements.add("grant truncate on truncate_granted to nexus_app");
    statements.addAll(compliantTable("granted_to_public", canonical, ""));
    statements.add("grant select on granted_to_public to public");
    statements.addAll(compliantTable("granted_to_lookup", canonical, ""));
    statements.add("grant select on granted_to_lookup to nexus_lookup");
    // Os privilégios de coluna ficam em pg_attribute, e não na ACL da tabela.
    statements.addAll(compliantTable("column_granted_to_lookup", canonical, ""));
    statements.add("grant select (id) on column_granted_to_lookup to nexus_lookup");
    statements.addAll(
        tableWithPolicy("restrictive_only", "as restrictive for all to nexus_app using (true)"));

    statements.addAll(compliantTable("child_by_id_only", canonical, ", parent_id uuid not null"));
    statements.add(
        "alter table child_by_id_only add foreign key (parent_id) references compliant_parent (id)");

    statements.add("create table undeclared_global (code text primary key)");
    statements.add("create table declared_global (code text primary key)");
    statements.add("create table databasechangelog (id text primary key)");
    statements.add("grant select on databasechangelog to nexus_app");

    statements.add("create view view_as_owner as select tenant_id, id from compliant_parent");
    statements.add("grant select on view_as_owner to nexus_app");
    statements.add(
        "create view view_as_invoker with (security_invoker = true) as"
            + " select tenant_id, id from compliant_parent");
    statements.add("grant select on view_as_invoker to nexus_app");
    statements.add(
        "create materialized view materialized_copy as select tenant_id, id from compliant_parent");
    statements.add("grant select on materialized_copy to nexus_app");

    statements.add(
        "create function read_all_tenants() returns bigint language sql security definer"
            + " set search_path = pg_catalog, pg_temp"
            + " as 'select count(*) from "
            + VIOLATIONS
            + ".compliant_parent'");
    statements.add("grant execute on function read_all_tenants() to nexus_app");

    try (Statement statement = connection.createStatement()) {
      for (String sql : statements) {
        statement.execute(sql);
      }
    }
  }

  private static List<String> compliantTable(String name, String canonical, String extraColumns) {
    return List.of(
        "create table %s (tenant_id uuid not null, id uuid not null%s, primary key (tenant_id, id))"
            .formatted(name, extraColumns),
        "alter table %s enable row level security".formatted(name),
        "alter table %s force row level security".formatted(name),
        policy(name, canonical),
        "grant select, insert, update, delete on %s to nexus_app".formatted(name));
  }

  private static List<String> tableWithPolicy(String name, String policyClause) {
    return List.of(
        "create table %s (tenant_id uuid not null, id uuid not null, primary key (tenant_id, id))"
            .formatted(name),
        "alter table %s enable row level security".formatted(name),
        "alter table %s force row level security".formatted(name),
        "create policy p on %s %s".formatted(name, policyClause),
        "grant select, insert, update, delete on %s to nexus_app".formatted(name));
  }

  private static String policy(String table, String canonical) {
    return "create policy %s_tenant_isolation on %s for all to nexus_app using (%s) with check (%s)"
        .formatted(table, table, canonical, canonical);
  }
}
