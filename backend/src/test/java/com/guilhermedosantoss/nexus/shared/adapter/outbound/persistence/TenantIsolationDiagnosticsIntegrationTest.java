package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * O diagnóstico que quem opera executa quando suspeita que uma organização viu dados de outra
 * ({@code ISO-05}), lido do próprio arquivo e executado como está escrito.
 *
 * <p>Por que existe: o arquivo descreve o que é um banco saudável, e cada migration de segurança
 * muda isso. Sem ninguém executá-lo, ele passou a acusar um banco íntegro e a não olhar para as
 * roles criadas depois dele. Um diagnóstico errado custa mais no meio de um incidente do que a sua
 * ausência. Aqui, uma migration que muda o estado saudável reprova o build até que o arquivo a
 * acompanhe, e cada bloco prova que enxerga o defeito que promete enxergar.
 */
@Tag("integration")
class TenantIsolationDiagnosticsIntegrationTest {

  private static final String DIAGNOSTICS =
      "infra/postgres/diagnostics/tenant-isolation-checks.sql";
  private static final Pattern BLOCK =
      Pattern.compile(
          "^\\\\echo ==== (\\d+)\\. .*\\((expected: no row|to be read by a person)\\)$");

  /** Em um banco recém-migrado, nenhum bloco decisivo encontra nada. */
  @Test
  void aHealthyDatabaseHasNothingToReport() throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      for (Map.Entry<Integer, String> check : checks().entrySet()) {
        assertThat(rows(administrator, check.getValue())).as("block " + check.getKey()).isEmpty();
      }
    }
  }

  /** O inventário também precisa executar: é dele que parte quem investiga. */
  @Test
  void theInventoryListsEveryRolePolicyAndFunction() throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      Map<Integer, String> blocks = blocks("to be read by a person");

      assertThat(blocks).containsOnlyKeys(8, 9, 10, 11);
      assertThat(rows(administrator, blocks.get(9)))
          .anyMatch(row -> row.startsWith("nexus_app t {}"))
          .anyMatch(row -> row.startsWith("nexus_payment_operations f {}"));
      assertThat(rows(administrator, blocks.get(10)))
          .anyMatch(row -> row.startsWith("projects projects_tenant_isolation"));
      assertThat(rows(administrator, blocks.get(11)))
          .contains("lookup.memberships_of_principal(text,text) nexus_lookup {nexus_app}");
    }
  }

  /**
   * Cada defeito é provocado em uma transação que o teste desfaz, então nenhum outro teste o vê. Só
   * o bloco que promete encontrá-lo o encontra: um defeito acusado em vários lugares mandaria quem
   * investiga para o lugar errado.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("defects")
  void eachDefectIsReportedByItsBlock(String defect, int block, String sql) throws SQLException {
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      administrator.setAutoCommit(false);
      try (Statement statement = administrator.createStatement()) {
        statement.execute("set local lock_timeout = '5s'");
        statement.execute(sql);

        for (Map.Entry<Integer, String> check : checks().entrySet()) {
          List<String> found = rows(administrator, check.getValue());
          if (check.getKey() == block) {
            assertThat(found).as(defect).hasSize(1);
          } else {
            assertThat(found).as("block " + check.getKey() + " on " + defect).isEmpty();
          }
        }
      } finally {
        administrator.rollback();
      }
    }
  }

  static Stream<Arguments> defects() {
    String protectedTable =
        "create table public.leak (id uuid, tenant_id uuid);"
            + " alter table public.leak enable row level security;";
    String tenant = "nullif(current_setting('app.tenant_id', true), '')::uuid";
    String forced = protectedTable + " alter table public.leak force row level security;";
    String isolated =
        forced
            + " create policy leak_isolation on public.leak to nexus_app using (tenant_id = "
            + tenant
            + ") with check (tenant_id = "
            + tenant
            + ");";
    String function =
        "create function lookup.leak() returns bigint language sql stable security definer"
            + " %s as 'select count(*) from public.projects';"
            + " alter function lookup.leak() owner to %s;"
            + " %s;";
    String pinned = "set search_path = pg_catalog, pg_temp";
    String closed = "revoke all on function lookup.leak() from public";
    return Stream.of(
        Arguments.of("a role da aplicação ignora RLS", 1, "alter role nexus_app bypassrls"),
        Arguments.of(
            "a dona das funções de operação ignora RLS",
            1,
            "alter role nexus_payment_operations bypassrls"),
        Arguments.of("a dona dos lookups entra com login", 1, "alter role nexus_lookup login"),
        Arguments.of(
            "o login de um operador é superusuário",
            1,
            "create role leak_operator login superuser in role nexus_platform_operator"),
        Arguments.of(
            "a role da aplicação assume a dona dos lookups", 2, "grant nexus_lookup to nexus_app"),
        Arguments.of(
            "a role da aplicação entra no grupo de operadores",
            2,
            "grant nexus_payment_operator to nexus_app"),
        Arguments.of(
            "o job de migração herda a dona dos lookups",
            2,
            "grant nexus_lookup to nexus_migrator with inherit true"),
        Arguments.of(
            "a sessão já nasce com um tenant",
            3,
            "alter role nexus_app set app.tenant_id = '00000000-0000-4000-8000-000000000000'"),
        Arguments.of("tabela sem RLS", 4, "create table public.leak (id uuid, tenant_id uuid)"),
        Arguments.of("tabela sem tenant_id e sem RLS", 4, "create table public.leak (id uuid)"),
        Arguments.of(
            "tabela sem FORCE",
            4,
            isolated + " alter table public.leak no force row level security"),
        Arguments.of("tabela sem policy", 4, forced),
        Arguments.of(
            "policy larga ao lado da correta",
            5,
            isolated
                + " create policy leak_wide on public.leak for select to nexus_app using (true)"),
        Arguments.of(
            "policy para PUBLIC",
            5,
            isolated + " create policy leak_public on public.leak for select using (true)"),
        Arguments.of(
            "policy sem predicado de leitura",
            5,
            isolated
                + " create policy leak_unread on public.leak to nexus_app with check (tenant_id = "
                + tenant
                + ")"),
        Arguments.of(
            "outra coluna no lugar do tenant",
            5,
            forced
                + " create policy leak_column on public.leak to nexus_app using (id = "
                + tenant
                + ") with check (id = "
                + tenant
                + ")"),
        Arguments.of(
            "função restrita que qualquer um executa",
            6,
            function.formatted(pinned, "nexus_lookup", "select 1")),
        Arguments.of(
            "função restrita com search_path de quem chama",
            6,
            function.formatted("", "nexus_lookup", closed)),
        Arguments.of(
            "função restrita de uma dona não aprovada",
            6,
            function.formatted(pinned, "nexus_migrator", closed)),
        Arguments.of(
            "a aplicação executa uma função de operação",
            6,
            "grant execute on function public.organization_lifecycle_status(uuid) to nexus_app"),
        Arguments.of(
            "a role da aplicação é dona de uma tabela",
            7,
            isolated + " alter table public.leak owner to nexus_app"));
  }

  /** Os blocos decisivos: em um banco íntegro, nenhum deles devolve linha. */
  private static Map<Integer, String> checks() {
    Map<Integer, String> checks = blocks("expected: no row");
    assertThat(checks).containsOnlyKeys(1, 2, 3, 4, 5, 6, 7);
    return checks;
  }

  /** Os comandos do arquivo por número de bloco, só os do tipo pedido. */
  private static Map<Integer, String> blocks(String kind) {
    Map<Integer, StringBuilder> found = new LinkedHashMap<>();
    StringBuilder current = null;
    for (String line : RepositoryFiles.read(DIAGNOSTICS).split("\n")) {
      Matcher title = BLOCK.matcher(line);
      if (line.startsWith("\\echo")) {
        assertThat(title.matches()).as("the title states the healthy result: " + line).isTrue();
        current = title.group(2).equals(kind) ? new StringBuilder() : null;
        if (current != null) {
          found.put(Integer.valueOf(title.group(1)), current);
        }
      } else if (current != null) {
        current.append(line).append('\n');
      }
    }
    Map<Integer, String> blocks = new LinkedHashMap<>();
    found.forEach((number, sql) -> blocks.put(number, sql.toString()));
    return blocks;
  }

  /**
   * As linhas de um bloco, sem os objetos de cenário das outras suítes. Elas criam no mesmo banco,
   * em schemas próprios, tabelas e funções defeituosas de propósito, que não existem em um banco
   * que alguém opere. Por isso todo bloco decisivo sobre objetos tem o schema como primeira coluna:
   * sem ela, o resultado dependeria de quais classes rodaram antes.
   */
  private static List<String> rows(Connection connection, String sql) throws SQLException {
    Set<String> fixtures = PostgresTestDatabase.shared().fixtureSchemas();
    List<String> rows = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(sql)) {
      int columns = result.getMetaData().getColumnCount();
      while (result.next()) {
        if (result.getMetaData().getColumnName(1).equals("schema")
            && fixtures.contains(result.getString(1))) {
          continue;
        }
        List<String> values = new ArrayList<>();
        for (int column = 1; column <= columns; column++) {
          values.add(result.getString(column));
        }
        rows.add(String.join(" ", values));
      }
    }
    return rows;
  }
}
