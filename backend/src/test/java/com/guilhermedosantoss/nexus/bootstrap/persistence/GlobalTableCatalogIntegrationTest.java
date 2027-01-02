package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_MISSING;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_OWNER_NOT_MIGRATION_ROLE;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_POLICY_NOT_DECLARED;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_RLS_NOT_ENABLED;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_RLS_NOT_FORCED;
import static com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule.GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Rule;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableCatalog.Violation;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration.RuntimePolicy;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * As tabelas globais do schema migrado, conferidas com as declarações delas ({@code ISO-04}).
 *
 * <p>O primeiro teste confere exatamente o que uma implantação contém: o banco compartilhado já
 * chega com todo changeset aplicado pelo código do job de migração, como a role de migrations. Um
 * changeset que dê à role de runtime uma leitura de {@code identities}, uma escrita de que ela não
 * precisa, uma política que ninguém revisou, ou qualquer coisa a PUBLIC reprova o build aqui,
 * embora nenhuma política por organização pudesse valer para essa tabela.
 *
 * <p>O segundo teste torna o primeiro digno de confiança: uma tabela quebrada de propósito por
 * regra, ao lado de outras em conformidade, e a conferência tem de apontar exatamente as regras
 * esperadas e nada para as que estão em conformidade.
 */
@IntegrationTest
class GlobalTableCatalogIntegrationTest {

  private static final String VIOLATIONS = "fixture_global_table_violations";

  /** A forma de {@code identities}: só de registro para a role de runtime. */
  private static final GlobalTableDeclaration REGISTER_ONLY =
      new GlobalTableDeclaration(
          "fixture",
          Set.of("INSERT(id)", "INSERT(issuer)", "INSERT(subject)"),
          List.of(new RuntimePolicy("a", null, "true")));

  /** A forma de {@code plans}: as colunas do catálogo podem ser lidas, e nada pode ser gravado. */
  private static final GlobalTableDeclaration CATALOG_READ =
      new GlobalTableDeclaration(
          "fixture", Set.of("SELECT(id)"), List.of(new RuntimePolicy("r", "true", null)));

