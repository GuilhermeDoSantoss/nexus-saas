import org.gradle.api.tasks.testing.logging.TestExceptionFormat

// Lock the plugin classpath too: a build plugin runs with the same privileges as the build.
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
    dependencies {
        constraints {
            // Security constraint on the BUILD classpath (never shipped in the application): the
            // CycloneDX plugin 3.6.1 brings Guava 33.7.1-jre, affected by CVE-2026-102554 (HIGH).
            // The version catalog is not accessible inside `buildscript {}`, so this is the one
            // version declared outside it. Remove when the plugin depends on a fixed release.
            classpath("com.google.guava:guava:33.7.2-jre")
        }
    }
}

plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spotless)
    alias(libs.plugins.cyclonedx)
}

group = "com.guilhermedosantoss"
version = "0.1.0"

java {
    toolchain {
        // Only the language level is pinned here. The vendor (Eclipse Temurin) is enforced where the
        // JDK is provisioned (CI and container images) so a local build does not need to download one.
        languageVersion = JavaLanguageVersion.of(libs.versions.java.get())
    }
}

// Every resolvable configuration must match gradle.lockfile exactly. STRICT makes a missing or
// stale lock entry a build failure instead of a silent upgrade.
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}

dependencies {
    // Versions come from the Spring Boot BOM through Gradle's native platform support; the
    // io.spring.dependency-management plugin is intentionally not used (one resolution engine only).
    implementation(platform(libs.spring.boot.dependencies))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.actuator)
    // OBS-02/OBS-03: metrics and traces leave the application over OTLP, to the collector of the
    // observability profile; no metrics endpoint is opened on the application itself.
    implementation(libs.spring.boot.starter.opentelemetry)
    implementation(libs.spring.boot.starter.jdbc)
    // Bean Validation of request bodies at the HTTP edge (first validated contract: ORG-02).
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.liquibase)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    // Browser login through the backend-for-frontend (IAM-02): Authorization Code with PKCE, tokens
    // kept in the server-side session and never handed to JavaScript (ADR-004).
    implementation(libs.spring.boot.starter.security.oauth2.client)
    // Compile scope, not runtime only: the tenant transaction runner asks the driver for the state
    // of the transaction (org.postgresql.core) to refuse committing one the server already aborted.
    implementation(libs.postgresql)
    // API-03: the *API interfaces carry OpenAPI annotations; the annotations jar has no dependency.
    implementation(libs.swagger.annotations)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.archunit)
    // API-03: the contract generator runs only in OpenApiContractIntegrationTest, so springdoc,
    // swagger-core and the Jackson 2 they bring never reach the production classpath.
    testImplementation(libs.springdoc.openapi.webmvc.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = libs.versions.java.get().toInt()
    // Warnings are defects waiting to happen in a codebase that guards tenant isolation.
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "512m"
    // Tests locate repository-level files (compose.yaml, Dockerfile) through this property instead
    // of guessing the working directory. Which of those files a task may read is declared per task
    // with readsRepositoryFiles, below.
    systemProperty("nexus.repository-root", rootDir.absolutePath)
    testLogging {
        events("failed", "skipped")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

// Declares the repository files, outside the backend project, that the tests of a task read
// through RepositoryFiles. The declaration is made in the two places that must never disagree:
//
//  - as task inputs. Gradle runs a test task again only when a declared input changed, and the
//    build cache (org.gradle.caching=true, restored by the pipeline) replays a stored "passed"
//    result under the same rule. A file the tests read without declaring it can change while the
//    task is still reported UP-TO-DATE or FROM-CACHE, and the test that reads it never runs;
//  - as a system property, from which RepositoryFiles rejects every path that is not listed. A
//    test that starts reading a new file therefore fails until the file is declared here, instead
//    of silently weakening the gate.
//
// Call it exactly once per test task: a second call would replace the list seen by the tests.
fun Test.readsRepositoryFiles(vararg relativePaths: String) {
    inputs.files(relativePaths.map { rootProject.file(it) })
        .withPropertyName("repositoryFilesReadByTests")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("nexus.repository-inputs", relativePaths.joinToString(","))
}

// `test` = unit and architecture tests: no Docker, safe for the 4 GB reference machine.
tasks.test {
    useJUnitPlatform {
        excludeTags("integration")
    }
    readsRepositoryFiles(
        // InfrastructureImagePinningTest: images, tool versions and pipeline actions stay pinned.
        "compose.yaml",
        "Dockerfile",
        "gradle/wrapper/gradle-wrapper.properties",
        "gradle/libs.versions.toml",
        ".github/workflows/ci.yml",
        ".github/workflows/codeql.yml",
        "versions.lock",
        "scripts/performance/load-test.sh",
        // ProblemCatalogTest: the catalogue integrators read must match the code.
        "docs/api/ERROR_CATALOG.md",
        // KeycloakRealmConfigurationTest: the identity provider grants each client the least.
        "infra/keycloak/realm/nexus-realm.json",
        // AuthorizationEvidenceDocumentTest: the published matrix is the oracle the HTTP suite proves.
        "docs/security/AUTHORIZATION_EVIDENCE.md",
        // AuditActionCatalogDocumentTest: the published action catalog must match the code's.
        "docs/architecture/AUDIT.md",
        // ProductionClasspathTest: the contract generator and Jackson 2 stay test-only.
        "backend/gradle.lockfile",
        // PageContentSecurityPolicyTest: the frontend's development server and the application send
        // the same content security policy for the pages.
        "frontend/content-security-policy.js",
        // ErrorPagesTest: the real error documents carry the mark the application fills in.
        "frontend/not-found.html",
        "frontend/sign-in-failed.html",
        "frontend/unavailable.html",
        // OpenApiExamplesConformanceTest: every example of the contract passes the real validation.
        "openapi/nexus-api.yaml",
        // ObservabilityConfigurationFilesTest: every alert names an existing runbook, and no
        // dashboard or alert query uses a high-cardinality label (OBS-04, OBS-07).
        "infra/observability/prometheus/alerts.yml",
        "infra/observability/grafana/dashboards/nexus-overview.json",
        "infra/observability/grafana/dashboards/nexus-security.json",
        "infra/observability/grafana/dashboards/nexus-database-jvm.json",
        "infra/observability/grafana/dashboards/nexus-business.json",
        "docs/operations/runbooks/environment-startup.md",
        "docs/operations/runbooks/development-environment-recovery.md",
        "docs/operations/runbooks/postgresql-connection-failure.md",
        "docs/operations/runbooks/noisy-neighbor.md",
        "docs/operations/runbooks/authentication-diagnosis.md",
        "docs/operations/runbooks/migration-failure.md",
        "docs/operations/runbooks/payment-without-outcome.md",
        "docs/operations/runbooks/payment-treatment.md",
        "docs/operations/runbooks/observability-stack-failure.md",
    )
}

// `integrationTest` = tests tagged "integration": real PostgreSQL through Testcontainers.
val integrationTest by tasks.registering(Test::class) {
    description = "Runs integration tests against real infrastructure started by Testcontainers."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("integration")
    }
    // PostgresTestDatabase provisions the container with this script: a cached "passed" result
    // must never outlive a change to the privilege model.
    readsRepositoryFiles(
        "infra/postgres/init/10-provision-roles.sh",
        // PlanCatalogIntegrationTest: the pages present the limits the catalog stores.
        "frontend/src/shared/utils/plans.js",
        // MigrationUpgradeIntegrationTest compares an upgraded database with a new installation
        // through the same catalog facts the recovery procedure compares.
        "scripts/operations/sql/catalog-fingerprint.sql",
        // ServicePrincipalLinkIntegrationTest runs the SQL blocks of the runbook verbatim.
        "docs/operations/runbooks/service-principal-link.md",
        // OrganizationSuspensionIntegrationTest: the operator runbook of ORG-04, executed verbatim.
        "docs/operations/runbooks/organization-suspension.md",
        // PaymentTreatmentIntegrationTest: the operator runbook of PAY-06, executed verbatim.
        "docs/operations/runbooks/payment-treatment.md",
        // OpenApiContractIntegrationTest: the versioned contract must be the one the code generates,
        // and every error code it names must be in the catalogue.
        "openapi/nexus-api.yaml",
        "docs/api/ERROR_CATALOG.md",
        // AlertRulesIntegrationTest: the alert rules fire, stay silent and clear as documented, and
        // the configuration of the observability stack is accepted by the versions in compose.yaml.
        "compose.yaml",
        "infra/observability/prometheus/prometheus.yml",
        "infra/observability/prometheus/alerts.yml",
        "infra/observability/prometheus/alerts.test.yml",
        "infra/observability/otel-collector/config.yaml",
    )
    // -PupdateOpenApi makes OpenApiContractIntegrationTest write openapi/nexus-api.yaml instead of
    // comparing it (API-03); the result is reviewed in the pull request like any other change.
    systemProperty("nexus.openapi.update", providers.gradleProperty("updateOpenApi").isPresent.toString())
    shouldRunAfter(tasks.test)
}

tasks.check {
    dependsOn(integrationTest)
}

spotless {
    java {
        target("src/*/java/**/*.java")
        googleJavaFormat(libs.versions.google.java.format.get())
    }
}

tasks.bootJar {
    archiveFileName = "nexus-backend.jar"
}

// Downloads every artifact needed to compile and package the application, and only those.
//
// Why it exists: the image build runs it in a layer that depends on the build definition alone,
// then packages the jar offline. A source-only change therefore reuses the cached jars instead of
// downloading them again from Maven Central, whose rate limit (HTTP 429) used to fail image builds
// (FND-13). `:backend:dependencies` is not enough: it resolves the graph (metadata), not the jars.
//
// Resolution happens when Gradle fingerprints the declared inputs, before the action runs. If the
// bootJar step ever needs an artifact missing from this list, the offline packaging fails loudly
// instead of downloading it silently.
val resolveImageDependencies by tasks.registering {
    description = "Downloads the artifacts that compiling and packaging the application need."
    val classpaths =
        files(
            configurations.compileClasspath,
            configurations.annotationProcessor,
            configurations.runtimeClasspath,
        )
    inputs.files(classpaths).withNormalizer(ClasspathNormalizer::class)
    doLast { logger.lifecycle("Resolved {} artifacts.", classpaths.files.size) }
}

// The migration job (GOV-36) for the host workflow: applies the changelog with the migration role,
// as the `migrate` service of Compose does, before `bootRun` (the application never migrates).
// Reads NEXUS_DB_URL, NEXUS_DB_MIGRATOR_USERNAME and NEXUS_DB_MIGRATOR_PASSWORD from the
// environment (`.env`); the URL defaults to the Compose database published on localhost.
val migrateDatabase by tasks.registering(JavaExec::class) {
    group = "application"
    description = "Applies the database migrations with the migration role (the migration job)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.guilhermedosantoss.nexus.bootstrap.migration.DatabaseMigrationJob")
    if (System.getenv("NEXUS_DB_URL").isNullOrBlank()) {
        val port = System.getenv("NEXUS_DB_PORT") ?: "5432"
        environment("NEXUS_DB_URL", "jdbc:postgresql://localhost:$port/nexus")
    }
}

// Only the executable jar is a deliverable; the plain jar would be an ambiguous second artifact.
tasks.jar {
    enabled = false
}

// Stable entry order and timestamps inside archives. The jar is still not byte-for-byte
// reproducible: the embedded SBOM carries a serial number and a generation timestamp.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
