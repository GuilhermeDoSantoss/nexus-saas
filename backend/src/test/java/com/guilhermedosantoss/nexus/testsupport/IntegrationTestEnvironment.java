package com.guilhermedosantoss.nexus.testsupport;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Supplies the environment an integration test context needs, using the same variable names an
 * operator sets in a real deployment. Nothing in the production configuration is bypassed: the
 * application resolves its placeholders exactly as it does outside the tests. As in production, the
 * application receives the runtime credential only: the shared database was migrated beforehand by
 * the migration job's own code ({@link PostgresTestDatabase}), never by the application (GOV-36).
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
            "NEXUS_OIDC_ISSUER_URI=" + TestIdentityProvider.ISSUER,
            "NEXUS_OIDC_JWK_SET_URI=" + identityProvider.jwkSetUri(),
            "NEXUS_OIDC_TOKEN_URI=" + identityProvider.tokenUri(),
            "NEXUS_BFF_CLIENT_SECRET=" + TestIdentityProvider.BFF_CLIENT_SECRET,
            // Never resolved: the test plays the browser and calls the application directly. The
            // redirect URI only has to be the same in the authorization and token requests.
            "NEXUS_PUBLIC_BASE_URL=" + BrowserSession.PUBLIC_BASE_URL,
            // A stand-in for the frontend's build output (src/test/resources/web-fixture), so the
            // backend suites do not depend on Node. As in a deployment, the application reads the
            // pages from wherever this variable points.
            "NEXUS_WEB_ROOT=classpath:/web-fixture/")
        .applyTo(applicationContext);
  }
}
