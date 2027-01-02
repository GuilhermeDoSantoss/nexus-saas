package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.MISSING_TENANT_POLICY;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.NON_CANONICAL_TENANT_POLICY;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.OWNER_NOT_MIGRATION_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.PRIVILEGE_FOR_UNEXPECTED_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.PRIVILEGE_GRANTED_TO_PUBLIC;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RLS_NOT_ENABLED;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RLS_NOT_FORCED;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.RUNTIME_PRIVILEGE_NOT_ALLOWED;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.TENANT_ROOT_DECLARED_GLOBAL;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.TENANT_ROOT_KEY_NOT_ID;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.TENANT_ROOT_MISSING;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.TENANT_ROOT_WITH_TENANT_ID;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.Rule.UNDECLARED_GLOBAL_TABLE;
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
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A regra da raiz do tenant em {@link TenantIsolationCatalog} ({@code ORG-01}): a única exceção
 * nominal a "uma tabela sem {@code tenant_id} é global".
 *
 * <p>A exceção só é segura se for estreita. Estes testes provam que ela aceita exatamente a tabela
 * declarada, exatamente na forma declarada, e aponta todo desvio: Row-Level Security desligado ou
 * não forçado, outra dona, uma coluna {@code tenant_id}, uma chave que não seja {@code (id uuid)},
 * uma política ausente, incompleta, a mais, pública ou com outro significado, qualquer privilégio
 * de runtime não declarado, qualquer privilégio para PUBLIC ou outra role, uma raiz também
 * declarada global, uma raiz declarada que não existe, e uma segunda tabela que copia a forma da
 * raiz sem ser declarada.
 *
 * <p>Todo candidato fica num schema de teste só. Cada caso declara uma tabela como a raiz e lê só
 * as violações dela, então os casos não podem esconder uns aos outros.
 */
@IntegrationTest
class TenantRootCatalogIntegrationTest {

  private static final String SCHEMA = "fixture_tenant_root";

  private static final String ROOT =
      "id = nullif(current_setting('app.tenant_id', true), '')::uuid";

  private static final Set<String> ROOT_GRANTS =
      Set.of("SELECT", "INSERT(id)", "INSERT(slug)", "INSERT(name)");

  @BeforeAll
  static void createCandidates() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(SCHEMA);
    List<String> sql = new ArrayList<>();
    sql.add("set search_path = " + SCHEMA);
    for (String name :
        List.of(
            "root_compliant",
            "root_declared_global",
            "second_root",
            "root_not_enabled",
            "root_not_forced",
            "root_owned_by_lookup",
            "root_no_policy",
            "root_no_with_check",
            "root_extra_permissive",
            "root_policy_to_public",
            "root_condition_not_isolating",
            "root_update_granted",
            "root_delete_granted",
            "root_status_insertable",
            "root_truncate_granted",
            "root_granted_to_public",
            "root_granted_to_lookup")) {
      sql.addAll(compliantRoot(name));
    }
    sql.add("alter table root_not_enabled disable row level security");
    sql.add("alter table root_not_forced no force row level security");
    sql.add("grant create on schema " + SCHEMA + " to nexus_lookup");
    sql.add("alter table root_owned_by_lookup owner to nexus_lookup");
    sql.add("revoke create on schema " + SCHEMA + " from nexus_lookup");
    sql.add("drop policy root_no_policy_isolation on root_no_policy");
    sql.add("drop policy root_no_with_check_isolation on root_no_with_check");
    sql.add(
        "create policy only_using on root_no_with_check for all to nexus_app using (" + ROOT + ")");
    sql.add(
        "create policy everything on root_extra_permissive for select to nexus_app using (true)");
    sql.add("drop policy root_policy_to_public_isolation on root_policy_to_public");
    sql.add(
        "create policy p on root_policy_to_public for all to public using (%s) with check (%s)"
            .formatted(ROOT, ROOT));
    sql.add("drop policy root_condition_not_isolating_isolation on root_condition_not_isolating");
    sql.add(
        "create policy p on root_condition_not_isolating for all to nexus_app"
            + " using (id is not null) with check (id is not null)");
    sql.add("grant update on root_update_granted to nexus_app");
    sql.add("grant delete on root_delete_granted to nexus_app");
    sql.add("grant insert (status) on root_status_insertable to nexus_app");
    sql.add("grant truncate on root_truncate_granted to nexus_app");
    sql.add("grant select on root_granted_to_public to public");
    sql.add("grant select (id) on root_granted_to_lookup to nexus_lookup");

