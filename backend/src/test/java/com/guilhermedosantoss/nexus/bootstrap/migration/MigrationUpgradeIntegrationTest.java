package com.guilhermedosantoss.nexus.bootstrap.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLookupAccess;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog;
import com.guilhermedosantoss.nexus.testsupport.TenantRootDeclaration;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import liquibase.Scope;
import liquibase.command.CommandScope;
import liquibase.command.core.UpdateCountCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * A atualização de um banco que já tem dados, a conferência que o Blueprint exige em {@code main}
 * ({@code FND-14}, BP-QLT-04). Todo outro teste de integração migra um banco vazio, em que um
 * changeset que perde linhas, ou que não pode ser aplicado sobre as que existem, passa sem ser
 * notado.
 *
 * <p>Como a versão anterior é obtida: os changesets só andam para a frente e são imutáveis, então
 * os N primeiros do changelog são o schema da versão que tinha N. A atualização parte de um ponto
 * fixo, o último schema antes das migrations do ciclo de vida da organização, que já tem todo o
 * modelo de dados do produto. É fixo de propósito: uma migration acrescentada depois é aplicada
 * automaticamente sobre os dados carregados ali, sem tocar este teste. O ponto de partida só vale
 * enquanto os changesets aplicados não mudam, o que o segundo teste protege.
 *
 * <p>Uma tabela criada depois do ponto de partida não tem linhas aqui. Uma migration que transforma
 * os dados de uma tabela dessas tem de carregar linhas para ela no próprio ponto de partida, como
 * faz a que dá aos pagamentos existentes a primeira conferência deles ({@code PAY-06}).
 */
@Tag("integration")
class MigrationUpgradeIntegrationTest {

  /**
   * O primeiro changeset depois do ponto de partida: o schema antes dele é o que está sendo
   * atualizado.
   */
  private static final String FIRST_CHANGESET_OF_THE_UPGRADE =
      "organizations-platform-operators::nexus";

  /** Os pagamentos existiam antes dele, e nada voltou a perguntar sobre eles. */
  private static final String FIRST_CHANGESET_OF_THE_CHECKS = "payments-checks-table::nexus";

  private static final String BASELINE_DATA = "/db/fixture/migration-upgrade/baseline-data.sql";
  private static final String RELEASED_CHANGESETS = "/db/released-changesets.lock";
  private static final String CATALOG_FINGERPRINT =
      "scripts/operations/sql/catalog-fingerprint.sql";

  private static final String ACTIVE_ORGANIZATION = "b0000000-0000-4000-8000-000000000001";
  private static final String SUSPENDED_ORGANIZATION = "b0000000-0000-4000-8000-000000000002";

  private PostgresTestDatabase database;

  @BeforeEach
  void aNewEnvironment() {
    database = PostgresTestDatabase.provisionedWithoutMigrations();
  }

  @AfterEach
  void discardIt() {
    database.stop();
  }

  /**
   * O job de produção atualiza um banco em uso: antes dele, a aplicação recusa o schema antigo;
   * depois dele, toda linha e todo valor que existia continuam lá, o schema e os privilégios são os
   * de uma instalação nova, a base de isolamento se mantém, e a role de runtime vê uma organização
   * por vez.
   */
  @Test
  void upgradingADatabaseInUseKeepsItsDataItsIsolationAndReachesTheSchemaOfANewInstallation()
      throws Exception {
    List<String> changesets = SchemaCurrencyCheck.expectedChangesets();
    int previous = changesets.indexOf(FIRST_CHANGESET_OF_THE_UPGRADE);
    assertThat(previous).as("starting point present in the changelog").isPositive();
    applyNext(previous);
    loadBaselineData();

    Map<String, List<String>> columns = columnsByTable();
    Map<String, List<String>> before = rows(columns);
    assertThat(before).allSatisfy((table, rows) -> assertThat(rows).as(table).isNotEmpty());
    SchemaCurrencyCheck startupCheck =
        new SchemaCurrencyCheck(JdbcClient.create(runtimeDataSource()));
    // Esse schema é anterior à função pela qual a conferência lê o histórico, então a recusa é a
    // própria falta dela.
    assertThatThrownBy(startupCheck::afterPropertiesSet)
        .as("the application must not start on the schema of the previous version")
        .hasMessageContaining("lookup.missing_changesets");

    DatabaseMigrations.Outcome outcome = migrate(database);

    assertThat(outcome.applied()).isEqualTo(changesets.size() - previous);
    assertThat(outcome.recorded()).isEqualTo(changesets.size());
    // Só as colunas da versão anterior: uma migration pode acrescentar colunas, nunca mudar o que
    // estava lá. Uma que precise reescrever um valor o declara aqui, tabela por tabela.
    assertThat(rows(columns)).isEqualTo(before);
    assertThat(
            query(
                "select status, suspension_reason, suspended_at is not null from public.tenants order by slug"))
        .as("the suspension without a recorded reason is completed, the active one untouched")
        .containsExactly("ACTIVE|null|f", "SUSPENDED|UNRECORDED|t");
    assertThat(query("select distinct actor_kind from public.audit_events"))
        .containsExactly("IDENTITY");
    assertThat(query("select conname from pg_constraint where not convalidated"))
        .as("constraints that some migration created and never checked against the existing rows")
        .isEmpty();

    startupCheck.afterPropertiesSet();
    try (Connection migrator = database.connectAsMigrationRole()) {
      assertThat(
              TenantIsolationCatalog.violations(
                  migrator,
                  "public",
                  GlobalTableDeclaration.APPLICATION.keySet(),
                  ApprovedLookupAccess.APPLICATION,
                  TenantRootDeclaration.APPLICATION))
          .isEmpty();
    }
    assertThat(catalogFingerprint(database)).isEqualTo(catalogFingerprintOfANewInstallation());

    assertThat(projectsSeenBy(ACTIVE_ORGANIZATION))
        .containsExactly("Projeto Arquivado", "Projeto Ativo");
    assertThat(projectsSeenBy(SUSPENDED_ORGANIZATION)).containsExactly("Projeto da Suspensa");
    assertThat(projectsSeenBy("")).as("no tenant context, no rows").isEmpty();
  }

