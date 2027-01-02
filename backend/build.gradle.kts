import org.gradle.api.tasks.testing.logging.TestExceptionFormat

// Trava também o classpath dos plugins: um plugin roda com os mesmos privilégios do build.
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
    dependencies {
        constraints {
            // Restrição de segurança no classpath do BUILD (nunca vai na aplicação): o plugin do
            // CycloneDX 3.6.1 traz o Guava 33.7.1-jre, afetado pela CVE-2026-102554 (HIGH). O
            // catálogo de versões não é acessível dentro de `buildscript {}`, então esta é a única
            // versão declarada fora dele. Remover quando o plugin depender de uma versão corrigida.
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
        // Só o nível da linguagem é fixado aqui. O fornecedor (Eclipse Temurin) é garantido onde o
        // JDK é provisionado (CI e imagens de container), para um build local não precisar baixar
        // outro.
        languageVersion = JavaLanguageVersion.of(libs.versions.java.get())
    }
}

// Toda configuração resolvível precisa bater exatamente com o gradle.lockfile. Com STRICT, uma
// entrada ausente ou desatualizada reprova o build, em vez de atualizar uma versão em silêncio.
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}

dependencies {
    // As versões vêm do BOM do Spring Boot pelo suporte nativo do Gradle a plataformas; o plugin
    // io.spring.dependency-management não é usado de propósito (um só mecanismo de resolução).
    implementation(platform(libs.spring.boot.dependencies))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.actuator)
    // OBS-02/OBS-03: métricas e traces saem da aplicação por OTLP, para o collector do profile de
    // observabilidade; nenhum endpoint de métricas é aberto na própria aplicação.
    implementation(libs.spring.boot.starter.opentelemetry)
    implementation(libs.spring.boot.starter.jdbc)
    // Bean Validation do corpo das requisições na borda HTTP (primeiro contrato validado: ORG-02).
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.liquibase)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    // Login do navegador pelo backend-for-frontend (IAM-02): Authorization Code com PKCE, com os
    // tokens guardados na sessão do servidor e nunca entregues ao JavaScript (ADR-004).
    implementation(libs.spring.boot.starter.security.oauth2.client)
    // Escopo de compilação, e não só de execução: o executor de transações de organização pergunta
    // ao driver o estado da transação (org.postgresql.core) para recusar o commit de uma que o
    // servidor já abortou.
    implementation(libs.postgresql)
    // API-03: as interfaces *API levam anotações OpenAPI; o jar de anotações não tem dependências.
    implementation(libs.swagger.annotations)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.archunit)
    // API-03: o gerador do contrato só roda no OpenApiContractIntegrationTest, então o springdoc, o
    // swagger-core e o Jackson 2 que eles trazem nunca chegam ao classpath de produção.
    testImplementation(libs.springdoc.openapi.webmvc.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = libs.versions.java.get().toInt()
    // Um aviso é um defeito à espera de acontecer num código que protege o isolamento entre
    // organizações.
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "512m"
    // Os testes localizam os arquivos da raiz do repositório (compose.yaml, Dockerfile) por esta
    // propriedade, em vez de adivinhar o diretório de trabalho. Quais desses arquivos uma tarefa
    // pode ler é declarado por tarefa, com readsRepositoryFiles, abaixo.
    systemProperty("nexus.repository-root", rootDir.absolutePath)
    testLogging {
        events("failed", "skipped")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

// Declara os arquivos do repositório, fora do projeto do backend, que os testes de uma tarefa leem
// por RepositoryFiles. A declaração vale em dois lugares que nunca podem divergir:
//
//   - como entradas da tarefa. O Gradle só executa de novo uma tarefa de teste quando uma entrada
//     declarada muda, e o build cache (org.gradle.caching=true, restaurado pelo pipeline) devolve
//     um resultado "aprovado" guardado, pela mesma regra. Um arquivo que os testes leem sem
//     declarar pode mudar com a tarefa ainda dada como UP-TO-DATE ou FROM-CACHE, e o teste que o lê
//     nunca roda;
//   - como propriedade de sistema, pela qual RepositoryFiles recusa todo caminho que não esteja na
//     lista. Um teste que passe a ler um arquivo novo falha até o arquivo ser declarado aqui, em vez
//     de enfraquecer o gate em silêncio.
//
// Chamar exatamente uma vez por tarefa de teste: uma segunda chamada trocaria a lista que os testes
// veem.
fun Test.readsRepositoryFiles(vararg relativePaths: String) {
    inputs.files(relativePaths.map { rootProject.file(it) })
        .withPropertyName("repositoryFilesReadByTests")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("nexus.repository-inputs", relativePaths.joinToString(","))
}

// `test` = testes unitários e de arquitetura: sem Docker, seguros na máquina de referência de 4 GB.
tasks.test {
    useJUnitPlatform {
        excludeTags("integration")
    }
    readsRepositoryFiles(
        // InfrastructureImagePinningTest: imagens, versões de ferramentas e ações do pipeline
        // seguem fixas.
        "compose.yaml",
        "Dockerfile",
        "gradle/wrapper/gradle-wrapper.properties",
        "gradle/libs.versions.toml",
        ".github/workflows/ci.yml",
        ".github/workflows/codeql.yml",
        "versions.lock",
        "scripts/performance/load-test.sh",
        // ProblemCatalogTest: o catálogo que os integradores leem precisa bater com o código.
        "docs/api/ERROR_CATALOG.md",
        // KeycloakRealmConfigurationTest: o provedor de identidade dá a cada client o mínimo.
        "infra/keycloak/realm/nexus-realm.json",
        // AuthorizationEvidenceDocumentTest: a matriz publicada é o oráculo que a suíte HTTP prova.
        "docs/security/AUTHORIZATION_EVIDENCE.md",
        // AuditActionCatalogDocumentTest: o catálogo de ações publicado precisa bater com o do
        // código.
        "docs/architecture/AUDIT.md",
        // ProductionClasspathTest: o gerador do contrato e o Jackson 2 ficam só nos testes.
        "backend/gradle.lockfile",
        // PageContentSecurityPolicyTest: o servidor de desenvolvimento do frontend e a aplicação
        // enviam a mesma política de segurança de conteúdo para as páginas.
        "frontend/content-security-policy.js",
        // ErrorPagesTest: os documentos de erro reais trazem a marca que a aplicação preenche.
        "frontend/not-found.html",
        "frontend/sign-in-failed.html",
        "frontend/unavailable.html",
        // OpenApiExamplesConformanceTest: todo exemplo do contrato passa na validação real.
        "openapi/nexus-api.yaml",
        // PublishedContentPrivacyTest: nada do que é publicado parece um segredo ou um dado de quem
        // paga.
        "README.md",
        "docs/product/CAPABILITIES.md",
        "docs/product/VISUAL_TOUR.md",
        "docs/architecture/VISUAL_GUIDE.md",
        "docs/assets/screenshots/README.md",
        "scripts/demo-data.sh",
        // ObservabilityConfigurationFilesTest: todo alerta cita um runbook que existe, e nenhuma
        // consulta de dashboard ou de alerta usa um label de alta cardinalidade (OBS-04, OBS-07).
        "infra/observability/prometheus/alerts.yml",
        "infra/observability/grafana/dashboards/nexus-overview.json",
        "infra/observability/grafana/dashboards/nexus-security.json",
        "infra/observability/grafana/dashboards/nexus-database-jvm.json",
        "infra/observability/grafana/dashboards/nexus-business.json",
        "infra/observability/grafana/dashboards/nexus-payments.json",
        "docs/operations/runbooks/environment-startup.md",
        "docs/operations/runbooks/development-environment-recovery.md",
        "docs/operations/runbooks/postgresql-connection-failure.md",
        "docs/operations/runbooks/noisy-neighbor.md",
        "docs/operations/runbooks/authentication-diagnosis.md",
        "docs/operations/runbooks/migration-failure.md",
        "docs/operations/runbooks/payment-without-outcome.md",
        "docs/operations/runbooks/payment-treatment.md",
        "docs/operations/runbooks/observability-stack-failure.md",
        // RunbookSettingsTest: o que um runbook manda mudar chega à aplicação que o Compose sobe.
        "docs/operations/runbooks/database-recovery.md",
    )
}

// `integrationTest` = testes com a tag "integration": PostgreSQL real, por Testcontainers.
val integrationTest by tasks.registering(Test::class) {
    description = "Runs integration tests against real infrastructure started by Testcontainers."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("integration")
    }
    // O PostgresTestDatabase provisiona o container com este script: um resultado "aprovado" em
    // cache nunca pode sobreviver a uma mudança no modelo de privilégios.
    readsRepositoryFiles(
        "infra/postgres/init/10-provision-roles.sh",
        // PlanCatalogIntegrationTest: as páginas apresentam os limites que o catálogo guarda.
        "frontend/src/shared/utils/plans.js",
        // MigrationUpgradeIntegrationTest compara um banco atualizado com uma instalação nova pelos
        // mesmos fatos de catálogo que o procedimento de recuperação compara.
        "scripts/operations/sql/catalog-fingerprint.sql",
        // TenantIsolationDiagnosticsIntegrationTest: o diagnóstico de vazamento, executado como está.
        "infra/postgres/diagnostics/tenant-isolation-checks.sql",
        // ServicePrincipalLinkIntegrationTest executa os blocos SQL do runbook como estão.
        "docs/operations/runbooks/service-principal-link.md",
        // OrganizationSuspensionIntegrationTest: o runbook do operador do ORG-04, executado como
        // está.
        "docs/operations/runbooks/organization-suspension.md",
        // PaymentTreatmentIntegrationTest: o runbook do operador do PAY-06, executado como está.
        "docs/operations/runbooks/payment-treatment.md",
        // OpenApiContractIntegrationTest: o contrato versionado precisa ser o que o código gera, e
        // todo código de erro que ele cita precisa estar no catálogo.
        "openapi/nexus-api.yaml",
        "docs/api/ERROR_CATALOG.md",
        // AlertRulesIntegrationTest: as regras de alerta disparam, ficam em silêncio e se encerram
        // como documentado, e a configuração da observabilidade é aceita pelas versões do
        // compose.yaml.
        "compose.yaml",
        "infra/observability/prometheus/prometheus.yml",
        "infra/observability/prometheus/alerts.yml",
        "infra/observability/prometheus/alerts.test.yml",
        "infra/observability/otel-collector/config.yaml",
        // SignalNamesIntegrationTest: o que os alertas e os painéis perguntam existe na aplicação.
        "infra/observability/grafana/dashboards/nexus-overview.json",
        "infra/observability/grafana/dashboards/nexus-security.json",
        "infra/observability/grafana/dashboards/nexus-database-jvm.json",
        "infra/observability/grafana/dashboards/nexus-business.json",
        "infra/observability/grafana/dashboards/nexus-payments.json",
    )
    // Com -PupdateOpenApi, o OpenApiContractIntegrationTest grava openapi/nexus-api.yaml em vez de
    // compará-lo (API-03); o resultado é revisado no pull request como qualquer outra mudança.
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

// Baixa todos os artefatos necessários para compilar e empacotar a aplicação, e só eles.
//
// Por que existe: o build da imagem a executa numa camada que depende só da definição do build e
// depois empacota o jar sem rede. Uma mudança só de código reaproveita os jars em cache, em vez de
// baixá-los de novo do Maven Central, cujo limite de requisições (HTTP 429) reprovava builds da
// imagem (FND-13). `:backend:dependencies` não basta: resolve o grafo (metadados), não os jars.
//
// A resolução acontece quando o Gradle calcula a impressão digital das entradas declaradas, antes
// da ação. Se o bootJar precisar um dia de um artefato ausente desta lista, o empacotamento sem
// rede falha de forma visível, em vez de baixá-lo em silêncio.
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

// O job de migração (GOV-36) para quem roda no host: aplica o changelog com a role de migrations,
// como faz o serviço `migrate` do Compose, antes do `bootRun` (a aplicação nunca migra). Lê
// NEXUS_DB_URL, NEXUS_DB_MIGRATOR_USERNAME e NEXUS_DB_MIGRATOR_PASSWORD do ambiente (`.env`); a URL
// padrão é a do banco do Compose publicado em localhost.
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

// Só o jar executável é entregue; o jar simples seria um segundo artefato ambíguo.
tasks.jar {
    enabled = false
}

// Ordem das entradas e datas estáveis nos arquivos compactados. O jar ainda não é reproduzível byte
// a byte: o SBOM embutido leva um número de série e a data em que foi gerado.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