    // Formas que não podem ser produzidas alterando a tabela em conformidade.
    sql.addAll(
        List.of(
            "create table root_with_tenant_id (id uuid primary key, tenant_id uuid not null,"
                + " slug text not null, name text not null)",
            "create table root_composite_key (id uuid not null, slug text not null,"
                + " name text not null, primary key (id, slug))",
            "create table root_other_key (code uuid primary key, id uuid not null unique,"
                + " slug text not null, name text not null)",
            "create table root_text_key (id text primary key, slug text not null,"
                + " name text not null)"));
    for (String name : List.of("root_with_tenant_id", "root_composite_key", "root_other_key")) {
      sql.addAll(protection(name, ROOT));
    }
    // A comparação canônica nem pode ser criada sobre uma coluna de texto.
    sql.addAll(protection("root_text_key", "id = current_setting('app.tenant_id', true)"));

    // Uma tabela restrita à organização que copia a política da raiz, em vez de usar tenant_id.
    sql.add(
        "create table scoped_with_root_policy (tenant_id uuid not null, id uuid not null,"
            + " slug text not null, name text not null, primary key (tenant_id, id))");
    sql.addAll(protection("scoped_with_root_policy", ROOT));

    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      for (String each : sql) {
        statement.execute(each);
      }
    }
  }

  /** A forma exata da raiz do tenant da aplicação, numa tabela de teste. */
  private static List<String> compliantRoot(String name) {
    List<String> sql = new ArrayList<>();
    sql.add(
        ("create table %s (id uuid not null, slug text not null unique, name text not null,"
                + " status text not null default 'ACTIVE', primary key (id))")
            .formatted(name));
    sql.addAll(protection(name, ROOT));
    return sql;
  }

  private static List<String> protection(String name, String expression) {
    return List.of(
        "alter table %s enable row level security".formatted(name),
        "alter table %s force row level security".formatted(name),
        "create policy %s_isolation on %s for all to nexus_app using (%s) with check (%s)"
            .formatted(name, name, expression, expression),
        "grant select on %s to nexus_app".formatted(name),
        "grant insert (id, slug, name) on %s to nexus_app".formatted(name));
  }

  @Test
  void everyDeviationFromTheTenantRootShapeIsReportedAndTheCompliantRootIsNot()
      throws SQLException {
    Map<String, Set<Rule>> expected = new LinkedHashMap<>();
    expected.put("root_compliant", Set.of());
    expected.put("root_not_enabled", Set.of(RLS_NOT_ENABLED));
    expected.put("root_not_forced", Set.of(RLS_NOT_FORCED));
    expected.put("root_owned_by_lookup", Set.of(OWNER_NOT_MIGRATION_ROLE));
    expected.put("root_with_tenant_id", Set.of(TENANT_ROOT_WITH_TENANT_ID));
    expected.put("root_composite_key", Set.of(TENANT_ROOT_KEY_NOT_ID));
    expected.put("root_other_key", Set.of(TENANT_ROOT_KEY_NOT_ID));
    expected.put("root_text_key", Set.of(TENANT_ROOT_KEY_NOT_ID, NON_CANONICAL_TENANT_POLICY));
    expected.put("root_no_policy", Set.of(MISSING_TENANT_POLICY));
    expected.put("root_no_with_check", Set.of(NON_CANONICAL_TENANT_POLICY));
    expected.put("root_extra_permissive", Set.of(NON_CANONICAL_TENANT_POLICY));
    expected.put("root_policy_to_public", Set.of(NON_CANONICAL_TENANT_POLICY));
    expected.put("root_condition_not_isolating", Set.of(NON_CANONICAL_TENANT_POLICY));
    expected.put("root_update_granted", Set.of(RUNTIME_PRIVILEGE_NOT_ALLOWED));
    expected.put("root_delete_granted", Set.of(RUNTIME_PRIVILEGE_NOT_ALLOWED));
    expected.put("root_status_insertable", Set.of(RUNTIME_PRIVILEGE_NOT_ALLOWED));
    expected.put("root_truncate_granted", Set.of(RUNTIME_PRIVILEGE_NOT_ALLOWED));
    expected.put("root_granted_to_public", Set.of(PRIVILEGE_GRANTED_TO_PUBLIC));
    expected.put("root_granted_to_lookup", Set.of(PRIVILEGE_FOR_UNEXPECTED_ROLE));

    Map<String, Set<Rule>> reported = new LinkedHashMap<>();
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      for (String table : expected.keySet()) {
        reported.put(table, rulesOf(connection, table, Set.of()));
      }
    }

    assertThat(reported).containsExactlyEntriesOf(expected);
  }

  /**
   * A raiz do tenant nunca pode ser também global: a conferência das globais não exigiria a
   * política dela.
   */
  @Test
  void aRootThatIsAlsoDeclaredGlobalIsReported() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(rulesOf(connection, "root_declared_global", Set.of("root_declared_global")))
          .containsExactly(TENANT_ROOT_DECLARED_GLOBAL);
    }
  }

  /**
   * Uma declaração que não corresponde mais ao schema é uma violação, e não uma aprovação calada.
   */
  @Test
  void aDeclaredRootThatDoesNotExistIsReported() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(rulesOf(connection, "absent_root", Set.of())).containsExactly(TENANT_ROOT_MISSING);
    }
  }

  /**
   * A exceção é nominal: com {@code root_compliant} declarada, uma tabela idêntica continua sendo
   * uma global não declarada, e uma tabela restrita à organização não pode tomar emprestada a
   * política da raiz.
   */
  @Test
  void onlyTheDeclaredTableMayUseTheTenantRootException() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      List<Violation> violations =
          TenantIsolationCatalog.violations(
              connection,
              SCHEMA,
              Set.of(),
              ApprovedLookupAccess.NONE,
              new TenantRootDeclaration("root_compliant", ROOT_GRANTS));

      assertThat(rulesOf(violations, "root_compliant")).isEmpty();
      assertThat(rulesOf(violations, "second_root")).containsExactly(UNDECLARED_GLOBAL_TABLE);
      assertThat(rulesOf(violations, "scoped_with_root_policy"))
          .containsExactly(NON_CANONICAL_TENANT_POLICY);
    }
  }

  /**
   * A {@code tenants} da aplicação só passa porque está declarada: sem a declaração, o mesmo
   * catálogo a aponta, e declará-la como global também é apontado.
   */
  @Test
  void theApplicationTenantsTableIsAcceptedOnlyThroughItsDeclaration() throws SQLException {
    Set<String> global = GlobalTableDeclaration.APPLICATION.keySet();
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              rulesOf(
                  TenantIsolationCatalog.violations(
                      connection, "public", global, ApprovedLookupAccess.APPLICATION),
                  "tenants"))
          .containsExactly(UNDECLARED_GLOBAL_TABLE);

      Set<String> globalWithTenants = new HashSet<>(global);
      globalWithTenants.add("tenants");
      assertThat(
              rulesOf(
                  TenantIsolationCatalog.violations(
                      connection,
                      "public",
                      globalWithTenants,
                      ApprovedLookupAccess.APPLICATION,
                      TenantRootDeclaration.APPLICATION),
                  "tenants"))
          .containsExactly(TENANT_ROOT_DECLARED_GLOBAL);
    }
  }

  private static Set<Rule> rulesOf(Connection connection, String root, Set<String> global)
      throws SQLException {
    return rulesOf(
        TenantIsolationCatalog.violations(
            connection,
            SCHEMA,
            global,
            ApprovedLookupAccess.NONE,
            new TenantRootDeclaration(root, ROOT_GRANTS)),
        root);
  }

  private static Set<Rule> rulesOf(List<Violation> violations, String relation) {
    return violations.stream()
        .filter(violation -> violation.relation().equals(relation))
        .map(Violation::rule)
        .collect(toSet());
  }
}
