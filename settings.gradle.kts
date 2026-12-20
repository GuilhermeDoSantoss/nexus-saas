// Single source for plugin and dependency repositories. Project-level repository declarations are
// rejected so a module cannot quietly introduce an unreviewed artifact source.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "nexus-saas"

// The modular monolith is ONE deployable Gradle project. Business modules are packages inside it,
// and their boundaries are enforced by ArchUnit rather than by Gradle subprojects (see ADR-001).
include("backend")
