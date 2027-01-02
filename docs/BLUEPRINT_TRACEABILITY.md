# Rastreabilidade do Blueprint v3.1

> **Summary (EN):** Requirement-by-requirement traceability between the Nexus SaaS Blueprint v3.1
> (normative reference), the documents, the code and the tests of this repository. Every one of the
> 128 requirements was checked again against the source tree on 2026-12-30, and the ones about
> contracting PRO again on 2027-01-02: 91 conform, 23 are partially implemented, 2 are implemented
> with a divergence, 3 are blocked by the payment provider sandbox, 1 is not implemented and 8 belong
> to later releases. Nothing about the real payment
> provider has been proven yet. Commands and results are recorded per microtask in the project
> checklist.

## 1. Identificação e método

| Item | Valor |
|---|---|
| Documento | Nexus SaaS — Enterprise Multi-Tenant Platform, Blueprint **v3.1** |
| Data do documento | 17/12/2026 (janela proposta: 21/12/2026 a 10/01/2027) |
| Recebido e lido integralmente em | 2026-12-20 |
| SHA-256 do arquivo recebido (DOCX) | `7608a5ec5bb11ff19e022b625805210fe03a0964e6025a3fb5524ed031c4df11` |
| Versionado no repositório | **Não.** O arquivo contém rótulos internos de planejamento que o próprio blueprint proíbe publicar. Publicar uma cópia sem esses rótulos é decisão do responsável (`GOV-01`) |
| Autoridade | O blueprint prevalece sobre propostas anteriores quando houver conflito ([`CLAUDE.md`](../CLAUDE.md), seção 1) |

**Método.**

1. O texto integral foi extraído do DOCX e lido por completo, incluindo tabelas.
2. Cada requisito foi comparado com os documentos do repositório por busca concreta
   (`grep`/`git grep`), não por memória.
3. Conflito com o blueprint: o documento foi corrigido de forma pontual e a correção propagada a
   todos os arquivos que repetiam a afirmação.
4. Blueprint silencioso: a proposta anterior foi mantida e marcada como **extensão proposta,
   pendente de aprovação** (seção 3.3).
5. Blueprint ambíguo: foi aberta uma decisão `GOV-NN` com opções e recomendação (seção 3.4).

**Revisão de 2026-12-30.** Os 128 requisitos foram conferidos de novo, desta vez contra o código. Até ali
a matriz media sobretudo a cobertura por documento, e várias linhas ainda diziam "não implementado" para
capacidades já integradas. Um programa confirmou que cada classe Java, teste, arquivo e link citado
existe na árvore; se o teste citado prova mesmo o requisito foi conferido por leitura. A versão anterior
da matriz está no histórico do Git.

**Como ler a matriz.**

- **Requisito**: paráfrase fiel; o texto do blueprint não é reproduzido.
- **Classe**:

| Classe | Significado |
|---|---|
| `Conforme` | Implementado e com evidência; para requisito de documento, o documento existe |
| `Parcialmente implementado` | Uma parte existe com evidência; a coluna final diz o que falta |
| `Implementado com divergência` | Existe, mas de um modo diferente do blueprint |
| `Não implementado` | Previsto para o P0 e ainda sem implementação |
| `Bloqueado` | Depende de credencial ou decisão externa |
| `Evolução posterior` | Previsto pelo próprio blueprint para depois do P0 |

- **Implementação e arquivos** e **Testes e evidências**: onde conferir. O travessão significa que não há.
  Os resultados das execuções estão no [checklist](PROJECT_CHECKLIST.md).
- **Tudo o que envolve pagamento foi provado com o provedor simulado ou com um servidor local que responde como a
  documentação do PagBank.** Nenhuma linha afirma homologação.

## 2. Matriz de rastreabilidade

**Resultado em 2027-01-02** (em 2026-12-30 eram 88 conformes, 24 parciais, 3 com divergência e 2 não implementados; a diferença é
a tela de contratação, `WEB-09`, e a tradução dos comentários, `GOV-42`)**:**

| Classe | Requisitos |
|---|---|
| Conforme | 91 |
| Parcialmente implementado | 23 |
| Implementado com divergência | 2 |
| Não implementado | 1 |
| Bloqueado | 3 |
| Evolução posterior | 8 |
| **Total** | **128** |

**O que impede os demais de estarem conformes, do que mais pesa para o que menos pesa:**

| Causa | Requisitos afetados | Próxima ação |
|---|---|---|
| O cartão de débito está pronto e desligado, e o provedor real não foi homologado | `BP-SCP-01`, `BP-SCP-02`, `BP-ARC-08`, `BP-PAY-02`, `BP-PAY-04` a `BP-PAY-08`, `BP-PAY-11`, `BP-PAY-13` | Conta de sandbox (`EXT-03`), endereço HTTPS temporário (`EXT-04`), `PAY-09`, `PAY-11` |
| O UAT com personas e os números de produto não foram executados | `BP-FDE-01`, `BP-FDE-03` a `BP-FDE-07`, `BP-DLV-05` | `VAL-04`, `DOC-01`, `DOC-02` |
| Partes que o blueprint deixa para o P1 | `BP-ARC-02`, `BP-ARC-06`, `BP-ARC-07`, `BP-OPS-01` | Depois do aceite do P0 |
| Portfólio e release | `BP-QLT-04`, `BP-DOD-02`, `BP-PLN-02` | `REL-01` a `REL-05` |
| Checks que não bloqueiam o merge | `BP-QLT-03` | Configuração do responsável no GitHub (`EXT-08`) |
| Medição no notebook de 4 GB e fontes oficiais fora do alcance da rede | `BP-QLT-06`, `BP-PLN-04` | `FND-10`, `EXT-05` |
| Escolha diferente do blueprint, registrada | `BP-STK-04` (Mockito sem uso) | Aguarda a decisão do responsável: `GOV-46` |

**Requisito a requisito:** o que falta, por quê, de que depende, os testes necessários e a condição de encerramento de cada um
dos 29 estão em [requisitos em aberto](BLUEPRINT_OPEN_REQUIREMENTS.md).

### 2.1 Missão, ordem de execução e autoridade

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-GOV-01 | SaaS B2B de gestão de projetos e tarefas para pequenas equipes; demonstrar FDE e Product Engineering com isolamento comprovado | [Visão](product/PRODUCT_VISION.md), [PRD](product/PRD.md), [FDE](fde/README.md) | Conforme | Os módulos de negócio em `backend/src/main/java/com/guilhermedosantoss/nexus/` e a interface em `frontend/` | Isolamento: `BusinessTablesIsolationIntegrationTest`, `MultiOrganizationIsolationScenarioIntegrationTest` | — |
| BP-GOV-02 | DDD, SOLID, hexagonal proporcional: domínio sem framework, use cases e portas na aplicação, adapters na infraestrutura, DTOs separados, controllers finos, sem padrões desnecessários | [`CLAUDE.md`](../CLAUDE.md) seção 6, [Arquitetura](architecture/ARCHITECTURE.md), [backend](../.junie/guidelines_backend.md), [Java](../.junie/guidelines_java.md) | Conforme | Camadas `domain`, `application` e `adapter` em todos os módulos com código; controllers `*API` e `*Controller` | `ModularMonolithArchitectureTest`, `ArchitectureRulesDetectionTest` (as regras são provadas contra violações propositais) | O módulo `integrations` ainda não tem código: nasce com o P1 |
| BP-GOV-03 | O blueprint é a fonte de verdade e substitui roteiros anteriores em caso de conflito | [`CLAUDE.md`](../CLAUDE.md) seção 1, este documento | Conforme | Documental | Este documento, conferido por programa na revisão de 2026-12-30 | — |
| BP-GOV-04 | Stack, topologia, persistência, contratos e segurança só mudam por ADR com alternativas, impactos e aprovação explícita | [`CLAUDE.md`](../CLAUDE.md) seção 7, [índice de ADRs](adr/README.md), [modelo de ADR](adr/ADR-TEMPLATE.md) | Conforme | Vinte ADRs em [`adr/`](adr/README.md) | Índice com o estado de cada um | O ADR-007 aguarda aceite formal (`GOV-11`) |
| BP-GOV-05 | Não inventar resultados, clientes, certificações ou operação em produção | [`CLAUDE.md`](../CLAUDE.md) seção 3, [produto](../.junie/guidelines_product.md), [FDE](fde/README.md) | Conforme | Documental; o README e a página de entrada dizem o que não existe | Revisão de texto a cada entrega | A revisão pública do texto entra na reformulação do README |
| BP-GOV-06 | Bootstrap primeiro: conferir releases GA, compatibilidade de BOM e plugins, CVEs e suporte; fixar patches; registrar o arquivo de versões, imagens e comandos em `docs/architecture/STACK.md` | [ADR-000](adr/ADR-000-version-baseline.md), [STACK](architecture/STACK.md), [checklist](PROJECT_CHECKLIST.md) (`FND-01`) | Conforme | [STACK](architecture/STACK.md), [`versions.lock`](../versions.lock) | `InfrastructureImagePinningTest`; Trivy no CI | Parte das fontes oficiais é inacessível pela rede da sessão (`EXT-05`) |
| BP-GOV-07 | Sem `SNAPSHOT`, versões dinâmicas ou upgrades automáticos; falha da baseline gera evidência e ADR, sem improviso | [`CLAUDE.md`](../CLAUDE.md) seção 7, [STACK](architecture/STACK.md), [ADR-000](adr/ADR-000-version-baseline.md) | Conforme | `gradle/libs.versions.toml`, lockfiles do Gradle e do npm, imagens por digest e ações por SHA | `InfrastructureImagePinningTest`; modo estrito do dependency locking | — |

### 2.2 Escopo de release

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-SCP-01 | P0: organizações, identidade, convite, projetos e tarefas, RBAC e RLS, FREE/PRO, quotas, auditoria, UI e checkout PRO em sandbox | [PRD](product/PRD.md) seção 4, [Visão](product/PRODUCT_VISION.md), [backlog](product/PRODUCT_BACKLOG.md) | Parcialmente implementado | Tudo, menos o débito ligado e o provedor real de pagamento homologado | Gate do backend, testes de navegador e cenários contra o ambiente real | Faltam ligar o débito (`GOV-22`) e a homologação em sandbox (`PAY-11`); os dois dependem do `EXT-03` |
| BP-SCP-02 | Gate do P0: dois tenants isolados e checkout validado nos três meios | [PRD](product/PRD.md) seção 2, [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md), [plano de entrega](DELIVERY_PLAN.md) | Parcialmente implementado | Dois tenants isolados: demonstrado. Checkout nos três meios: não | `MultiOrganizationIsolationScenarioIntegrationTest`, `scripts/adversarial-campaign.sh` | Metade do gate depende do sandbox do PagBank (`EXT-03`) |
| BP-SCP-03 | P1: Redis, RabbitMQ, importação CSV, webhooks e feature flags por organização; gate: contexto de tenant preservado em cache e jobs | [PRD](product/PRD.md) seção 5, [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md) | Evolução posterior | — | — | P1. Só começa com o P0 validado e aceito (`ADR-008`, `ADR-009`) |
| BP-SCP-04 | P2: SSO por tenant, ABAC avançado, S3, Terraform/Kubernetes; gate: ADR e experimento isolado | [PRD](product/PRD.md) seção 6, [índice de ADRs](adr/README.md) | Evolução posterior | — | — | P2, sem autorização |