  /**
   * Os pagamentos feitos antes de existir a reconciliação também são consultados, ou um dinheiro
   * que ninguém procura continuaria sem ser visto. Todos ficam devidos de uma vez, e a aplicação
   * decide de que cada um ainda precisa, menos os confirmados: sobre esses não há nada a descobrir.
   */
  @Test
  void paymentsThatAlreadyExistedReceiveTheirFirstCheck() throws Exception {
    List<String> changesets = SchemaCurrencyCheck.expectedChangesets();
    int previous = changesets.indexOf(FIRST_CHANGESET_OF_THE_UPGRADE);
    applyNext(previous);
    loadBaselineData();
    applyNext(changesets.indexOf(FIRST_CHANGESET_OF_THE_CHECKS) - previous);
    String payment =
        """
        insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,
            amount_cents, currency, method, status, provider, provider_reference, idempotency_key,
            payload_hash, confirmed_at)
        select tenant_id, gen_random_uuid(), identity_id, 'PRO', 30, 4990, 'BRL', 'CREDIT_CARD',
               '%1$s', 'SIMULATED', 'upgrade-%1$s', 'upgrade-%1$s-0000', repeat('0', 64),
               case when '%1$s' = 'CONFIRMED' then now() end
          from public.memberships where tenant_id = '%2$s' limit 1
        """;
    try (Connection admin = database.connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      for (String status : List.of("PROCESSING", "CONFIRMED", "CANCELED")) {
        assertThat(statement.executeUpdate(payment.formatted(status, ACTIVE_ORGANIZATION)))
            .isEqualTo(1);
      }
      assertThat(statement.executeUpdate(payment.formatted("CREATED", SUSPENDED_ORGANIZATION)))
          .isEqualTo(1);
    }

    migrate(database);

    assertThat(
            query(
                """
                select p.status, c.checked_at is null, c.next_check_at <= now()
                  from public.payments p
                  left join public.payment_checks c
                    on (c.tenant_id, c.payment_id) = (p.tenant_id, p.id)
                 order by 1
                """))
        .containsExactly("CANCELED|t|t", "CONFIRMED|t|null", "CREATED|t|t", "PROCESSING|t|t");
    assertThat(
            query(
                """
                select relname, relrowsecurity, relforcerowsecurity from pg_class
                 where relname in ('payments', 'payment_checks') order by 1
                """))
        .as("the copy needed the owner to see the rows, and only while it lasted")
        .containsExactly("payment_checks|t|t", "payments|t|t");
  }

  /**
   * Os changesets são imutáveis depois de publicados: o Liquibase identifica um pelo id, pelo autor
   * e pelo arquivo e recusa um banco cujo checksum registrado difere, então uma edição, uma
   * renomeação ou uma troca de ordem quebra todo banco existente, enquanto um vazio continua
   * migrando. A lista versionada guarda o que foi publicado. Um changeset novo acrescenta a linha
   * dele, que a mensagem de falha imprime; uma diferença numa linha existente significa que um
   * changeset publicado foi mudado e tem de ser desfeito, nunca registrado de novo.
   */
  @Test
  void releasedChangesetsAreNeverEditedMovedOrReordered() throws Exception {
    migrate(database);

    List<String> packaged =
        query(
            "select id, author, filename, md5sum from public.databasechangelog order by orderexecuted");
    List<String> released =
        resource(RELEASED_CHANGESETS)
            .lines()
            .filter(line -> !line.isBlank() && !line.startsWith("#"))
            .toList();

    assertThat(packaged)
        .as(
            "released changesets, unchanged and in order (a new one is appended to %s)",
            RELEASED_CHANGESETS)
        .containsExactlyElementsOf(released);
  }

