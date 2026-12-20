package io.github.guilhermedosantoss.nexus.testsupport;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Supplies the environment an integration test context needs, using the same variable names an
 * operator sets in a real deployment. Nothing in the production configuration is bypassed: the
 * application resolves its placeholders exactly as it does outside the tests.
 */
final class IntegrationTestEnvironment
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  @Override
  public void initialize(ConfigurableApplicationContext applicationContext) {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    TestIdentityProvider identityProvider = TestIdentityProvider.shared();

    TestPropertyValues.of(
            "NEXUS_DB_URL=" + database.jdbcUrl(),
            "NEXUS_DB_APP_USERNAME=" + PostgresTestDatabase.RUNTIME_ROLE,
            "NEXUS_DB_APP_PASSWORD=" + database.runtimePassword(),
            "NEXUS_DB_MIGRATOR_USERNAME=" + PostgresTestDatabase.MIGRATION_ROLE,
            "NEXUS_DB_MIGRATOR_PASSWORD=" + database.migrationPassword(),
            "NEXUS_OIDC_ISSUER_URI=" + TestIdentityProvider.ISSUER,
            "NEXUS_OIDC_JWK_SET_URI=" + identityProvider.jwkSetUri())
        .applyTo(applicationContext);
  }
}
