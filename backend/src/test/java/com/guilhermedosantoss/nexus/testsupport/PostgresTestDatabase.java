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
 * Real PostgreSQL shared by every integration test of the JVM.
 *
 * <p>The container is provisioned with the same role script used by the local environment ({@code
 * infra/postgres/init}), so tests exercise the production privilege model: migrations run as the
 * migration role and the application connects as the runtime role. A test that connected as the
 * table owner would not exercise Row-Level Security and would prove nothing about isolation.
 */
public final class PostgresTestDatabase {

  /** Must match the image pinned in compose.yaml; InfrastructureImagePinningTest enforces it. */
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

  /** Starts the container on first use; Testcontainers removes it when the JVM exits. */
  public static PostgresTestDatabase shared() {
    return Holder.INSTANCE;
  }

  /**
   * A new cluster, provisioned exactly like a new environment (roles and schemas) but with no
   * migration applied: for tests of the migration job itself (GOV-36). The caller stops it with
   * {@link #stop()}; it is never the shared database.
   */
  public static PostgresTestDatabase provisionedWithoutMigrations() {
    return provision();
  }

  /** Stops a database obtained from {@link #provisionedWithoutMigrations()}. */
  public void stop() {
    if (this == Holder.INSTANCE) {
      throw new IllegalStateException("The shared database lives until the JVM exits");
    }
    container.stop();
  }

  public String jdbcUrl() {
    return container.getJdbcUrl();
  }

  /** JDBC URL of another database of the same cluster (for example the maintenance database). */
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
   * Opens a connection as the migration role. Only for assertions the runtime role is deliberately
   * unable to make (for example reading the migration history).
   */
  public Connection connectAsMigrationRole() throws SQLException {
    return DriverManager.getConnection(jdbcUrl(), MIGRATION_ROLE, migrationPassword);
  }

  /**
   * Opens a connection as the container superuser, which bypasses Row-Level Security and every
   * privilege check.
   *
   * <p>Only for two purposes that no application role can serve: seeding fixture rows into tables
   * under {@code FORCE ROW LEVEL SECURITY} that no role may write without a tenant (the role that
   * writes them in production does not exist yet), and building a deliberately broken database-wide
   * state inside a transaction the test rolls back. Never for an assertion about what an
   * application role can do.
   */
  public Connection connectAsSuperuser() throws SQLException {
    return DriverManager.getConnection(jdbcUrl(), container.getUsername(), container.getPassword());
  }

  /**
   * Creates a schema for test fixtures, owned by the migration role and usable by the runtime role,
   * exactly as the provisioning script prepares {@code public}.
   *
   * <p>Needs the container superuser on purpose: the migration role has no {@code CREATE} on the
   * database, and granting it one only for tests would make the tests run under a weaker privilege
   * model than production. Fixtures live outside {@code public} so that the catalog conformance
   * test of the application schema never sees them, and so that deliberately broken fixtures can
   * prove that the conformance checks detect what they claim to detect.
   */
  public void createFixtureSchema(String schema) throws SQLException {
    if (!schema.matches("fixture_[a-z_]+")) {
      throw new IllegalArgumentException("Fixture schemas are named fixture_<purpose>: " + schema);
    }
    // Recorded before the schema exists, so a check that lists relations first and reads this set
    // afterwards never mistakes a fixture being created concurrently for an application schema.
    fixtureSchemas.add(schema);
    try (Connection connection = connectAsSuperuser();
        java.sql.Statement statement = connection.createStatement()) {
      statement.execute(
          "create schema if not exists %s authorization %s".formatted(schema, MIGRATION_ROLE));
      statement.execute("grant usage on schema %s to %s".formatted(schema, RUNTIME_ROLE));
    }
  }

  /**
   * The schemas created by {@link #createFixtureSchema} in this JVM, and only those.
   *
   * <p>The check that no application relation lives outside the verified schemas excludes exactly
   * these names. Excluding every name that looks like a fixture would let a migration hide a table
   * from the isolation checks by naming its schema {@code fixture_something}.
   */
  public Set<String> fixtureSchemas() {
    return Set.copyOf(fixtureSchemas);
  }

  private static PostgresTestDatabase start() {
    PostgresTestDatabase database = provision();
    // Migrated once per JVM by the migration job's own code, as the migration role, before any
    // application context starts: the application never migrates (GOV-36).
    DatabaseMigrations.apply(
        database.jdbcUrl(),
        MIGRATION_ROLE,
        database.migrationPassword,
        DatabaseMigrations.CHANGELOG);
    return database;
  }

  private static PostgresTestDatabase provision() {
    // Credentials are generated per JVM: nothing reusable is ever written to the repository.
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

  /** Initialization-on-demand holder: thread-safe lazy start without explicit locking. */
  private static final class Holder {
    private static final PostgresTestDatabase INSTANCE = start();
  }
}
