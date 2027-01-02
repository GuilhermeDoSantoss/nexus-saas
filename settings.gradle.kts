// Fonte única dos repositórios de plugins e de dependências. Declarações de repositório no nível do
// projeto são recusadas, para um módulo não introduzir em silêncio uma origem de artefatos que
// ninguém revisou.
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

// O monólito modular é UM projeto Gradle implantável. Os módulos de negócio são pacotes dentro
// dele, e as fronteiras são cobradas pelo ArchUnit, não por subprojetos do Gradle (veja a ADR-001).
include("backend")