  @Test
  void theMigratedGlobalTablesMatchTheirDeclarations() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      assertThat(
              GlobalTableCatalog.violations(
                  connection,
                  "public",
                  GlobalTableDeclaration.APPLICATION,
                  ApprovedLookupAccess.APPLICATION))
          .isEmpty();
    }
  }

  @Test
  void theCheckReportsEveryKindOfViolationAndNothingForCompliantTables() throws SQLException {
    PostgresTestDatabase.shared().createFixtureSchema(VIOLATIONS);
    Map<String, GlobalTableDeclaration> declared = new HashMap<>();
    List<String> tables =
        List.of(
            "compliant",
            "approved_lookup_read",
            "rls_not_enabled",
            "rls_not_forced",
            "owned_by_lookup",
            "select_granted",
            "granted_to_public",
            "using_true_policy",
            "declared_grant_missing",
            "declared_policy_missing",
            "missing");
    tables.forEach(table -> declared.put(table, REGISTER_ONLY));
    // A forma de plans, declarada fielmente e no lugar, com outro nome: recusada do mesmo jeito.
    declared.put("catalog_shaped", CATALOG_READ);

    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole()) {
      createViolationFixtures(connection);

      Map<String, Set<Rule>> reported =
          GlobalTableCatalog.violations(
                  connection,
                  VIOLATIONS,
                  declared,
                  new ApprovedLookupAccess(Map.of(), Map.of("approved_lookup_read", Set.of("id"))))
              .stream()
              .collect(groupingBy(Violation::table, mapping(Violation::rule, toSet())));

      assertThat(reported)
          .containsExactlyInAnyOrderEntriesOf(
              Map.ofEntries(
                  Map.entry("rls_not_enabled", Set.of(GLOBAL_TABLE_RLS_NOT_ENABLED)),
                  Map.entry("rls_not_forced", Set.of(GLOBAL_TABLE_RLS_NOT_FORCED)),
                  Map.entry("owned_by_lookup", Set.of(GLOBAL_TABLE_OWNER_NOT_MIGRATION_ROLE)),
                  Map.entry("select_granted", Set.of(GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED)),
                  Map.entry("granted_to_public", Set.of(GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED)),
                  Map.entry("using_true_policy", Set.of(GLOBAL_TABLE_POLICY_NOT_DECLARED)),
                  Map.entry("declared_grant_missing", Set.of(GLOBAL_TABLE_DECLARED_ACCESS_MISSING)),
                  Map.entry(
                      "declared_policy_missing", Set.of(GLOBAL_TABLE_DECLARED_ACCESS_MISSING)),
                  Map.entry("missing", Set.of(GLOBAL_TABLE_MISSING)),
                  Map.entry("catalog_shaped", Set.of(GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL))));

      Set<Rule> proven = EnumSet.noneOf(Rule.class);
      reported.values().forEach(proven::addAll);
      assertThat(proven).as("every rule has a fixture").isEqualTo(EnumSet.allOf(Rule.class));
    }
  }

  /**
   * Toda tabela parte da forma em conformidade, só de registro, e se afasta dela do único jeito que
   * o nome dela diz. {@code missing} é declarada e nunca criada.
   */
  private static void createViolationFixtures(Connection connection) throws SQLException {
    List<String> statements = new ArrayList<>();
    statements.add("set search_path = " + VIOLATIONS);
    for (String table :
        List.of(
            "compliant",
            "approved_lookup_read",
            "rls_not_forced",
            "owned_by_lookup",
            "select_granted",
            "granted_to_public",
            "using_true_policy")) {
      statements.addAll(registerOnly(table, true, true, true));
    }
    statements.addAll(registerOnly("rls_not_enabled", false, true, true));
    statements.add("alter table rls_not_enabled force row level security");
    statements.add("alter table rls_not_forced no force row level security");
    statements.add("grant create on schema " + VIOLATIONS + " to nexus_lookup");
    statements.add("alter table owned_by_lookup owner to nexus_lookup");
    statements.add("revoke create on schema " + VIOLATIONS + " from nexus_lookup");
    statements.add("grant select (id) on select_granted to nexus_app");
    statements.add("grant insert (id) on granted_to_public to public");
    statements.add(
        "create policy reads_everything on using_true_policy for select to nexus_app using (true)");
    statements.addAll(registerOnly("declared_grant_missing", true, false, true));
    statements.addAll(registerOnly("declared_policy_missing", true, true, false));
    statements.add("grant select (id) on approved_lookup_read to nexus_lookup");
    statements.add(
        "create policy lookup_read on approved_lookup_read for select to nexus_lookup using (true)");
    statements.add("create table catalog_shaped (id uuid primary key)");
    statements.add("alter table catalog_shaped enable row level security");
    statements.add("alter table catalog_shaped force row level security");
    statements.add("grant select (id) on catalog_shaped to nexus_app");
    statements.add(
        "create policy catalog_read on catalog_shaped for select to nexus_app using (true)");

    try (Statement statement = connection.createStatement()) {
      for (String sql : statements) {
        statement.execute(sql);
      }
    }
  }

  private static List<String> registerOnly(
      String table, boolean enableRls, boolean grantSubject, boolean withPolicy) {
    List<String> statements = new ArrayList<>();
    statements.add(
        "create table %s (id uuid primary key, issuer text not null, subject text not null)"
            .formatted(table));
    if (enableRls) {
      statements.add("alter table %s enable row level security".formatted(table));
      statements.add("alter table %s force row level security".formatted(table));
    }
    statements.add(
        "grant insert (id, issuer%s) on %s to nexus_app"
            .formatted(grantSubject ? ", subject" : "", table));
    if (withPolicy) {
      statements.add(
          "create policy registration on %s for insert to nexus_app with check (true)"
              .formatted(table));
    }
    return statements;
  }
}