### 2.3 Stack fechada e bootstrap

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-STK-01 | Java 21 LTS (Temurin) e Spring Boot 4.1.3 como baseline inicial | [STACK](architecture/STACK.md), [ADR-000](adr/ADR-000-version-baseline.md) | Conforme | Java 21 e Spring Boot 4.1.4 | `DatabaseFoundationIntegrationTest`, `ApplicationHealthIntegrationTest` | Patch 4.1.4 no lugar do 4.1.3 (`GOV-02`), dentro da mesma linha |
| BP-STK-02 | Gradle Wrapper 8.14.x, Kotlin DSL, version catalog e dependency locking | [STACK](architecture/STACK.md), [plano de entrega](DELIVERY_PLAN.md) seção 3.2 | Conforme | `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties` com checksum | Build em modo estrito no CI | — |
| BP-STK-03 | OpenAPI 3.1, springdoc 3.x quando aplicável, Bean Validation e RFC 9457 | [STACK](architecture/STACK.md), [Spring Boot](../.junie/guidelines_springboot.md), [PRD](product/PRD.md) seção 4.11 | Conforme | `openapi/nexus-api.yaml` gerado pelo springdoc; [contrato OpenAPI](api/OPENAPI.md), [catálogo de erros](api/ERROR_CATALOG.md) | `OpenApiContractIntegrationTest`, `OpenApiResponseConformanceIntegrationTest`, `ProblemDetailsIntegrationTest` | — |
| BP-STK-04 | JUnit Jupiter, Mockito, Testcontainers, ArchUnit, Spotless com google-java-format | [STACK](architecture/STACK.md), [testes](../.junie/guidelines_testing.md) | Implementado com divergência | JUnit 6, Testcontainers 2, ArchUnit e Spotless em uso | Toda a suíte de `backend/src/test` | **Mockito não é usado em nenhum teste.** Os dublês são escritos à mão e implementam as portas. O blueprint o lista na baseline; `CLAUDE.md` proíbe dependência sem uso. Fica disponível no BOM, sem dependência própria |
| BP-STK-05 | Keycloak 26.x para OIDC/OAuth2 | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [STACK](architecture/STACK.md) | Conforme | Keycloak 26.8.4, realm em `infra/keycloak/realm/nexus-realm.json` | `KeycloakRealmConfigurationTest`; `scripts/smoke-test.sh` com tokens reais | — |
| BP-STK-06 | Actuator, Micrometer, OpenTelemetry Collector, Prometheus, Grafana, Tempo e Loki | [ADR-011](adr/ADR-011-deployment-and-observability.md), [observabilidade](../.junie/guidelines_observability.md) | Conforme | Profile `observability` do `compose.yaml`; `infra/observability/` | `TelemetryIntegrationTest`, `AlertRulesIntegrationTest`, `ObservabilityConfigurationFilesTest`; `scripts/observability-alerts-demo.sh` | — |
| BP-STK-07 | Docker/Compose v2, GitHub Actions, Trivy, Gitleaks, CodeQL, SBOM CycloneDX; imagens por versão e digest, sem `latest` | [CI/CD](operations/CI_CD_STRATEGY.md), [STACK](architecture/STACK.md), [`CLAUDE.md`](../CLAUDE.md) seção 7 | Conforme | `compose.yaml`, `Dockerfile`, `.github/workflows/ci.yml`, `.github/workflows/codeql.yml` | Checks do CI em cada PR | O resultado do CodeQL não é um check obrigatório do ruleset (`EXT-08`). Ação do responsável |
| BP-STK-08 | Spring MVC, Tomcat 11, Spring Security OAuth2 Client e Resource Server, Spring JDBC (`JdbcClient`), PostgreSQL 17.x, Liquibase, HikariCP | [STACK](architecture/STACK.md), [ADR-003](adr/ADR-003-spring-jdbc-over-jpa.md), [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md) | Conforme | Todos em uso, com OAuth2 Client no login e Resource Server na API de integração | `BrowserLoginIntegrationTest`, `IntegrationScopeAuthorizationIntegrationTest`, `DatabaseMigrationJobIntegrationTest` | — |
| BP-STK-09 | UI em HTML5, CSS e JavaScript (ES Modules, Fetch), Bootstrap 5.3, Vite 7, Node 22 LTS (≥ 22.12), lockfile npm e Playwright | [ADR-010](adr/ADR-010-framework-free-frontend.md), [frontend](../.junie/guidelines_frontend.md), [STACK](architecture/STACK.md) | Conforme | `frontend/`: HTML por página, ES Modules, Bootstrap 5.3, Vite 7, `package-lock.json` | Vitest em `frontend/tests/unit`, Playwright em `frontend/tests/e2e` | Uma página HTML por tela (ADR-010) |
| BP-STK-10 | P1: Redis 8.x (Lettuce), RabbitMQ 4.x (Spring AMQP), worker no mesmo código com profile, outbox em PostgreSQL | [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md) | Evolução posterior | — | — | P1, depois do aceite do P0 |
| BP-STK-11 | Compose com app, PostgreSQL e Keycloak; UI compilada servida no mesmo origin; observabilidade em profile separado | [ADR-011](adr/ADR-011-deployment-and-observability.md), [C4 — deployment](architecture/C4/04-deployment.md), [ADR-010](adr/ADR-010-framework-free-frontend.md) | Conforme | `compose.yaml`; a imagem leva o build da interface e a aplicação o entrega no mesmo endereço | `StaticPageDeliveryIntegrationTest`; `scripts/smoke-test.sh` | O job de migração separado foi acrescentado pelo ADR-018 |
| BP-STK-12 | Proibidos: microsserviços no P0, MongoDB, Kafka, ORM alternativo, JWT em `localStorage`, Undertow; Redis nunca é autoridade de autorização ou quota | [`CLAUDE.md`](../CLAUDE.md) seção 7, [ADR-001](adr/ADR-001-modular-monolith.md), [ADR-003](adr/ADR-003-spring-jdbc-over-jpa.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md) | Conforme | Nenhuma das tecnologias proibidas no catálogo ou nos lockfiles; nenhum token no navegador | `ProductionClasspathTest`, `ModularMonolithArchitectureTest` | — |
| BP-STK-13 | Primeiro PR é um bootstrap auditável: wrapper, catálogo, lockfiles, Compose, teste de contexto e integração real mínima; matriz de compatibilidade e ADR-000; build executa antes do domínio; nenhuma dependência sem uso | [plano de entrega](DELIVERY_PLAN.md) seção 3.2, [ADR-000](adr/ADR-000-version-baseline.md), [STACK](architecture/STACK.md) | Conforme | Fundação integrada na `main` antes de qualquer domínio; [ADR-000](adr/ADR-000-version-baseline.md) | `DatabaseFoundationIntegrationTest` | — |

