package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.bootstrap.migration.DatabaseMigrations;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * O PostgreSQL real, dividido por todos os testes de integração da JVM.
 *
 * <p>O contêiner é preparado com o mesmo script de roles do ambiente local ({@code
 * infra/postgres/init}), então os testes exercitam o modelo de privilégios de produção: as
 * migrations rodam como a role de migrations, e a aplicação se conecta como a role de runtime. Um
 * teste que se conectasse como o dono das tabelas não exercitaria a Row-Level Security e não
 * provaria nada sobre isolamento.
 */
public final class PostgresTestDatabase {

  /** Tem de ser a imagem fixada no compose.yaml; InfrastructureImagePinningTest cobra isso. */
  public static final String IMAGE =
      "postgres:17.12-alpine@sha256:84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325";

  public static final String MIGRATION_ROLE = "nexus_migrator";
  public static final String RUNTIME_ROLE = "nexus_app";
  public static final String LOOKUP_ROLE = "nexus_lookup";
  public static final String PROFILE_WRITER_ROLE = "nexus_profile_writer";

  private static final String ROLE_PROVISIONING_SCRIPT =
      "infra/postgres/init/10-provision-roles.sh";
  private static final int EXECUTABLE_FILE_MODE = 0755;

  private final PostgreSQLContainer container;
  private final Set<String> fixtureSchemas = ConcurrentHashMap.newKeySet();
  private final String migrationPassword;
  private final String runtimePassword;

  private PostgresTestDatabase(
      PostgreSQLContainer container, String migrationPassword, String runtimePassword) {
    this.container = container;
    this.migrationPassword = migrationPassword;
    this.runtimePassword = runtimePassword;
  }

  /** Inicia o contêiner no primeiro uso; o Testcontainers o remove quando a JVM termina. */
  public static PostgresTestDatabase shared() {
    return Holder.INSTANCE;
  }

  /**
   * Um cluster novo, preparado exatamente como um ambiente novo (roles e schemas), mas sem
   * migration nenhuma aplicada: para os testes do próprio job de migração (GOV-36). Quem chama o
   * para com {@link #stop()}; nunca é o banco compartilhado.
   */
  public static PostgresTestDatabase provisionedWithoutMigrations() {
    return provision();
  }

  /** Para um banco obtido de {@link #provisionedWithoutMigrations()}. */
  public void stop() {
    if (this == Holder.INSTANCE) {
      throw new IllegalStateException("The shared database lives until the JVM exits");
    }
    container.stop();
  }

  public String jdbcUrl() {
    return container.getJdbcUrl();
  }

  /** URL JDBC de outro banco do mesmo cluster (por exemplo, o de manutenção). */
  public String jdbcUrlForDatabase(String database) {
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(container.getHost(), container.getMappedPort(5432), database);
  }

  public String migrationPassword() {
    return migrationPassword;
  }

  public String runtimePassword() {
    return runtimePassword;
  }

  /**
   * Abre uma conexão como a role de migrations. Só para conferências que a role de runtime, de
   * propósito, não consegue fazer (por exemplo, ler o histórico das migrations).
   */
  public Connection connectAsMigrationRole() throws SQLException {
    return DriverManager.getConnection(jdbcUrl(), MIGRATION_ROLE, migrationPassword);
  }

  /**
   * Abre uma conexão como o superusuário do contêiner, que contorna a Row-Level Security e toda
   * conferência de privilégio.
   *
   * <p>Serve a três propósitos que role nenhuma da aplicação atende: preparar dados em tabelas sob
   * {@code FORCE ROW LEVEL SECURITY} sem passar pelos casos de uso de produção; ler de volta o que
   * foi gravado, sem depender do código testado; e montar, numa transação que o teste desfaz, um
   * estado do banco quebrado de propósito. Nunca para uma afirmação sobre o que uma role da
   * aplicação consegue fazer.
   */
  public Connection connectAsSuperuser() throws SQLException {
    return DriverManager.getConnection(jdbcUrl(), container.getUsername(), container.getPassword());
  }

