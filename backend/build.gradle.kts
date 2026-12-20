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
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.liquibase)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    // Compile scope, not runtime only: the tenant transaction runner asks the driver for the state
    // of the transaction (org.postgresql.core) to refuse committing one the server already aborted.
    implementation(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.archunit)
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
    // of guessing the working directory.
    systemProperty("nexus.repository-root", rootDir.absolutePath)
    testLogging {
        events("failed", "skipped")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

// `test` = unit and architecture tests: no Docker, safe for the 4 GB reference machine.
tasks.test {
    useJUnitPlatform {
        excludeTags("integration")
    }
    // Read by InfrastructureImagePinningTest. Declared as inputs so a change to any of them
    // invalidates the up-to-date check and the build cache entry of this task.
    inputs.files(
        rootProject.file("compose.yaml"),
        rootProject.file("Dockerfile"),
        rootProject.file("gradle/wrapper/gradle-wrapper.properties"),
        rootProject.file("gradle/libs.versions.toml"),
        rootProject.file(".github/workflows/ci.yml"),
        rootProject.file(".github/workflows/codeql.yml"),
        rootProject.file("versions.lock"),
    ).withPropertyName("repositoryInfrastructureFiles").withPathSensitivity(PathSensitivity.RELATIVE)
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
    // The PostgreSQL container is provisioned with these scripts: a cached "passed" result must
    // never outlive a change to the privilege model.
    inputs.dir(rootProject.file("infra/postgres/init"))
        .withPropertyName("databaseProvisioningScripts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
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
