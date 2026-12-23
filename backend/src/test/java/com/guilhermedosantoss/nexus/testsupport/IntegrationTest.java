package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.bootstrap.NexusApplication;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * Full application context over HTTP on a random port, backed by a real PostgreSQL started by
 * Testcontainers.
 *
 * <p>What it starts: the complete Spring context, Liquibase migrations (executed with the migration
 * role) and the runtime connection pool, which connects as the least-privileged runtime role
 * exactly as in production. Tokens are validated against a local JWKS stub, so the real JWT
 * validation path runs without an identity provider container.
 *
 * <p>What it does not start: Keycloak or any external provider.
 *
 * <p>The application clock is a {@link MutableClock} ({@link TestClockConfiguration}): it tells the
 * real time until a test moves it, and a test that moves it resets it afterwards.
 *
 * <p>Tests are tagged {@code integration} and run in the {@code integrationTest} Gradle task. The
 * database container is shared by the whole test JVM; tests must isolate themselves through their
 * own data, never by assuming an empty database.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Tag("integration")
@SpringBootTest(
    classes = {NexusApplication.class, TestClockConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration")
@ContextConfiguration(initializers = IntegrationTestEnvironment.class)
public @interface IntegrationTest {}