  /**
   * Cria um schema para exemplos de teste, com a role de migrations como dona e uso liberado para a
   * role de runtime, exatamente como o script de preparação faz com {@code public}.
   *
   * <p>Precisa do superusuário do contêiner de propósito: a role de migrations não tem {@code
   * CREATE} no banco, e conceder um só para os testes os faria rodar sob um modelo de privilégios
   * mais fraco que o de produção. Os exemplos ficam fora de {@code public} para a conferência do
   * catálogo do schema da aplicação nunca os ver, e para exemplos quebrados de propósito poderem
   * provar que as conferências detectam o que dizem detectar.
   */
  public void createFixtureSchema(String schema) throws SQLException {
    if (!schema.matches("fixture_[a-z_]+")) {
      throw new IllegalArgumentException("Fixture schemas are named fixture_<purpose>: " + schema);
    }
    // Registrado antes de o schema existir, então uma conferência que lista as relações primeiro e
    // lê este conjunto depois nunca confunde um exemplo sendo criado ao mesmo tempo com um schema
    // da aplicação.
    fixtureSchemas.add(schema);
    try (Connection connection = connectAsSuperuser();
        java.sql.Statement statement = connection.createStatement()) {
      statement.execute(
          "create schema if not exists %s authorization %s".formatted(schema, MIGRATION_ROLE));
      statement.execute("grant usage on schema %s to %s".formatted(schema, RUNTIME_ROLE));
    }
  }

  /**
   * Os schemas criados por {@link #createFixtureSchema} nesta JVM, e só eles.
   *
   * <p>A conferência de que nenhuma relação da aplicação fica fora dos schemas verificados exclui
   * exatamente estes nomes. Excluir todo nome que pareça de exemplo deixaria uma migration esconder
   * uma tabela das conferências de isolamento chamando o schema dela de {@code fixture_something}.
   */
  public Set<String> fixtureSchemas() {
    return Set.copyOf(fixtureSchemas);
  }

  private static PostgresTestDatabase start() {
    PostgresTestDatabase database = provision();
    // Migrado uma vez por JVM pelo próprio código do job de migração, como a role de migrations,
    // antes de qualquer contexto da aplicação iniciar: a aplicação nunca migra (GOV-36).
    DatabaseMigrations.apply(
        database.jdbcUrl(),
        MIGRATION_ROLE,
        database.migrationPassword,
        DatabaseMigrations.CHANGELOG);
    return database;
  }

  private static PostgresTestDatabase provision() {
    // As credenciais são geradas por JVM: nada reaproveitável é gravado no repositório.
    String migrationPassword = randomSecret();
    String runtimePassword = randomSecret();
    Path provisioningScript = RepositoryFiles.resolve(ROLE_PROVISIONING_SCRIPT);

    PostgreSQLContainer container =
        new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("nexus")
            .withUsername("postgres")
            .withPassword(randomSecret())
            .withEnv("NEXUS_DB_MIGRATOR_PASSWORD", migrationPassword)
            .withEnv("NEXUS_DB_APP_PASSWORD", runtimePassword)
            .withCopyFileToContainer(
                MountableFile.forHostPath(provisioningScript, EXECUTABLE_FILE_MODE),
                "/docker-entrypoint-initdb.d/10-provision-roles.sh");
    container.start();
    return new PostgresTestDatabase(container, migrationPassword, runtimePassword);
  }

  private static String randomSecret() {
    byte[] bytes = new byte[24];
    new SecureRandom().nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }

  /**
   * Classe que guarda a instância e só é carregada no primeiro uso: início tardio e seguro entre
   * threads, sem lock explícito.
   */
  private static final class Holder {
    private static final PostgresTestDatabase INSTANCE = start();
  }
}