  /** Aplica os próximos {@code count} changesets: o schema da versão que os tinha. */
  private void applyNext(int count) throws Exception {
    try (Connection connection = database.connectAsMigrationRole()) {
      Database target =
          DatabaseFactory.getInstance()
              .findCorrectDatabaseImplementation(new JdbcConnection(connection));
      Scope.child(
          Map.of(
              Scope.Attr.resourceAccessor.name(),
              new ClassLoaderResourceAccessor(),
              "liquibase.analytics.enabled",
              false),
          () ->
              new CommandScope(UpdateCountCommandStep.COMMAND_NAME)
                  .addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, target)
                  .addArgumentValue(
                      UpdateCountCommandStep.CHANGELOG_FILE_ARG, DatabaseMigrations.CHANGELOG)
                  .addArgumentValue(UpdateCountCommandStep.COUNT_ARG, count)
                  .execute());
    }
  }

  private static DatabaseMigrations.Outcome migrate(PostgresTestDatabase target) {
    return DatabaseMigrations.apply(
        target.jdbcUrl(),
        PostgresTestDatabase.MIGRATION_ROLE,
        target.migrationPassword(),
        DatabaseMigrations.CHANGELOG);
  }

  private void loadBaselineData() throws SQLException, IOException {
    try (Connection admin = database.connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      statement.execute(resource(BASELINE_DATA));
    }
  }

  /** As colunas de toda tabela da aplicação, sem as de controle do próprio Liquibase. */
  private Map<String, List<String>> columnsByTable() throws SQLException {
    Map<String, List<String>> columns = new LinkedHashMap<>();
    for (String row :
        query(
            """
            select table_name, column_name from information_schema.columns
             where table_schema = 'public' and table_name not like 'databasechangelog%'
             order by table_name, ordinal_position
            """)) {
      String[] parts = row.split("\\|");
      columns.computeIfAbsent(parts[0], table -> new ArrayList<>()).add(parts[1]);
    }
    return columns;
  }

  /** O conteúdo inteiro das colunas dadas, um documento JSON por linha, numa ordem estável. */
  private Map<String, List<String>> rows(Map<String, List<String>> columnsByTable)
      throws SQLException {
    Map<String, List<String>> rows = new LinkedHashMap<>();
    for (Map.Entry<String, List<String>> table : columnsByTable.entrySet()) {
      rows.put(
          table.getKey(),
          query(
              "select to_jsonb(r)::text from (select %s from public.%s) r order by 1"
                  .formatted(String.join(", ", table.getValue()), table.getKey())));
    }
    return rows;
  }

  private static String catalogFingerprintOfANewInstallation() throws SQLException {
    PostgresTestDatabase fresh = PostgresTestDatabase.provisionedWithoutMigrations();
    try {
      migrate(fresh);
      return catalogFingerprint(fresh);
    } finally {
      fresh.stop();
    }
  }

  /**
   * Os fatos do catálogo que o procedimento de recuperação compara (VAL-03), lidos com a mesma
   * consulta.
   */
  private static String catalogFingerprint(PostgresTestDatabase target) throws SQLException {
    try (Connection admin = target.connectAsSuperuser()) {
      return String.join("\n", query(admin, RepositoryFiles.read(CATALOG_FINGERPRINT)));
    }
  }

  /** Lê pela role de runtime com o tenant ligado como a aplicação o liga. */
  private List<String> projectsSeenBy(String tenantId) throws SQLException {
    try (Connection runtime =
        DriverManager.getConnection(
            database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword())) {
      runtime.setAutoCommit(false);
      try (var bind = runtime.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
        bind.setString(1, tenantId);
        bind.execute();
      }
      return query(runtime, "select name from public.projects order by name");
    }
  }

  private DriverManagerDataSource runtimeDataSource() {
    return new DriverManagerDataSource(
        database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword());
  }

  private List<String> query(String sql) throws SQLException {
    try (Connection admin = database.connectAsSuperuser()) {
      return query(admin, sql);
    }
  }

  private static List<String> query(Connection connection, String sql) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(sql)) {
      int width = result.getMetaData().getColumnCount();
      List<String> rows = new ArrayList<>();
      while (result.next()) {
        List<String> values = new ArrayList<>();
        for (int column = 1; column <= width; column++) {
          values.add(String.valueOf(result.getString(column)));
        }
        rows.add(String.join("|", values));
      }
      return rows;
    }
  }

  private static String resource(String path) throws IOException {
    try (InputStream stream = MigrationUpgradeIntegrationTest.class.getResourceAsStream(path)) {
      assertThat(stream).as(path).isNotNull();
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