### 2.4 Arquitetura e fronteiras

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-ARC-01 | Monólito modular, uma aplicação implantável, um PostgreSQL com schema compartilhado, identidade externa e contexto de tenant por transação | [ADR-001](adr/ADR-001-modular-monolith.md), [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [Arquitetura](architecture/ARCHITECTURE.md) | Conforme | Uma aplicação, um PostgreSQL, Keycloak externo | `JdbcTenantTransactionRunnerIntegrationTest` | — |
| BP-ARC-02 | Fluxos: navegador → BFF MVC com sessão OIDC → tenant resolver → módulos; parceiro M2M → `/api/v1` com JWT → mesmos use cases; módulos → JDBC → PostgreSQL com RLS; P1: outbox → RabbitMQ → worker → webhook permitido | [C4 — container](architecture/C4/02-container.md), [sequências](architecture/sequence/README.md), [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md) | Parcialmente implementado | Navegador e parceiro M2M implementados; a API de integração tem casos de uso próprios de leitura sobre o mesmo domínio (`IntegrationProjectAPI`, `DefaultIntegrationAccessResolver`) | `TenantAccessHttpIntegrationTest`, `IntegrationProjectApiHttpIntegrationTest` | Só leitura para parceiros (`GOV-34`). O fluxo assíncrono é do P1 |
| BP-ARC-03 | `organizations`: tenant, identidade global, membership, convite, provisionamento e autorização de contexto | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [C4 — componentes](architecture/C4/03-component.md), [modelo relacional](architecture/data/relational-model.md), [casos de uso](product/USE_CASES.md) | Conforme | Módulo `organizations`: `DefaultCreateOrganizationUseCase`, `DefaultAcceptInvitationUseCase`, `DefaultRegisterIdentityUseCase` | `OrganizationProvisioningIntegrationTest`, `InvitationAcceptanceIntegrationTest`, `MembershipRepositoryIntegrationTest` | O contexto de tenant é criado por `access`, que consulta `organizations` |
| BP-ARC-04 | `access`: principal por issuer + subject, matriz de permissões e tenant resolver; portas consultam membership | [Arquitetura](architecture/ARCHITECTURE.md) seção 3.4, [ADR-005](adr/ADR-005-contextual-rbac.md), [backend](../.junie/guidelines_backend.md), [resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md) | Conforme | `RolePermissionMatrix`, `DefaultTenantAccessResolver` | `RolePermissionMatrixTest`, `TenantAccessResolutionIntegrationTest` | — |
| BP-ARC-05 | `projects`: projeto e tarefa, status, responsável e versão; depende de porta de `entitlements` | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md) | Conforme | `DefaultCreateProjectUseCase`, `DefaultUpdateTaskUseCase`, `ReserveProjectSlotUseCase` de `entitlements` | `ProjectCreationIntegrationTest`, `TaskUpdateIntegrationTest`, `ProjectUpdateIntegrationTest` | — |
| BP-ARC-06 | `entitlements`: FREE/PRO, consumo e limites atômicos; ativa o PRO após a confirmação de `payments`; feature flags no P1 | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [C4 — componentes](architecture/C4/03-component.md) | Parcialmente implementado | `DefaultActivateSubscriptionUseCase`, `DefaultReserveProjectSlotUseCase` | `PlanValidityIntegrationTest`, `ProjectQuotaConcurrencyIntegrationTest`, `PaymentConfirmationIntegrationTest` | Feature flags são do P1 |
| BP-ARC-07 | `audit` e `integrations`: auditoria append-only, outbox e jobs; não decidem permissão de negócio | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Parcialmente implementado | Módulo `audit`: trilha append-only, sem decidir permissão de negócio | `AuditTrailIntegrationTest`, `AuditTrailSecurityIntegrationTest` | `integrations`, com outbox e jobs, é do P1 |
| BP-ARC-08 | `payments`: checkout, confirmação e deduplicação; a porta `PaymentGateway` isola os provedores | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [o que fica gravado](architecture/PAYMENTS.md), [pagamentos](../.junie/guidelines_payments.md) | Parcialmente implementado | `DefaultCreatePaymentUseCase`, `DefaultConfirmPaymentUseCase`, porta `PaymentGateway`, `PagBankPaymentGateway` | `PaymentCreationIntegrationTest`, `PaymentConfirmationIntegrationTest`, `PaymentStoreIntegrationTest`, `PagBankPurchaseIntegrationTest` | O adaptador do PagBank atende Pix (`PAY-07`), crédito (`PAY-08`) e débito (`PAY-09`, desligado) e **ainda não fez nenhuma chamada ao PagBank** |
| BP-ARC-09 | Estrutura: `backend/src/main/java/.../nexus/<module>/{domain,application,adapter}`, `frontend/src/{features,shared}`, `infra/`, `openapi/`, `docs/`, `scripts/` | [Arquitetura](architecture/ARCHITECTURE.md) seção 3.1, [frontend](../.junie/guidelines_frontend.md), [CI/CD](operations/CI_CD_STRATEGY.md) | Conforme | `backend/`, `frontend/src/features`, `frontend/src/shared`, `infra/`, `openapi/`, `docs/`, `scripts/` | — | A direção entre `features` e `shared` é convenção conferida em revisão, e não pelo lint |
| BP-ARC-10 | Comunicação síncrona por interfaces de aplicação; nenhum módulo consulta tabelas privadas de outro; ArchUnit valida fronteiras e domínio puro | [`CLAUDE.md`](../CLAUDE.md) seção 6, [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [backend](../.junie/guidelines_backend.md) | Conforme | Dependências só por `application.usecase`, `application.dto` e `shared` | `ModularMonolithArchitectureTest`, `ArchitectureRulesDetectionTest` | — |
| BP-ARC-11 | ADRs obrigatórios: monólito × microsserviços; shared schema/RLS × schema ou banco dedicado; autorização RBAC contextual; quotas, cache e processamento assíncrono | [índice de ADRs](adr/README.md): ADR-001, ADR-002, ADR-005, ADR-006 + ADR-009 + ADR-008 | Conforme | ADR-001, 002, 005, 006, 008 e 009 | — | ADR-008 e ADR-009 descrevem o que só será feito no P1 |

### 2.5 Modelo de dados

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-DAT-01 | `tenants` e `identities`: UUID v4, slug único, ciclo `ACTIVE`/`SUSPENDED`, identidade única por (issuer, subject) | [modelo relacional](architecture/data/relational-model.md), [identidade global](architecture/GLOBAL_IDENTITY.md), [modelo conceitual](architecture/data/conceptual-model.md), [princípios de dados](architecture/data/README.md) | Conforme | `tenants` e `identities` no changelog de `organizations` e de `identity`; suspensão pelo operador (`ORG-04`) | `TenantRootRowLevelSecurityIntegrationTest`, `OrganizationSuspensionIntegrationTest`, `IdentityRegistrationIntegrationTest` | — |
| BP-DAT-02 | `memberships` com chave primária (tenant, identidade) e papel | [modelo relacional](architecture/data/relational-model.md), [ADR-005](adr/ADR-005-contextual-rbac.md), [memberships](architecture/MEMBERSHIPS.md) | Conforme | Tabela `memberships`; `DefaultFindActiveMembershipUseCase` | `MembershipRepositoryIntegrationTest`, `MembershipRowLevelSecurityIntegrationTest` | — |
| BP-DAT-03 | Convite com hash do token, expiração e consumo único | [modelo relacional](architecture/data/relational-model.md), [sequência de convite](architecture/sequence/invitation.md), [máquinas de estado](architecture/data/state-machines.md) | Conforme | Tabela `invitations` com hash de 32 bytes; `Invitation` | `InvitationsTableIntegrationTest`, `InvitationAcceptanceConcurrencyIntegrationTest` | Convites pendentes caem com a perda de autoridade de quem convidou (`GOV-33`) |
| BP-DAT-04 | `projects` e `tasks` com chave primária (tenant, id), FK composta para o pai e para o responsável, `version` para ETag | [modelo relacional](architecture/data/relational-model.md), [banco](../.junie/guidelines_database.md) | Conforme | Tabelas `projects`, `project_members` e `tasks` | `TaskStoreIntegrationTest`, `ProjectUpdateIntegrationTest`, `RevisionStampClockIntegrationTest` | A chave do responsável aponta para o participante do projeto, que é mais restrito do que a membership |
| BP-DAT-05 | FREE com 5 projetos ativos e PRO com 50 (demonstração); quota com lock de linha | [regras de domínio](product/DOMAIN_RULES.md), [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md) | Conforme | Catálogo `plans`; `DefaultReserveProjectSlotUseCase` com `FOR UPDATE` em `usage` | `PlanCatalogIntegrationTest`, `ProjectQuotaConcurrencyIntegrationTest` | — |
| BP-DAT-06 | Assinatura com status `ACTIVE`/`SUSPENDED` | [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md), [regras de domínio](product/DOMAIN_RULES.md), [modelo relacional](architecture/data/relational-model.md), [máquinas de estado](architecture/data/state-machines.md) seções 6 e 7 | Conforme | Tabela `subscriptions`; vencido é lido do prazo | `PlanValidityIntegrationTest`, `PaidPeriodPersistenceIntegrationTest`, `PaymentTreatmentIntegrationTest` | `GOV-15`, ADR-012. Voltar de `SUSPENDED` para `ACTIVE` não foi decidido |
| BP-DAT-07 | PRO exige pagamento confirmado | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [sequência de confirmação](architecture/sequence/payment-confirmation.md) | Conforme | `DefaultConfirmPaymentUseCase`; constraint `subscriptions_paid_plan_has_payment` | `PaidPeriodPersistenceIntegrationTest`, `PaymentConfirmationIntegrationTest` | — |
| BP-DAT-08 | Auditoria com tenant, ator, ação, recurso, instante e correlation id, sem payload sensível | [modelo relacional](architecture/data/relational-model.md), [observabilidade](../.junie/guidelines_observability.md), [PRD](product/PRD.md) seção 4.8 | Conforme | Tabela `audit_events`; `AuditAction` com 36 ações | `AuditTrailSensitiveDataHttpIntegrationTest`, `AuditActionCatalogDocumentTest`, `AuditTrailSecurityIntegrationTest` | Eventos `payment.*` ficam fora da trilha geral, por decisão do responsável |
| BP-DAT-09 | Outbox (P1) com identificador de evento único | [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Evolução posterior | — | — | P1 |

### 2.6 Contratos de API e erros

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-API-01 | API em `/api/v1`; BFF em `/app/api/v1` para o navegador | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [desenho da solução](fde/SOLUTION_DESIGN.md) | Conforme | `/app/api/v1` para o navegador e `/api/v1` para parceiros (`IntegrationRouteCatalog`) | `AuthorizationBoundaryHttpIntegrationTest`, `IntegrationRouteCatalogTest` | — |
| BP-API-02 | `POST /organizations`: `201`, `Idempotency-Key`, tenant e owner criados atomicamente | [PRD](product/PRD.md) seção 4.2, [sequência de provisionamento](architecture/sequence/tenant-provisioning.md) | Conforme | `OrganizationController`, `DefaultCreateOrganizationUseCase` | `OrganizationProvisioningHttpIntegrationTest`, `OrganizationProvisioningIntegrationTest` | — |
| BP-API-03 | Criar convite (`201`, owner ou admin) e aceitar convite (`200`, uma única vez, vinculando a identidade) | [PRD](product/PRD.md) seção 4.4, [sequência de convite](architecture/sequence/invitation.md), [casos de uso](product/USE_CASES.md) | Conforme | `DefaultCreateInvitationUseCase`, `DefaultAcceptInvitationUseCase` | `InvitationHttpIntegrationTest`, `InvitationAcceptanceHttpIntegrationTest` | Aceitar exige e-mail verificado pelo provedor de identidade (`GOV-30`) |
| BP-API-04 | Projetos: listagem por cursor, criação com quota, `If-Match` na atualização, arquivar em vez de excluir | [PRD](product/PRD.md) seção 4.5, [sequência de criação com quota](architecture/sequence/project-creation-with-quota.md) | Conforme | `ProjectController`; arquivamento no lugar de exclusão | `ProjectListingIntegrationTest`, `ProjectQueryAndUpdateHttpIntegrationTest`, `ProjectArchivingHttpIntegrationTest` | — |
| BP-API-05 | Tarefas: autorização do projeto, responsável membro e status válido | [PRD](product/PRD.md) seção 4.6, [regras de domínio](product/DOMAIN_RULES.md) | Conforme | `TaskController`; responsável é participante ativo do projeto e nunca Leitor | `TaskHttpIntegrationTest`, `TaskRulesTest`, `ReleaseTasksOnRoleChangeTest` | — |
| BP-API-06 | `GET /organizations/{t}/usage`, `/audit` e `/subscription`: quota, trilha paginada e plano atual | [PRD](product/PRD.md) seções 4.7 e 4.8, [casos de uso](product/USE_CASES.md) | Conforme | `/usage`, `/subscription` e `/audit` | `EntitlementHttpIntegrationTest`, `AuditHttpIntegrationTest` | — |
| BP-API-07 | Erros 400, 401, 403, 404 (recurso alheio), 409 (quota ou estado), 412 (ETag), 429 (limite); RFC 9457 com `code` e `correlationId`, sem vazar tenant | [backend](../.junie/guidelines_backend.md), [PRD](product/PRD.md) seção 4.11, [sequência de criação com quota](architecture/sequence/project-creation-with-quota.md) | Conforme | `GlobalProblemHandler`; [catálogo de erros](api/ERROR_CATALOG.md) | `ProblemCatalogTest`, `ProblemDetailsIntegrationTest`, `RateLimitHttpIntegrationTest` | Também 413 e 428, acrescentados ao contrato |
| BP-API-08 | UI: provisionar A e B, convidar, trocar contexto, criar projetos e tarefas, ver uso e auditoria, contratar PRO | [PRD](product/PRD.md) seção 4.9, [jornadas](product/USER_JOURNEYS.md) | Conforme | Páginas em `frontend/`, com a contratação em `frontend/checkout.html` | `frontend/tests/e2e/runtime` contra o Keycloak real | Contratar pela tela entrou com o `WEB-09`, com o provedor simulado; a homologação é do `BP-PAY-13` |

### 2.7 Segurança, invariantes e testes

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-SEC-01 | Tenant vem da rota e da membership ativa consultada no servidor; identidade por issuer e subject; nunca confiar em header, slug ou claim isolado | [`CLAUDE.md`](../CLAUDE.md) seção 8, [segurança](../.junie/guidelines_security.md), [sequência de autorização](architecture/sequence/authorization.md), [resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md) | Conforme | `DefaultTenantAccessResolver`; o principal é issuer e subject da sessão | `TenantAccessHttpIntegrationTest`, `TenantAccessResolutionIntegrationTest`, `MembershipRoleParityTest` | — |
| BP-SEC-02 | Descoberta de membership por lookup restrito à identidade autenticada, com role de acesso mínimo separada, sem superusuário | [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [ADR-013](adr/ADR-013-lookup-function-ownership.md) (**aceito** em 2026-12-21, `GOV-23`), [lookup restrito](architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md), [modelo relacional](architecture/data/relational-model.md), [resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md) | Conforme | Schema `lookup`, com role própria; dezoito funções no inventário do ADR-013 | `RestrictedLookupCatalogIntegrationTest`, `RestrictedLookupPrivilegesIntegrationTest`, `MembershipLookupIntegrationTest` | — |
| BP-SEC-03 | Toda transação tenant-scoped executa `set_config('app.tenant_id', ?, true)` parametrizado, na mesma conexão, antes de qualquer SQL | [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [contexto de tenant por transação](architecture/TENANT_TRANSACTION_CONTEXT.md), [fluxo de isolamento](architecture/sequence/tenant-isolation-flow.md), [banco](../.junie/guidelines_database.md) | Conforme | `JdbcTenantTransactionRunner`, `TenantTransactionGuard` | `JdbcTenantTransactionRunnerIntegrationTest`, `TenantTransactionConcurrencyIntegrationTest`, `TenantSettingOwnershipTest` | — |
| BP-SEC-04 | RLS com `USING` e `WITH CHECK`, `FORCE ROW LEVEL SECURITY`, runtime sem propriedade nem `BYPASSRLS`, role de migrations separada, ausência de contexto nega, FKs compostas impedem cruzamento | [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [banco](../.junie/guidelines_database.md) | Conforme | RLS forçada nas tabelas com tenant; roles criadas em `infra/postgres/init/10-provision-roles.sh` | `TenantIsolationCatalogIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest`, `RuntimeWithoutMigrationCredentialIntegrationTest` | As duas roles dos operadores têm policies próprias, declaradas e conferidas por `OperatorAccessCatalogIntegrationTest` |
| BP-SEC-05 | BFF: Authorization Code + PKCE, sessão `HttpOnly`/`Secure`/`SameSite=Lax`, CSRF em mutações, cookies sem JWT | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [sequência de autenticação](architecture/sequence/authentication.md), [cadeias HTTP](security/HTTP_SECURITY_CHAINS.md) | Conforme | `BrowserLoginConfiguration`, `HttpSecurityConfiguration` | `BrowserLoginIntegrationTest`, `BrowserSessionLifetimeIntegrationTest`, `CrossSiteRequestExposureIntegrationTest` | — |
| BP-SEC-06 | M2M: client credentials e scopes; service principal vinculado a um tenant | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [sequência M2M](architecture/sequence/m2m-authentication.md) | Conforme | `DefaultIntegrationAccessResolver`; vínculo em `service_principal_links`, gravado pelo operador | `IntegrationAccessHttpIntegrationTest`, `ServicePrincipalLinkIntegrationTest`, `IntegrationScopeAuthorizationIntegrationTest` | Só os scopes de leitura `projects:read` e `tasks:read` (`GOV-34`) |
| BP-SEC-07 | RBAC com OWNER, ADMIN, MANAGER, MEMBER e VIEWER | [ADR-005](adr/ADR-005-contextual-rbac.md), [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | Conforme | `TenantRole`, `RolePermissionMatrix` | `RolePermissionMatrixTest`, `TenantPermissionIntegrationTest` | `GOV-25` |
| BP-SEC-08 | Operador da plataforma sem acesso implícito | [ADR-005](adr/ADR-005-contextual-rbac.md), [segurança](../.junie/guidelines_security.md), [modelo de ameaças](security/threat-model/README.md), [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | Conforme | Nenhum papel de plataforma na matriz; o operador age por função do banco, com login próprio | `OrganizationSuspensionIntegrationTest`, `PaymentTreatmentIntegrationTest`, `OperatorAccessCatalogIntegrationTest` | `GOV-21`, `GOV-35`: suspender e tratar pagamentos, cada um com a sua role e auditado |
| BP-SEC-09 | Revogação consultada a cada operação | [ADR-005](adr/ADR-005-contextual-rbac.md), [sequência de autorização](architecture/sequence/authorization.md) | Conforme | Vínculo e papel lidos do banco a cada requisição, sem cache | `TenantAccessResolutionIntegrationTest`, `PermissionHttpIntegrationTest`, `MemberHttpIntegrationTest` | — |
| BP-SEC-10 | Quota: lock na linha de consumo/assinatura, validar plano, inserir projeto e atualizar contador na mesma transação | [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md), [sequência de criação com quota](architecture/sequence/project-creation-with-quota.md) | Conforme | `DefaultCreateProjectUseCase`, `DefaultReserveProjectSlotUseCase` | `ProjectCreationIntegrationTest` (rollback em cada ponto), `ProjectQuotaConcurrencyIntegrationTest` | — |
| BP-SEC-11 | P1: Redis apenas como cache tenant-scoped; jobs carregam tenant validado | [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md), [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Evolução posterior | — | — | P1. O PostgreSQL continua a única autoridade |
| BP-SEC-12 | P1: webhook de saída com HMAC e timestamp, allowlist/egress e deduplicação | [PRD](product/PRD.md) seção 5, [matriz de integração](fde/INTEGRATION_MATRIX.md) | Evolução posterior | — | — | P1. O ADR de webhooks de saída será escrito junto com a entrega |
| BP-SEC-13 | OWNER: plano, gestão de membros e todos os projetos | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md) | Conforme | `RolePermissionMatrix` | `RolePermissionMatrixTest`, `OwnerContinuityTest` | Tudo o que é financeiro é só do OWNER |
| BP-SEC-14 | ADMIN: convites, membros não-owner, projetos e auditoria | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md) | Conforme | `RolePermissionMatrix` | `RolePermissionMatrixTest`, `MemberAdministrationIntegrationTest` | `GOV-16`: o ADMIN nunca concede OWNER nem age sobre um OWNER |
| BP-SEC-15 | MANAGER: cria e gerencia projetos e tarefas | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md) | Conforme | `RolePermissionMatrix`, `ResourceFacts` | `RolePermissionMatrixTest`, `ProjectParticipantsHttpIntegrationTest` | `GOV-16`: só os projetos a que está atribuído |
| BP-SEC-16 | MEMBER lê projetos atribuídos e atualiza tarefas atribuídas; VIEWER lê os projetos permitidos | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | Conforme | `RolePermissionMatrix`, `ResourceFacts` | `RolePermissionMatrixTest`, `TaskHttpIntegrationTest` | — |
| BP-SEC-17 | Impedir a remoção do último OWNER; ação não listada é negada | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md), [PRD](product/PRD.md) seção 7 | Conforme | `OwnerContinuity`; negação por padrão em `DefaultPermissionGuard` | `OwnerContinuityTest`, `MemberAdministrationIntegrationTest`, `DefaultPermissionGuardTest` | — |
| BP-TST-01 | Unitário: matriz de papéis, expiração, estado do plano, quota | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [testes](../.junie/guidelines_testing.md) | Conforme | — | `RolePermissionMatrixTest`, `InvitationTest`, `ProjectQuotaRulesTest`, `PlanTest`, `PaymentRulesTest` | — |
| BP-TST-02 | Integração com PostgreSQL: A não lê nem altera B, insert com tenant falso, FK cruzada, ausência de contexto, reuso do pool entre A e B, role sem bypass | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [ADR-002](adr/ADR-002-shared-database-row-level-security.md) | Conforme | — | `BusinessTablesIsolationIntegrationTest`, `TenantRowLevelSecurityIntegrationTest`, `TenantTransactionConcurrencyIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` | — |
| BP-TST-03 | Concorrência: 20 criações com 5 vagas resultam em 5 sucessos; convite concorrente tem um único consumo | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [PRD](product/PRD.md) seção 4.7, [homologação](fde/HOMOLOGATION_PLAN.md) | Conforme | — | `ProjectQuotaConcurrencyIntegrationTest`, `InvitationAcceptanceConcurrencyIntegrationTest` | — |
| BP-TST-04 | E2E e segurança: onboarding A/B, convite, projeto e tarefa, troca de contexto, revogação, IDOR, CSRF, JWT inválido, ETag | [estratégia de testes](testing/TEST_STRATEGY.md), [estratégia de segurança](security/SECURITY_STRATEGY.md) seção 6, [UAT](fde/UAT_PLAN.md) | Conforme | — | `frontend/tests/e2e/runtime` com o Keycloak real; `AuthorizationBoundaryHttpIntegrationTest`, `CrossSiteRequestExposureIntegrationTest`; `scripts/adversarial-campaign.sh` | **Os cenários contra o ambiente real rodavam só na máquina de quem entrega.** Passaram a rodar também no pipeline, no job que sobe a imagem construída |
| BP-TST-05 | Carga: 50 req/s por 10 min com alvo de p95 de leitura em 200 ms | [estratégia de testes](testing/TEST_STRATEGY.md) seção 2, [PRD](product/PRD.md) seção 7, [hipóteses](product/HYPOTHESES_AND_METRICS.md) | Conforme | `scripts/performance/load-test.sh` | [Medição](testing/PERFORMANCE.md): p95 de leitura entre 3,5 e 3,8 ms a 50 req/s por 10 minutos, sem falhas | Laboratório, e não SLA |
| BP-TST-06 | Recuperação: banco indisponível e restore isolado | [estratégia de testes](testing/TEST_STRATEGY.md) seção 2, [testes](../.junie/guidelines_testing.md) | Conforme | `scripts/operations/recovery-lab.sh`; [runbook de recuperação](operations/runbooks/database-recovery.md) | `IdentityProviderOutageIntegrationTest`, `StatementTimeoutIntegrationTest`; laboratório de restauração repetido a cada migration | — |
| BP-TST-07 | P1: cache e fila com mensagens duplicadas | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Evolução posterior | — | — | P1 |
| BP-TST-08 | Metas são hipóteses de laboratório: fixar hardware, dataset, versão, warm-up, duração, concorrência, cenário e taxa de erros; registrar p50, p95, p99 e throughput; comparar com baseline; anexar artefatos brutos; não afirmar SLA de produção | [testes](../.junie/guidelines_testing.md) seção 11, [estratégia de testes](testing/TEST_STRATEGY.md) | Conforme | [Desempenho](testing/PERFORMANCE.md) | Hardware, versão, dataset, aquecimento, mistura, percentis e taxa de erro registrados | — |

### 2.8 Pipelines, ambientes e governança

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-QLT-01 | PR (backend): `./gradlew clean check`, unitários, integração real, ArchUnit, formatação, SAST, dependências, segredos, SBOM e scan de imagem | [CI/CD](operations/CI_CD_STRATEGY.md) seção 2, [Git](../.junie/guidelines_git.md) | Conforme | `.github/workflows/ci.yml`, `.github/workflows/codeql.yml` | Checks de cada PR | — |
| BP-QLT-02 | PR (frontend): `npm ci`, lint de HTML, CSS e JS, testes, build e Playwright | [CI/CD](operations/CI_CD_STRATEGY.md) seção 2, [frontend](../.junie/guidelines_frontend.md) | Conforme | Jobs do frontend em `.github/workflows/ci.yml` | Checks de cada PR | Os dois checks do frontend não são obrigatórios no ruleset (`EXT-08`). Ação do responsável |
| BP-QLT-03 | Gate vermelho bloqueia merge | [CI/CD](operations/CI_CD_STRATEGY.md) seção 6, [Git](../.junie/guidelines_git.md) | Implementado com divergência | Ruleset da `main` com oito checks obrigatórios | Ruleset lido pela API; o PR 118 ficou bloqueado enquanto houve conversa em aberto | **Um frontend quebrado ou um alerta do CodeQL não bloqueia o merge** (`EXT-08`). Depende de configuração do responsável no GitHub |
| BP-QLT-04 | Branch principal: repetir gates, imagem por SHA, smoke HTTP, E2E com serviços reais, upgrade de migrations, publicar relatórios; tag de release sem prometer produção | [CI/CD](operations/CI_CD_STRATEGY.md) seção 3, [Git](../.junie/guidelines_git.md) | Parcialmente implementado | Jobs da `main` em `.github/workflows/ci.yml`: gates, imagem por SHA, smoke e relatórios | `MigrationUpgradeIntegrationTest` | As jornadas de navegador com o Keycloak real entraram no job da imagem. A tag de release é o `REL-04` |
| BP-QLT-05 | PRs pequenas; o responsável aprova o merge; não simular teste; registrar comando, commit, ambiente, contagem, falhas e ignorados | [`CLAUDE.md`](../CLAUDE.md) seções 3 e 10, [revisão](../.junie/guidelines_code_review.md), [estratégia de testes](testing/TEST_STRATEGY.md) seção 7 | Conforme | [Registro de testes](PROJECT_CHECKLIST.md) | — | — |
| BP-QLT-06 | Compose core com recursos limitados; profiles `integration` e `observability`; suítes completas em CI ou ambiente remoto autorizado (notebook de 4 GB) | [`CLAUDE.md`](../CLAUDE.md) seção 11, [ADR-011](adr/ADR-011-deployment-and-observability.md), [C4 — deployment](architecture/C4/04-deployment.md), [estratégia de testes](testing/TEST_STRATEGY.md) seção 5 | Parcialmente implementado | Limites de memória no `compose.yaml`; profile `observability` | `scripts/performance/memory-budget-simulation.sh`: coube em 4 GiB e em 2,75 GiB | O consumo no notebook de 4 GB não foi medido (`FND-10`). O profile `integration` nasce com o P1 |
| BP-QLT-07 | Segredos externos, `.env.example` fictício, healthchecks, readiness e backup/restore comprovado | [estratégia de segurança](security/SECURITY_STRATEGY.md) seção 3, [ADR-011](adr/ADR-011-deployment-and-observability.md), [observabilidade](../.junie/guidelines_observability.md) | Conforme | `.env.example`, `scripts/generate-local-env.sh`, healthchecks no `compose.yaml`, `scripts/operations/` | `ApplicationHealthIntegrationTest`; laboratório de restauração | — |

### 2.9 Repositório e entregáveis

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-DLV-01 | `README.md` em PT-BR com resumo em inglês | [`README.md`](../README.md) | Conforme | [`README.md`](../README.md) | — | Reformulado em 2027-01-02, a partir do produto; o detalhe foi para [capacidades e situação](product/CAPABILITIES.md), [guia visual](architecture/VISUAL_GUIDE.md) e [o Nexus em telas](product/VISUAL_TOUR.md) |
| BP-DLV-02 | `docs/architecture/` com C4, sequências e STACK | [C4](architecture/C4/README.md), [sequências](architecture/sequence/README.md), [STACK](architecture/STACK.md), [visões renderizadas](architecture/diagrams/README.md) | Conforme | `docs/architecture/` | Diagramas gerados por `scripts/render-diagrams.sh` | — |
| BP-DLV-03 | `docs/adr/` | [índice de ADRs](adr/README.md) (ADR-000 a ADR-014) | Conforme | ADR-000 a ADR-019 | — | — |
| BP-DLV-04 | `docs/product/` com PRD, discovery e métricas | [PRD](product/PRD.md), [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md); o discovery por organização fictícia está em [`docs/fde/`](fde/README.md) | Conforme | `docs/product/` e `docs/fde/` | — | — |
| BP-DLV-05 | `docs/fde/` com onboarding, UAT e handoff | [onboarding](fde/ONBOARDING_PLAN.md), [UAT](fde/UAT_PLAN.md); o handoff existe como seção do onboarding e do [desenho da solução](fde/SOLUTION_DESIGN.md) | Parcialmente implementado | Onboarding e UAT escritos | — | Falta o documento próprio de handoff (`DOC-02`) |
| BP-DLV-06 | `docs/security/threat-model` | [modelo de ameaças](security/threat-model/README.md) | Conforme | `docs/security/threat-model/` | — | — |
| BP-DLV-07 | `docs/testing` | [estratégia de testes](testing/TEST_STRATEGY.md) | Conforme | `docs/testing/` | — | — |
| BP-DLV-08 | `docs/operations/runbooks` | Lista e formato definidos em [observabilidade](../.junie/guidelines_observability.md) seção 9 | Conforme | Dezessete runbooks em `docs/operations/runbooks/` | `AlertRulesIntegrationTest` e laboratórios em `scripts/` | — |
| BP-DLV-09 | `docs/PROJECT_CHECKLIST.md` | [checklist](PROJECT_CHECKLIST.md) | Conforme | [Checklist](PROJECT_CHECKLIST.md) | — | — |
| BP-DLV-10 | `SECURITY.md` | [`SECURITY.md`](../SECURITY.md) | Conforme | [`SECURITY.md`](../SECURITY.md) | — | O canal privado de relato depende de uma opção do repositório, do responsável |
| BP-DLV-11 | `compose.yaml`, `.github/workflows`, `scripts` e `openapi/` | [ADR-011](adr/ADR-011-deployment-and-observability.md), [CI/CD](operations/CI_CD_STRATEGY.md) | Conforme | `compose.yaml`, `.github/workflows/`, `scripts/`, `openapi/` | `OpenApiContractIntegrationTest` | — |
| BP-DLV-12 | Código e nomes em inglês; documentação pública em PT-BR | [`CLAUDE.md`](../CLAUDE.md) seção 4, [Git](../.junie/guidelines_git.md) | Conforme | Nomes, contratos e commits em inglês; documentação e comentários em português | Varredura de 2027-01-02 ([checklist](PROJECT_CHECKLIST.md#comentários-em-português-gov-42)) | O blueprint não fala dos comentários: o português é decisão do responsável (`GOV-42`). Migrations já aplicadas ficam como estão, porque o comentário muda o checksum |
| BP-DLV-13 | Não publicar rótulos de fases internas | [`CLAUDE.md`](../CLAUDE.md) seção 4, [Git](../.junie/guidelines_git.md) | Conforme | `scripts/check-naming.sh` | Check obrigatório do CI | — |

### 2.10 Operação

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-OPS-01 | Dashboard RED por rota, contagem de rejeições de autorização, pool do banco, quota e backlog | [observabilidade](../.junie/guidelines_observability.md) seção 7, [PRD](product/PRD.md) seção 4.12 | Parcialmente implementado | Cinco dashboards em `infra/observability/grafana/`: RED por rota, recusas, pool, quota e pagamentos | `ObservabilityConfigurationFilesTest`, `SignalNamesIntegrationTest` | O painel de backlog nasce com as filas do P1 |
| BP-OPS-02 | Não usar tenant ID bruto como label de alta cardinalidade | [ADR-011](adr/ADR-011-deployment-and-observability.md), [observabilidade](../.junie/guidelines_observability.md) | Conforme | Nenhuma métrica com identificador de organização, pessoa ou pagamento | `TelemetryIntegrationTest` | — |
| BP-OPS-03 | Runbooks: suspeita cross-tenant (conter e preservar evidências), noisy neighbor, quota, migração, restauração; medir RTO e RPO | [observabilidade](../.junie/guidelines_observability.md) seção 9, [PRD](product/PRD.md) seção 4.12, [estratégia de testes](testing/TEST_STRATEGY.md) seção 2, [runbooks](operations/runbooks/README.md) | Conforme | `docs/operations/runbooks/`: `tenant-context-leak-investigation.md`, `noisy-neighbor.md`, `quota-failure.md`, `migration-failure.md`, `database-recovery.md` | RTO e RPO medidos em laboratório ([recuperação](operations/runbooks/database-recovery.md)) | Medida de laboratório, com volume pequeno |
| BP-OPS-04 | P1: DLQ de webhook, replay, importação em dry-run e relatório de linhas | [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [PRD](product/PRD.md) seção 5 | Evolução posterior | — | — | P1 |

### 2.11 Definition of Done e plano de execução

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-DOD-01 | Critérios de aceite aprovados; testes reproduzíveis e regressões protegidas; revisão de segurança, contratos, ADRs e documentação atualizados; dashboard e runbook; riscos residuais registrados | [revisão](../.junie/guidelines_code_review.md), [`CLAUDE.md`](../CLAUDE.md) seção 10 | Conforme | [Revisão](../.junie/guidelines_code_review.md) | Registro por entrega no [checklist](PROJECT_CHECKLIST.md) | — |
| BP-DOD-02 | README com quickstart, diagramas e resultados reais; estudo de caso; vídeo de cerca de 4 min (problema → decisão → demo → evidência → limites) | [checklist](PROJECT_CHECKLIST.md) (`REL-02`, `REL-03`, `DOC-*`) | Parcialmente implementado | README com quickstart, diagramas, resultados medidos e [galeria](product/VISUAL_TOUR.md) das telas que existem | — | Faltam o estudo de caso (`REL-02`) e o vídeo (`REL-03`); na galeria, o boleto e a contratação no sandbox do PagBank |
| BP-PLN-01 | Datas são metas condicionadas a gates; P0 completo antes do P1; não sacrificar segurança ou testes por prazo | [plano de entrega](DELIVERY_PLAN.md) seção 4, [backlog](product/PRODUCT_BACKLOG.md), [checklist](PROJECT_CHECKLIST.md) (`GOV-12`) | Conforme | [Plano de entrega](DELIVERY_PLAN.md) | — | — |
| BP-PLN-02 | Cinco janelas entre 21/12/2026 e 10/01/2027, cada uma com microtarefas e gate; a última inclui release, estudo de caso, vídeo e publicação em rede profissional | [plano de entrega](DELIVERY_PLAN.md) seção 4, [backlog](product/PRODUCT_BACKLOG.md), [checklist](PROJECT_CHECKLIST.md) (`REL-05`) | Parcialmente implementado | Microtarefas e gates no [plano de entrega](DELIVERY_PLAN.md) | — | Release, estudo de caso, vídeo e publicação ainda não foram feitos. A publicação é do responsável |
| BP-PLN-03 | Extrair requisitos, arquitetura, invariantes, contratos, riscos e critérios de aceite para o checklist; apresentar plano de PRs, conflitos e evidências de compatibilidade; executar só a microtarefa aprovada; a cada PR: diff, decisões, comandos, resultados reais, limitações e próxima tarefa; sem merge sem autorização | [checklist](PROJECT_CHECKLIST.md), [plano de entrega](DELIVERY_PLAN.md), [revisão](../.junie/guidelines_code_review.md), este documento | Conforme | [Checklist](PROJECT_CHECKLIST.md) e descrições dos PRs | — | — |
| BP-PLN-04 | Validar contra as referências oficiais listadas (Spring Boot, Gradle, springdoc, PostgreSQL, OWASP) | [ADR-000](adr/ADR-000-version-baseline.md), [STACK](architecture/STACK.md) | Parcialmente implementado | [STACK](architecture/STACK.md) | — | Parte dos domínios oficiais é inacessível pela rede da sessão (`EXT-05`) |

### 2.12 FDE, produto e evidência

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-FDE-01 | Discovery e UAT com organizações fictícias, hipóteses explícitas, dados sintéticos e evidências reais de laboratório; nunca alegar experiência real com cliente | [FDE](fde/README.md), [brief Lume Digital](fde/DISCOVERY_BRIEF_LUME_DIGITAL.md), [brief Vértice Serviços](fde/DISCOVERY_BRIEF_VERTICE_SERVICOS.md), [UAT](fde/UAT_PLAN.md) | Parcialmente implementado | Discovery e roteiros prontos, com organizações fictícias | — | O UAT não foi executado (`VAL-04`) |
| BP-FDE-02 | Documentar stakeholders, dor, fluxo atual, restrições, critérios de sucesso, PRD, escopo e integração | [stakeholders](fde/STAKEHOLDER_MAP.md), briefs de discovery, [PRD](product/PRD.md), [matriz de integração](fde/INTEGRATION_MATRIX.md), [rastreabilidade de requisitos](fde/REQUIREMENTS_TRACEABILITY.md) | Conforme | `docs/fde/` e [PRD](product/PRD.md) | — | — |
| BP-FDE-03 | Documentar piloto, custos, feedback e handoff | [onboarding](fde/ONBOARDING_PLAN.md), [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md) seção 4, [desenho da solução](fde/SOLUTION_DESIGN.md) | Parcialmente implementado | Seções de piloto e handoff | — | Faltam o handoff próprio (`DOC-02`) e o preenchimento dos custos |
| BP-FDE-04 | Simular duas empresas migrando de planilhas | [FDE](fde/README.md), briefs de discovery, [onboarding](fde/ONBOARDING_PLAN.md) | Parcialmente implementado | Cenários escritos para duas empresas | — | A simulação completa é parte do UAT (`VAL-04`) |
| BP-FDE-05 | KPIs: tempo de onboarding, sucesso de convite, tarefas concluídas, adoção e consumo | [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md) seção 2 | Parcialmente implementado | Definições em [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md); eventos na trilha de auditoria e indicadores no resumo da organização | `OrganizationSummaryIntegrationTest` | Nenhum KPI foi medido com pessoas |
| BP-FDE-06 | MRR, ARR e churn apenas com dataset hipotético; modelar custo por tenant e planos | [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md) seção 4, [riscos](product/PRODUCT_RISKS.md) | Parcialmente implementado | Modelo esboçado | — | Falta o dataset hipotético, que precisa ser identificado como tal |
| BP-FDE-07 | UAT em que duas personas operam sem acesso cruzado | [UAT](fde/UAT_PLAN.md), [homologação](fde/HOMOLOGATION_PLAN.md) | Não implementado | — | — | UAT não executado (`VAL-04`). O isolamento está provado por testes, o que não substitui o roteiro com personas |

### 2.13 Checkout do plano PRO

Toda a integração financeira permanece **não homologada**: o contrato do provedor só é
considerado validado com a documentação oficial lida e registrada no ADR-007 (`PAY-00`, `EXT-02`).

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos | Classe | Implementação e arquivos | Testes e evidências | Decisão posterior, divergência e ação |
|---|---|---|---|---|---|---|
| BP-PAY-01 | FREE opera sem cartão; o OWNER contrata o PRO pela área de planos para ir de 5 a 50 projetos ativos | [PRD](product/PRD.md) seção 4.10, [jornadas](product/USER_JOURNEYS.md) | Conforme | O FREE opera sem cartão; páginas `frontend/plan.html` e `frontend/checkout.html`, e `DefaultCreatePaymentUseCase` | `PaymentHttpIntegrationTest`; `frontend/tests/e2e/runtime/payments.spec.js` | O limite passa de 5 a 50 na tela depois da confirmação, com o provedor simulado; a homologação é do `BP-PAY-13` |
| BP-PAY-02 | Antes de pagar, exibir organização, plano, período de acesso, total em reais e três opções; o usuário pode voltar ao painel sem perder a configuração | [PRD](product/PRD.md) seção 4.10 (FR-PAY-03), [sequência de checkout](architecture/sequence/checkout.md) | Parcialmente implementado | `frontend/checkout.html`: resumo antes de qualquer cobrança, e o meio escolhido mantido na ida ao painel e na volta | `frontend/tests/e2e/pages/checkout.spec.js`, `purchase-form.test.js` | Com o PagBank são duas opções, Pix e crédito; a terceira é o débito, pronto e desligado até a `GOV-22` (`PAY-09`). As opções passam a quatro com o boleto (`GOV-44`) |
| BP-PAY-03 | O servidor define preço e período; cada cobrança cobre um período, sem renovação automática | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md), [regras de domínio](product/DOMAIN_RULES.md) | Conforme | `DefaultLockProPlanOfferUseCase`, `PurchaseTerms`; preço no catálogo e gravado com a cobrança | `ProPlanPurchaseTest`, `PaymentRulesTest`, `PaymentHttpIntegrationTest` | R$ 49,90 por 30 dias (`GOV-38`) |
| BP-PAY-04 | Pix: QR Code, Copia e Cola e prazo de validade; consultar status; nova cobrança após expiração confirmada | [sequência de checkout](architecture/sequence/checkout.md), [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md) | Parcialmente implementado | Prazo, retomada, consulta e nova cobrança só depois do fim confirmado: `DefaultCreatePaymentUseCase`, `DefaultGetPaymentUseCase` | `PaymentMethodChangeIntegrationTest`, `PaymentReconciliationIntegrationTest` | **A primeira versão cancelava o Pix só do nosso lado** (`R-20`): corrigido. O adaptador pede o Copia e Cola ao PagBank (`PAY-07`); a tela mostra o QR Code, o código, o prazo e a espera para trocar de meio (`WEB-09`); o código pagável de verdade depende do `EXT-03` |
| BP-PAY-05 | Débito: autenticação 3DS do provedor; em recusa do emissor, oferecer outro meio | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md) | Bloqueado | Pronto e desligado: `DefaultOpenCardAuthenticationUseCase`, `CardAuthentication`, `PagBankOrder`, `card-authentication.js` | `PagBankDebitPurchaseIntegrationTest`, `card-library.test.js`, `purchase-form.test.js`, `checkout.spec.js` | `GOV-22`: a política de conteúdo do desafio depende de validar o 3DS no sandbox (`EXT-03`) |
| BP-PAY-06 | Crédito: total à vista com confirmação; SDK do provedor protege os dados do cartão; número completo e CVV nunca são registrados | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [pagamentos](../.junie/guidelines_payments.md), [estratégia de segurança](security/SECURITY_STRATEGY.md) seção 4 | Parcialmente implementado | Cobrança à vista só com o cartão já cifrado: `EncryptedCard`, `CreatePaymentRequest`, `PagBankPaymentGateway` | `EncryptedCardTest`, `CreatePaymentRequestTest`, `PagBankPurchaseIntegrationTest` | O backend (`PAY-08`) e a cifragem na página (`WEB-09`) estão prontos; a prova com o SDK oficial depende do `EXT-03` |
| BP-PAY-07 | Porta `PaymentGateway` com adapter PagBank (API de Pedidos) em sandbox; Cielo como alternativa de outro adapter | [ADR-007](adr/ADR-007-payment-integration-strategy.md) | Parcialmente implementado | Porta `PaymentGateway`, `SimulatedPaymentGateway` e `PagBankPaymentGateway` | `PaymentProviderSelectionTest`, `ObservedPaymentGatewayTest`, `PagBankPaymentGatewayTest` | Pix (`PAY-07`), crédito (`PAY-08`) e débito (`PAY-09`, desligado). Prová-lo no sandbox depende do `EXT-03` |
| BP-PAY-08 | Validar que os três meios estão habilitados na conta | [PRD](product/PRD.md) seção 8 (premissa A2), [riscos](product/PRODUCT_RISKS.md) (R-13) | Bloqueado | — | — | Depende da conta do sandbox (`EXT-03`) |
| BP-PAY-09 | Em timeout, consultar a cobrança original antes de tentar outra operação | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [pagamentos](../.junie/guidelines_payments.md), [homologação](fde/HOMOLOGATION_PLAN.md) | Conforme | `DefaultReconcilePaymentUseCase`, `DefaultCreatePaymentUseCase` | `PaymentReconciliationIntegrationTest`, `PaymentMethodChangeIntegrationTest` | Provado com o provedor simulado. Cartão cuja referência se perdeu: notificação ou operador ([ADR-007](adr/ADR-007-payment-integration-strategy.md)) |
| BP-PAY-10 | BFF: `POST /organizations/{t}/payments` com `Idempotency-Key` e `GET /organizations/{t}/payments/{id}`; exigir OWNER e validar o tenant; vincular a cobrança à organização, ao plano, ao período e ao identificador do provedor | [PRD](product/PRD.md) seção 4.10, [sequência de checkout](architecture/sequence/checkout.md), [modelo relacional](architecture/data/relational-model.md) | Conforme | `PaymentController`, `DefaultCreatePaymentUseCase` | `PaymentHttpIntegrationTest`, `PaymentStoreIntegrationTest` | O histórico de pagamentos (`PAY-10`) foi acrescentado |
| BP-PAY-11 | Verificar a autenticidade da notificação e consultar o provedor no backend; conferir referência, valor, moeda e status pago | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [sequência de confirmação](architecture/sequence/payment-confirmation.md) | Parcialmente implementado | `PagBankAuthenticity`, `DefaultReceivePaymentNotificationUseCase`, `DefaultConfirmPaymentUseCase` | `PagBankAuthenticityTest`, `PagBankNotificationHttpIntegrationTest`, `PaymentConfirmationIntegrationTest` | Nenhuma notificação real foi recebida: o mecanismo que a conta usa só o sandbox confirma (`EXT-03`, `EXT-04`) |
| BP-PAY-12 | Na mesma transação: registrar a confirmação, ativar o PRO uma única vez e auditar; o retorno do navegador não autoriza a ativação | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [sequência de confirmação](architecture/sequence/payment-confirmation.md) | Conforme | `DefaultConfirmPaymentUseCase`; índice `subscriptions_one_period_per_payment` | `PaymentConfirmationIntegrationTest`, `PaidPeriodPersistenceIntegrationTest` | — |
| BP-PAY-13 | Aceite em sandbox: três meios; retomada após recarregar a página; pendente, recusado ou expirado preserva o plano; clique duplo; notificação repetida ou falsa; valor divergente; acesso cruzado entre organizações | [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md), [estratégia de testes](testing/TEST_STRATEGY.md) seção 4 | Bloqueado | As regras estão implementadas com o provedor simulado | `PaymentConfirmationIntegrationTest`, `PaymentNotificationIntegrationTest` | O aceite é em sandbox (`PAY-11`, `EXT-03`). O boleto é extensão aprovada (`GOV-44`) |
| BP-PAY-14 | Separar a homologação externa da suíte local | [`CLAUDE.md`](../CLAUDE.md) seção 9, [pagamentos](../.junie/guidelines_payments.md), [CI/CD](operations/CI_CD_STRATEGY.md) seção 4 | Conforme | Nenhum teste da suíte chama um provedor | `PaymentProviderSelectionTest`; regra em [`CLAUDE.md`](../CLAUDE.md), seção 9 | — |

## 3. Divergências, extensões e decisões

### 3.1 Divergências com o blueprint e como foram resolvidas

Em todas elas o blueprint prevaleceu, exceto onde a coluna "Resolução" indica decisão aberta ou
decisão do responsável pelo projeto (D-05 e D-06, decididas em 2026-12-20).

| # | Divergência encontrada | Resolução | Arquivos ajustados |
|---|---|---|---|
| D-01 | A documentação afirmava que o blueprint não estava disponível e tratava decisões como pendentes de conciliação | Estado atualizado: recebido, lido, conciliado neste documento | `CLAUDE.md`, `PROJECT_CHECKLIST.md` (`GOV-01`, `EXT-01`), `ARCHITECTURE.md`, `PRD.md`, `PRODUCT_VISION.md`, `PRODUCT_RISKS.md`, `PRODUCT_BACKLOG.md` |
| D-02 | Identidade, membership e convite estavam no módulo `access`; o blueprint os atribui a `organizations` e deixa em `access` o principal, a matriz de permissões e o tenant resolver | Propriedade dos dados movida para `organizations`; `access` ficou sem tabelas e consulta membership por porta; contrato de autorização no `shared`; grafo de dependências refeito sem ciclo ([Arquitetura](architecture/ARCHITECTURE.md), seção 3.4) | `CLAUDE.md`, `ARCHITECTURE.md`, `C4/03-component.md`, `conceptual-model.md`, `relational-model.md`, `ADR-005`, `guidelines_backend.md`, `guidelines_security.md`, `USE_CASES.md`, `DELIVERY_PLAN.md` |
| D-03 | A tabela de tenants chamava-se `organizations`; o blueprint usa `tenants` | Tabela renomeada para `tenants`; "organização" permanece como termo de produto e de API | `relational-model.md`, `data/README.md`, `tenant-provisioning.md`, `guidelines_database.md`, `ARCHITECTURE.md` |
| D-04 | `memberships` tinha identificador próprio; o blueprint fixa a chave (tenant, identidade) | Chave primária composta; colunas e FKs que apontavam para o identificador antigo passaram a referenciar (tenant, identidade); novo convite reativa a mesma linha | `relational-model.md`, `conceptual-model.md`, `state-machines.md`, `ADR-005` |
| D-05 | A assinatura tinha um status de vencimento armazenado; o blueprint define apenas `ACTIVE` e `SUSPENDED` | Status alinhados; o vencimento passa a ser derivado da data de término. **Decidido em 2026-12-20 (`GOV-15`)**, com três pontos de atrito com o blueprint identificados antes de tocar em contrato: (1) o blueprint lista só `ACTIVE`/`SUSPENDED` e também exige teste unitário de "expiração" e de "estado do plano" — resolvido **sem alteração de contrato**: a expiração é derivada do período (`starts_at <= agora < ends_at`) e é isso que os testes exercitam; (2) "pagamento pendente, recusado ou expirado preserva o plano vigente" — consistente: nenhum desses estados de pagamento altera a assinatura; (3) o blueprint não define o gatilho de `SUSPENDED` da assinatura nem o comportamento da organização suspensa — definidos pela decisão: assinatura `SUSPENDED` = benefício PRO bloqueado por estorno ou chargeback confirmado; organização `SUSPENDED` = operações de negócio (leituras e mutações) negadas com `403` e código específico, dados preservados, assinatura inalterada. As duas máquinas de estado são independentes. PRO vencido não exclui nem arquiva nada: a organização volta às restrições do FREE e, acima do limite, só a criação fica bloqueada. Seguem em aberto: quem suspende e reativa a organização e por qual contrato (o blueprint nega acesso implícito ao operador), e se o período do PRO corre durante a suspensão da organização (padrão documentado: corre) | `ADR-012`, `ADR-005`, `DOMAIN_RULES.md`, `relational-model.md`, `state-machines.md`, `USE_CASES.md`, `PRD.md`, `ACCESS_CONTROL_MATRIX.md` |
| D-06 | A matriz RBAC proposta era mais restritiva que a do blueprint para ADMIN e MANAGER | **Decidido em 2026-12-20 (`GOV-16`).** ADMIN: a restrição foi retirada e vale o blueprint (membros não-owner, inclusive outro ADMIN; concede qualquer papel exceto OWNER); a decisão acrescenta o que o blueprint não diz — sem contratação de plano, sem operações financeiras, sem promoção a OWNER. MANAGER: mantida a leitura restritiva (cria projetos; administra os que gerencia e as tarefas deles), mais estreita que o texto literal do blueprint, por decisão do responsável. OWNER: a decisão explicita gestão da organização e consulta de auditoria, que o blueprint não lista para o papel e não contradiz (plano e pagamentos já são do OWNER no blueprint). Deny-by-default e proteção do último OWNER inalterados. As demais células da matriz seguem como extensão pendente (`GOV-05`) | `ADR-005`, `ACCESS_CONTROL_MATRIX.md`, `PRD.md`, `USE_CASES.md`, `USER_JOURNEYS.md`, `PERSONAS.md`, `state-machines.md` |
| D-07 | Faltava a regra "operador sem acesso implícito" | Regra adicionada: não existe papel de plataforma; acesso a dados de tenant só por membership | `ADR-005`, `guidelines_security.md`, `threat-model/README.md`, `ACCESS_CONTROL_MATRIX.md` |
| D-08 | O código HTTP de quota excedida era tratado como proposta | `409` registrado como fixado pelo blueprint; o valor de `code` continua proposta | `project-creation-with-quota.md` |
| D-09 | Os endpoints de consumo e de assinatura não estavam nomeados | `GET /organizations/{tenantId}/usage` e `/subscription` adicionados | `PRD.md` (FR-ENT-05), `USE_CASES.md` |
| D-10 | Topologia local descrita com profiles `core` e `messaging` em mais de um arquivo; o blueprint pede `compose.yaml`, conjunto core e profiles `integration` e `observability` | Um `compose.yaml` na raiz; conjunto core sem profile; profiles `integration` e `observability`; distinção entre profile do Compose e profile do Spring | `CLAUDE.md`, `ADR-011`, `ADR-008`, `C4/04-deployment.md`, `ARCHITECTURE.md`, `CI_CD_STRATEGY.md`, `guidelines_testing.md`, `guidelines_observability.md` |
| D-11 | O plano de PRs fatiava a fundação em PRs independentes; o blueprint pede um primeiro PR de bootstrap auditável | Os PRs de fundação formam um bloco único de bootstrap; o PR documental permanece separado por instrução do responsável | `DELIVERY_PLAN.md` |
| D-12 | As janelas de datas do plano não coincidiam com as do blueprint | Janelas e gates alinhados, sem os rótulos internos; a publicação em rede profissional virou microtarefa (`REL-05`) | `DELIVERY_PLAN.md`, `PRODUCT_BACKLOG.md`, `PROJECT_CHECKLIST.md` |
| D-13 | O piso do Node aparecia como 22.22.2, como se fosse requisito | Requisito é ≥ 22.12; 22.22.2 é restrição de ferramenta | `guidelines_frontend.md` |
| D-14 | O resumo do checkout não listava organização, período de acesso nem o retorno ao painel sem perda | Critério de aceite completado | `PRD.md` (FR-PAY-03) |
| D-15 | Runbooks de noisy neighbor e quota, e a contenção com preservação de evidências, não estavam no requisito de operação; o cenário de banco indisponível não estava na estratégia de testes | Itens adicionados; RTO e RPO medidos no restore | `PRD.md` (FR-OBS-05), `TEST_STRATEGY.md` |
| D-16 | Feature flags estavam no módulo `integrations`; o blueprint as coloca em `entitlements` | Movidas para `entitlements` (P1) | `ARCHITECTURE.md`, `C4/03-component.md` |
| D-17 | O dashboard não incluía a contagem de rejeições de autorização | Painel adicionado, sem tenant ID bruto como label | `guidelines_observability.md`, `PRD.md` (FR-OBS-06) |
| D-18 | As regras de evidência de performance não exigiam duração, concorrência, taxa de erros, p50/p99, throughput, comparação com baseline e artefatos brutos | Regras completadas; nenhum resultado é apresentado como SLA de produção | `guidelines_testing.md`, `TEST_STRATEGY.md` |
| D-19 | O índice de ADRs não mostrava quais ADRs respondem aos quatro temas exigidos | Seção de correspondência adicionada | `adr/README.md` |
| D-20 | O ADR-000 recomenda Spring Boot 4.1.4; a baseline do blueprint é 4.1.3 | **Resolvida em 2026-12-20:** o responsável aprovou 4.1.4 (`GOV-02`); o build passa a 4.1.4 no PR do upgrade | `PROJECT_CHECKLIST.md` (`GOV-02`); o texto do ADR-000 e do STACK é atualizado pelo bootstrap |
| D-21 | O PRD e o backlog classificavam os dashboards como P1; a Definition of Done do blueprint exige dashboard e runbook, e o checklist já os tratava como P0 | Dashboards operacionais e tracing passaram a P0 (FR-OBS-06); painéis de Redis, RabbitMQ, backlog e DLQ ficam no P1 (FR-OBS-07) | `PRD.md`, `PRODUCT_BACKLOG.md` |

**Encontradas na revisão de 2026-12-30:**

| # | Divergência encontrada | Resolução | Onde |
|---|---|---|---|
| D-22 | Trocar de meio de pagamento cancelava o Pix só do nosso lado; o blueprint pede nova cobrança só depois da expiração confirmada, e consulta à cobrança original antes de outra operação | Corrigida: a compra pergunta ao provedor antes (`R-20`, `GOV-43`) | `DefaultCreatePaymentUseCase`, [ADR-007](adr/ADR-007-payment-integration-strategy.md) seção 5 |
| D-23 | O blueprint pede E2E com serviços reais no pipeline da `main`; as 54 jornadas com o Keycloak real rodavam só na máquina de quem entrega | Corrigida: passo próprio no job que sobe a imagem construída | [`ci.yml`](../.github/workflows/ci.yml), [CI/CD](operations/CI_CD_STRATEGY.md) |
| D-24 | O diagnóstico de isolamento por SQL parou no início do projeto: conhecia três das oito roles atuais e deixava para leitura humana as políticas; as funções que rodam com o privilégio do dono não apareciam | Reescrito: acusa sozinho role, política ou função que ninguém aprovou, com teste que provoca cada defeito | [`tenant-isolation-checks.sql`](../infra/postgres/diagnostics/tenant-isolation-checks.sql), `TenantIsolationDiagnosticsIntegrationTest` |
| D-25 | Dois runbooks mandavam desligar rotinas por variáveis que o Compose não repassava à aplicação: o comando não teria efeito | O Compose repassa as duas, ligadas por padrão, e um teste confere as que esses runbooks mandam desligar | [`compose.yaml`](../compose.yaml), `RunbookSettingsTest` |
| D-26 | A jornada J5 pede que a recusa por limite do plano oriente cada papel; só o Proprietário lia algo sobre o PRO, e sem o número | Todo papel lê o limite do PRO e quem o contrata; o Proprietário lê também onde contratar, em Plano e consumo | `frontend/src/features/projects/projects-page.js` |
| D-27 | O histórico do projeto consta do PRD como P0 e nunca foi implementado nem registrado como pendência. O blueprint não o pede | Autorizado pelo responsável em 2026-12-30 (`PRJ-06`) e implementado sobre a trilha de auditoria, com a rota e a seção na página do projeto | [PRD](product/PRD.md) (FR-PRJ-09), [histórico do projeto](architecture/PROJECT_HISTORY.md) |
| D-28 | O discovery simulado espera que um sistema parceiro crie tarefas; a decisão `GOV-34` limitou a API de integração à leitura | Decidida em 2026-12-30: só leitura no P0 (`GOV-45`). A criação segue como não atendida | [matriz de integração](fde/INTEGRATION_MATRIX.md) |

### 3.2 Inconsistências internas encontradas (não são divergências com o blueprint)

| # | Inconsistência | Correção | Arquivos ajustados |
|---|---|---|---|
| I-01 | A estrutura de pacotes documentada usava `adapter/in` e `adapter/out`, nomes curtos que não dizem a direção do adapter e se confundem com identificadores comuns. Não é uma restrição da linguagem: `in` não é palavra reservada do Java (JLS 21, seção 3.9) | Layout adotado: `adapter/inbound/api`, `adapter/inbound/controller`, `adapter/outbound/persistence`, `adapter/outbound/gateway`, `adapter/config` | `ARCHITECTURE.md`, `C4/03-component.md`, `ADR-003`, `guidelines_backend.md`, `guidelines_testing.md` |
| I-02 | Não estava dito quem cria as roles do PostgreSQL; a role de migrations não tem privilégio para criar roles | Roles criadas pelo script de inicialização da infraestrutura (`infra/postgres/init/`); o primeiro changeset do Liquibase apenas endurece privilégios do schema, com pré-condição de que as roles existam | `guidelines_database.md` |
| I-03 | O ADR-012 referenciava um item do ADR-007 pelo número, frágil a qualquer renumeração | Referência trocada pelo nome da seção e do assunto | `ADR-012` |
| I-04 | O layout de build não estava explícito (raiz do Gradle, projeto único, tarefas de teste) | Raiz do Gradle na raiz do repositório, projeto único `backend`, módulos como pacotes protegidos por ArchUnit; `test` (unitários e arquitetura), `integrationTest` (PostgreSQL real) e `check` (ambos) | `DELIVERY_PLAN.md`, `guidelines_testing.md`, `CI_CD_STRATEGY.md` |

### 3.3 Extensões propostas, pendentes de aprovação

O blueprint não trata destes pontos. Eles vieram do briefing de iniciação ou do discovery simulado e
**não estão autorizados como escopo** até a aprovação indicada.

| Extensão | Onde está | Aprovação |
|---|---|---|
| Tabela `project_members` (atribuição de membros a projetos), necessária para "projetos atribuídos" e "projetos permitidos" | [modelo relacional](architecture/data/relational-model.md) | `GOV-05` |
| Tabela `provisioning_requests` para a idempotência do provisionamento | [modelo relacional](architecture/data/relational-model.md) | `GOV-11` (ADR-006) |
| Tabela `payment_notifications`, no lugar da `payment_events` planejada, e máquina de estados interna de pagamentos | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [máquinas de estado](architecture/data/state-machines.md) | Estados aprovados em 2026-12-27 (`GOV-05`). A tabela guarda a cobrança anunciada, e não o evento, porque a mensagem oficial não traz identificador de evento (`PAY-05`); aguarda aceite, com o `GOV-11` |
| Máquina de estados de tarefas, incluindo bloqueada e cancelada | [regras de domínio](product/DOMAIN_RULES.md) | **Decidida em 2026-12-25 (`GOV-05`)** |
| Preço e período fictícios do PRO | [regras de domínio](product/DOMAIN_RULES.md) | **Decidida em 2026-12-27 (`GOV-38`)** |
| Permissões de listar membros e de ler plano e consumo, por papel | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | **Decidida em 2026-12-22 (`GOV-25`)** |
| Regras de nova contratação com PRO vigente, pagamento tardio, estorno e reativação de projeto arquivado | [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md) | **Decidida em 2026-12-25 e 2026-12-27 (`GOV-14`, `GOV-39`)** |
| Códigos HTTP além dos listados pelo blueprint (`202`, `204`, `422`) e valores de `code` no formato `<módulo>.<motivo>`, como `entitlements.quota_exceeded` | [backend](../.junie/guidelines_backend.md), [PRD](product/PRD.md) seção 4.11 | Primeiro contrato REST (`API-01`) |
| Nomes das roles de banco, incluindo a role de lookup | [ADR-002](adr/ADR-002-shared-database-row-level-security.md) | `GOV-11` |
| Schema dedicado para as funções de lookup e modelo de propriedade e de privilégios dessas funções (o blueprint exige o lookup restrito, sem fixar o mecanismo) | [ADR-013](adr/ADR-013-lookup-function-ownership.md) | `GOV-23` |
| Acesso da runtime a `provisioning_requests` (resposta por função de lookup) e a `plans` (exceção declarada para catálogo sem dado de cliente); regra nominal para `tenants` como raiz do tenant (o blueprint lista as tabelas globais sem fixar o acesso de cada uma) | [classificação das tabelas sem `tenant_id`](architecture/GLOBAL_TABLES.md) | `GOV-24` (decidida em 2026-12-21, [ADR-014](adr/ADR-014-runtime-access-to-planned-global-tables.md)) |
| Lacunas de produto do discovery simulado: prazo por tarefa, papel financeiro, auditor somente leitura | [rastreabilidade de requisitos](fde/REQUIREMENTS_TRACEABILITY.md) | `GOV-13` |
| Ação `ORGANIZATION_READ` para os cinco papéis: a leitura de uma organização devolve a mesma projeção (identificador, nome, slug, status) que o UC-ORG-02 já mostra a qualquer membro na listagem | [autorização por papel](architecture/AUTHORIZATION.md), [espaço de trabalho](architecture/ORGANIZATION_WORKSPACE.md) | **Aprovada em 2026-12-23** (aceite do `ORG-03`) |
| `ETag`/`If-Match` na alteração da organização, com `428` para `If-Match` ausente (`API-04`, ADR-006) | [espaço de trabalho](architecture/ORGANIZATION_WORKSPACE.md) | `ETag`/`If-Match` **aprovados em 2026-12-23**; o `400` temporário deu lugar ao `428` no `API-04` |
| Nome de exibição na identidade global (escopo dedicado com só a claim `name`), para as visões de membros | [identidade global](architecture/GLOBAL_IDENTITY.md), seção 11.2; [ADR-015](adr/ADR-015-display-name-writer.md) | **Aprovado em 2026-12-23** (`GOV-27`, W1) e implementado |
| Ação `INVITATION_LIST` (OWNER e ADMIN) para listar convites; validade de 7 dias; prova do destinatário por e-mail verificado do provedor no aceite | [convites](architecture/INVITATIONS.md) | **Aprovado em 2026-12-23** (`GOV-29`, `GOV-28`; `GOV-30` direção A). `INVITATION_LIST` e os 7 dias implementados no `ACC-03`; `GOV-30` no `ACC-04` |
| Rota de resumo da organização, `GET /app/api/v1/organizations/{t}/summary`, para o dashboard (o blueprint nomeia `/usage`, `/audit` e `/subscription`, e nenhuma delas conta tarefas) | [resumo da organização](architecture/ORGANIZATION_SUMMARY.md) | **Aprovada em 2026-12-27** (`GOV-41`); implementada no `WEB-05`, em `main` (PR 105) |
| Pacote base `com.guilhermedosantoss.nexus` (o blueprint deixa o prefixo em aberto) | [`CLAUDE.md`](../CLAUDE.md) seção 6 | `GOV-03` (decidido) |
| Minimização dos dados do pagador no checkout: coletar só o que o contrato do provedor exige por meio de pagamento; não persistir nem registrar (o blueprint só trata de número de cartão e CVV) | [ADR-007](adr/ADR-007-payment-integration-strategy.md) seção 10, [PRD](product/PRD.md) (FR-PAY-19) | `GOV-19` (decidido em 2026-12-20) |
| Política de conteúdo dedicada e mínima somente na rota de checkout, sem fonte curinga nem `unsafe-*` (o blueprint não trata do assunto) | [ADR-010](adr/ADR-010-framework-free-frontend.md), [ADR-007](adr/ADR-007-payment-integration-strategy.md) seção 11 | `GOV-20` (decidido em 2026-12-20; lista de origens do provedor a validar em sandbox) |
| Identificadores de capacidade, de homologação e de UAT usados na organização do trabalho | [checklist](PROJECT_CHECKLIST.md), [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md) | Não exige decisão: são nomes de organização do trabalho |

### 3.4 Decisões abertas

O detalhe, as opções e a recomendação de cada uma estão no [checklist](PROJECT_CHECKLIST.md).
`GOV-03`, `GOV-15` e `GOV-16` foram decididas em 2026-12-20 e permanecem na tabela para registro;
`GOV-21` e `GOV-22` nasceram dessas decisões.

| ID | Decisão | Origem |
|---|---|---|
| `GOV-01` | Publicar ou não uma cópia do blueprint sem os rótulos internos | Blueprint proíbe publicar os rótulos |
| `GOV-02` | Patch do Spring Boot: **4.1.4 aprovado em 2026-12-20** | Divergência D-20 resolvida |
| `GOV-03` | Confirmar o pacote base Java | Blueprint silencioso — **decidida em 2026-12-20**: `com.guilhermedosantoss.nexus` |
| `GOV-04` | Preço e período fictícios do PRO | Blueprint silencioso — **decidida em 2026-12-27** (`GOV-38`) |
| `GOV-05` | Matriz RBAC detalhada e máquinas de estado de tarefas e pagamentos | Extensões da seção 3.3 — **decidida**: matriz (`GOV-25`), tarefas em 2026-12-25, estados de pagamento em 2026-12-27; as transições de pagamento, implementadas e testadas no `PAY-01`, aguardam o aceite |
| `GOV-11` | Aceite dos ADRs 001 a 012 | ADR-008, ADR-009, ADR-010 e ADR-012 aceitos, com o alcance de cada um no [índice](adr/README.md); os demais continuam `Proposto` |
| `GOV-12` | Prazo × escopo do P0 | Janelas do blueprint são metas condicionadas a gates |
| `GOV-13` | Lacunas de produto do discovery simulado | Blueprint silencioso |
| `GOV-14` | Nova contratação com PRO vigente e reativação de projeto arquivado | Blueprint silencioso — **decidida em 2026-12-25** para o P0; divergências financeiras em 2026-12-27 (`GOV-39`) |
| `GOV-15` | Significado de `SUSPENDED` para a assinatura e tratamento do vencimento | Blueprint ambíguo (D-05) — **decidida em 2026-12-20**: status armazenado `ACTIVE`/`SUSPENDED`; vencimento derivado do período; estado da organização independente do estado da assinatura. Detalhes ainda abertos estão em D-05 |
| `GOV-16` | Alcance de ADMIN e de MANAGER | Blueprint × proposta mais restritiva (D-06) — **decidida em 2026-12-20**: ADMIN conforme o blueprint; MANAGER limitado aos projetos que gerencia |
| `GOV-21` | Organização suspensa: leitura durante a suspensão, quem suspende e reativa, e período do PRO | Pontos que a decisão `GOV-15` não fecha; o blueprint só diz que o operador não tem acesso implícito |
| `GOV-22` | Débito com 3DS × política de conteúdo sem curinga | Decisão `GOV-20` × orientação do provedor de não restringir domínios no desafio 3DS |
| `GOV-23` | Modelo de propriedade e de privilégios das funções de lookup — **alternativa A2 aprovada como direção em 2026-12-20 e aprovada pelo responsável em 2026-12-21** (ADR-013 `Aceito`); mecanismo implementado e validado com fixtures no `ISO-03`; função de memberships e Tenant Resolver pendentes | O blueprint exige lookup restrito e role mínima, sem fixar o mecanismo; o padrão documentado falhava em PostgreSQL real ([ADR-013](adr/ADR-013-lookup-function-ownership.md)) |
| `GOV-24` | Acesso da runtime às tabelas globais planejadas — **decidida em 2026-12-21**: alternativa A para as duas ([ADR-014](adr/ADR-014-runtime-access-to-planned-global-tables.md)); `provisioning_requests` só com inserção e leitura por função restrita; `plans` com exceção nominal de leitura do catálogo | O modelo relacional previa `SELECT` da runtime nessas tabelas, o que contraria a regra das tabelas globais ([classificação](architecture/GLOBAL_TABLES.md)) |
| `GOV-25` | Questões abertas da matriz RBAC (Q2 a Q5, leitura de plano e consumo) — **decidida em 2026-12-22**: listagem em duas visões, plano para todos, mais de um OWNER, MEMBER sem criar tarefa, ADMIN sem pagamentos | Extensões da seção 3.3 |
| `GOV-26` | Retenção das chaves de idempotência do provisionamento — **aguardando decisão** | ADR-014, item 6 |
| `GOV-45` | Escrita pela API de integração (criar projetos e tarefas) — **decidida em 2026-12-30**: só leitura no P0 | Discovery simulado × `GOV-34` (D-28) |
| `GOV-46` | Mockito, listado no blueprint e sem uso — **aguardando decisão**; recomendação: registrar a exceção | Blueprint × regra de dependência sem uso (`BP-STK-04`) |

## 4. Verificação das referências entre ADRs

**Método.**

1. Sequência e títulos: listagem de `docs/adr/` comparada com o índice em
   [`adr/README.md`](adr/README.md).
2. Links: extração de todos os links Markdown cujo texto começa por `ADR-NNN`, em todo o
   repositório, e comparação do número no texto com o número no nome do arquivo de destino.
3. Menções sem link: listagem de todas as ocorrências de `ADR-NNN` fora de links e leitura do
   contexto de cada uma, conferindo se o assunto citado é o do ADR indicado.

**Resultado.**

| Verificação | Resultado |
|---|---|
| Sequência | ADR-000 a ADR-014 presentes, sem lacuna e sem duplicidade |
| Títulos × índice | 14 de 14 coincidem |
| Status | ADR-001 a ADR-012 `Proposto` (aguardam `GOV-11`); ADR-013 `Aceito` em 2026-12-21 (`GOV-23`), mecanismo validado no `ISO-03`, primeira função de produção no `IAM-04` |
| Links com número divergente do destino | 0 em 237 links verificados em 2026-12-20, já incluindo este documento |
| Números citados fora do intervalo existente | Nenhum |
| Menções sem link com assunto errado | Nenhuma |
| Referência frágil | Uma: ADR-012 citava um item numerado do ADR-007 (corrigida, I-03) |

**Repetida em 2026-12-30:**

| Verificação | Resultado |
|---|---|
| Sequência | ADR-000 a ADR-019 presentes, sem lacuna e sem duplicidade |
| Títulos × índice | 000 a 014 iguais ao título do arquivo; 015 a 019 aparecem no índice com um resumo mais longo |
| Status | `Aceito`: 008 a 010 e 012 a 019, com o alcance descrito no [índice](adr/README.md). `Proposto`: 000 a 007 e 011, aguardando o aceite formal (`GOV-11`) |
| Links com número divergente do destino | 0 em 391 |
| Números citados fora do intervalo existente | Nenhum |

**ADR-007 e ADR-012.** ADR-007 é a estratégia de integração de pagamentos (porta `PaymentGateway`,
confirmação, deduplicação). ADR-012 trata do que acontece depois da confirmação: vencimento do
período, nova contratação e reversões. A divisão é coerente e as referências cruzadas entre os dois
apontam para os assuntos corretos. A numeração segue a ordem de criação; não há ADR intermediário
ausente.

**ADRs exigidos pelo blueprint.**

| Tema exigido | ADR |
|---|---|
| Baseline de versões (ADR-000) | [ADR-000](adr/ADR-000-version-baseline.md) |
| Monólito × microsserviços | [ADR-001](adr/ADR-001-modular-monolith.md) |
| Shared schema/RLS × schema ou banco dedicado | [ADR-002](adr/ADR-002-shared-database-row-level-security.md) |
| Autorização RBAC contextual | [ADR-005](adr/ADR-005-contextual-rbac.md) |
| Quotas, cache e processamento assíncrono | [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md), [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) |
