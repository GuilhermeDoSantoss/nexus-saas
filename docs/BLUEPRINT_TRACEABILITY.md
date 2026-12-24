# Rastreabilidade do Blueprint v3.1

> **Summary (EN):** Requirement-by-requirement traceability between the Nexus SaaS Blueprint v3.1
> (normative reference) and the documents in this repository. It lists what is covered, what was
> adjusted in this review, what is still partial or missing, the divergences left open for a
> decision, and the result of the ADR cross-reference check. Document coverage is not evidence of
> running software: the last column points to what was actually executed, and the commands and
> results are recorded per microtask in the project checklist.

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

**Como ler a matriz.**

- **Requisito**: paráfrase fiel; o texto do blueprint não é reproduzido.
- **Situação**: `Coberto` · `Coberto com ajuste nesta revisão` · `Parcial` (tratado em parte, ou
  planejado e ainda sem o artefato) · `Ausente` (artefato documental exigido que ainda não existe)
  · `Divergência aberta` (aguarda decisão do responsável) · `Decidido` (divergência resolvida por
  decisão do responsável, com a data e o que foi decidido).
- **Evidência de implementação**: `Documental` quando o requisito é atendido por um documento
  existente; `Não implementado` quando depende de código, infraestrutura ou execução. A coluna é
  atualizada pela microtarefa indicada, com comando e resultado reais. Cobertura documental **não**
  é evidência de funcionamento.

## 2. Matriz de rastreabilidade

### 2.1 Missão, ordem de execução e autoridade

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-GOV-01 | SaaS B2B de gestão de projetos e tarefas para pequenas equipes; demonstrar FDE e Product Engineering com isolamento comprovado | [Visão](product/PRODUCT_VISION.md), [PRD](product/PRD.md), [FDE](fde/README.md) | Coberto | Documental |
| BP-GOV-02 | DDD, SOLID, hexagonal proporcional: domínio sem framework, use cases e portas na aplicação, adapters na infraestrutura, DTOs separados, controllers finos, sem padrões desnecessários | [`CLAUDE.md`](../CLAUDE.md) seção 6, [Arquitetura](architecture/ARCHITECTURE.md), [backend](../.junie/guidelines_backend.md), [Java](../.junie/guidelines_java.md) | Coberto com ajuste nesta revisão | Parcial: camadas e contratos de use case criados e protegidos por ArchUnit (`FND-03`, entregue para revisão); ainda não há domínio |
| BP-GOV-03 | O blueprint é a fonte de verdade e substitui roteiros anteriores em caso de conflito | [`CLAUDE.md`](../CLAUDE.md) seção 1, este documento | Coberto com ajuste nesta revisão | Documental |
| BP-GOV-04 | Stack, topologia, persistência, contratos e segurança só mudam por ADR com alternativas, impactos e aprovação explícita | [`CLAUDE.md`](../CLAUDE.md) seção 7, [índice de ADRs](adr/README.md), [modelo de ADR](adr/ADR-TEMPLATE.md) | Coberto | Documental |
| BP-GOV-05 | Não inventar resultados, clientes, certificações ou operação em produção | [`CLAUDE.md`](../CLAUDE.md) seção 3, [produto](../.junie/guidelines_product.md), [FDE](fde/README.md) | Coberto | Documental |
| BP-GOV-06 | Bootstrap primeiro: conferir releases GA, compatibilidade de BOM e plugins, CVEs e suporte; fixar patches; registrar o arquivo de versões, imagens e comandos em `docs/architecture/STACK.md` | [ADR-000](adr/ADR-000-version-baseline.md), [STACK](architecture/STACK.md), [checklist](PROJECT_CHECKLIST.md) (`FND-01`) | Parcial — parte das fontes oficiais é inacessível pela rede da sessão (`EXT-05`) | Demonstrado no bootstrap: [STACK](architecture/STACK.md) seção 7 e [`versions.lock`](../versions.lock) (`FND-01`, entregue para revisão). CVEs analisados só para o que existe |
| BP-GOV-07 | Sem `SNAPSHOT`, versões dinâmicas ou upgrades automáticos; falha da baseline gera evidência e ADR, sem improviso | [`CLAUDE.md`](../CLAUDE.md) seção 7, [STACK](architecture/STACK.md), [ADR-000](adr/ADR-000-version-baseline.md) | Coberto | Demonstrado: catálogo sem versões dinâmicas, lockfiles em modo estrito, imagens por digest e ações por SHA verificadas por teste (`FND-01`) |

### 2.2 Escopo de release

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-SCP-01 | P0: organizações, identidade, convite, projetos e tarefas, RBAC e RLS, FREE/PRO, quotas, auditoria, UI e checkout PRO em sandbox | [PRD](product/PRD.md) seção 4, [Visão](product/PRODUCT_VISION.md), [backlog](product/PRODUCT_BACKLOG.md) | Coberto | Não implementado |
| BP-SCP-02 | Gate do P0: dois tenants isolados e checkout validado nos três meios | [PRD](product/PRD.md) seção 2, [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md), [plano de entrega](DELIVERY_PLAN.md) | Coberto | Não implementado (`ISO-*`, `PAY-11`) |
| BP-SCP-03 | P1: Redis, RabbitMQ, importação CSV, webhooks e feature flags por organização; gate: contexto de tenant preservado em cache e jobs | [PRD](product/PRD.md) seção 5, [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md) | Coberto | Não implementado |
| BP-SCP-04 | P2: SSO por tenant, ABAC avançado, S3, Terraform/Kubernetes; gate: ADR e experimento isolado | [PRD](product/PRD.md) seção 6, [índice de ADRs](adr/README.md) | Coberto | Não implementado |

### 2.3 Stack fechada e bootstrap

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-STK-01 | Java 21 LTS (Temurin) e Spring Boot 4.1.3 como baseline inicial | [STACK](architecture/STACK.md), [ADR-000](adr/ADR-000-version-baseline.md) | Coberto com ajuste aprovado (`GOV-02`, 2026-12-20): mesma linha 4.1, patch 4.1.4 | Build, imagem, migrations e smoke executados com Java 21 e Spring Boot 4.1.4 no PR do upgrade ([ADR-000](adr/ADR-000-version-baseline.md)) |
| BP-STK-02 | Gradle Wrapper 8.14.x, Kotlin DSL, version catalog e dependency locking | [STACK](architecture/STACK.md), [plano de entrega](DELIVERY_PLAN.md) seção 3.2 | Coberto | Demonstrado: Gradle 8.14.9 com checksum, Kotlin DSL, catálogo e 3 lockfiles (`FND-01`) |
| BP-STK-03 | OpenAPI 3.1, springdoc 3.x quando aplicável, Bean Validation e RFC 9457 | [STACK](architecture/STACK.md), [Spring Boot](../.junie/guidelines_springboot.md), [PRD](product/PRD.md) seção 4.11 | Coberto — introdução adiada para o primeiro contrato REST (`API-01`, `API-03`), para não declarar dependência sem uso | Não implementado |
| BP-STK-04 | JUnit Jupiter, Mockito, Testcontainers, ArchUnit, Spotless com google-java-format | [STACK](architecture/STACK.md), [testes](../.junie/guidelines_testing.md) | Coberto | Demonstrado para JUnit 6, Testcontainers 2, ArchUnit e Spotless/google-java-format 2.0.0 (93 testes). Mockito disponível, ainda sem uso |
| BP-STK-05 | Keycloak 26.x para OIDC/OAuth2 | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [STACK](architecture/STACK.md) | Coberto | Parcial: Keycloak 26.8.3 em execução com realm importado; token real aceito pela API no smoke test (`IAM-01`, em andamento) |
| BP-STK-06 | Actuator, Micrometer, OpenTelemetry Collector, Prometheus, Grafana, Tempo e Loki | [ADR-011](adr/ADR-011-deployment-and-observability.md), [observabilidade](../.junie/guidelines_observability.md) | Coberto | Parcial: Actuator com probes de liveness/readiness e logs estruturados (`OBS-01`, em andamento). Demais componentes não implementados |
| BP-STK-07 | Docker/Compose v2, GitHub Actions, Trivy, Gitleaks, CodeQL, SBOM CycloneDX; imagens por versão e digest, sem `latest` | [CI/CD](operations/CI_CD_STRATEGY.md), [STACK](architecture/STACK.md), [`CLAUDE.md`](../CLAUDE.md) seção 7 | Coberto | Demonstrado localmente e no GitHub Actions (execução manual de `CI` e `CodeQL` com sucesso em 2026-12-20): Compose v2, Trivy, Gitleaks, CodeQL, SBOM CycloneDX, digests (`FND-08`, `FND-09`). Alertas do CodeQL não lidos |
| BP-STK-08 | Spring MVC, Tomcat 11, Spring Security OAuth2 Client e Resource Server, Spring JDBC (`JdbcClient`), PostgreSQL 17.x, Liquibase, HikariCP | [STACK](architecture/STACK.md), [ADR-003](adr/ADR-003-spring-jdbc-over-jpa.md), [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md) | Coberto | Parcial: MVC, Tomcat 11, Resource Server, `JdbcClient`, PostgreSQL 17.12, Liquibase e HikariCP em execução. OAuth2 Client entra com `IAM-02` |
| BP-STK-09 | UI em HTML5, CSS e JavaScript (ES Modules, Fetch), Bootstrap 5.3, Vite 7, Node 22 LTS (≥ 22.12), lockfile npm e Playwright | [ADR-010](adr/ADR-010-framework-free-frontend.md), [frontend](../.junie/guidelines_frontend.md), [STACK](architecture/STACK.md) | Coberto com ajuste nesta revisão | Não implementado (`WEB-*`) |
| BP-STK-10 | P1: Redis 8.x (Lettuce), RabbitMQ 4.x (Spring AMQP), worker no mesmo código com profile, outbox em PostgreSQL | [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md) | Coberto | Não implementado |
| BP-STK-11 | Compose com app, PostgreSQL e Keycloak; UI compilada servida no mesmo origin; observabilidade em profile separado | [ADR-011](adr/ADR-011-deployment-and-observability.md), [C4 — deployment](architecture/C4/04-deployment.md), [ADR-010](adr/ADR-010-framework-free-frontend.md) | Coberto com ajuste nesta revisão | Parcial: Compose com app, PostgreSQL e Keycloak em execução e saudáveis (`FND-06`). UI no mesmo origin e profile de observabilidade não implementados |
| BP-STK-12 | Proibidos: microsserviços no P0, MongoDB, Kafka, ORM alternativo, JWT em `localStorage`, Undertow; Redis nunca é autoridade de autorização ou quota | [`CLAUDE.md`](../CLAUDE.md) seção 7, [ADR-001](adr/ADR-001-modular-monolith.md), [ADR-003](adr/ADR-003-spring-jdbc-over-jpa.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md) | Coberto | Demonstrado para o que existe: regra ArchUnit de dependências proibidas e catálogo sem os itens vetados |
| BP-STK-13 | Primeiro PR é um bootstrap auditável: wrapper, catálogo, lockfiles, Compose, teste de contexto e integração real mínima; matriz de compatibilidade e ADR-000; build executa antes do domínio; nenhuma dependência sem uso | [plano de entrega](DELIVERY_PLAN.md) seção 3.2, [ADR-000](adr/ADR-000-version-baseline.md), [STACK](architecture/STACK.md) | Coberto com ajuste nesta revisão | Demonstrado no branch de trabalho: wrapper, catálogo, lockfiles, Compose, teste de contexto e integração real, sem domínio. **Ainda não é um PR**: não existe branch base (`GOV-18`) |

### 2.4 Arquitetura e fronteiras

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-ARC-01 | Monólito modular, uma aplicação implantável, um PostgreSQL com schema compartilhado, identidade externa e contexto de tenant por transação | [ADR-001](adr/ADR-001-modular-monolith.md), [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [Arquitetura](architecture/ARCHITECTURE.md) | Coberto | Não implementado |
| BP-ARC-02 | Fluxos: navegador → BFF MVC com sessão OIDC → tenant resolver → módulos; parceiro M2M → `/api/v1` com JWT → mesmos use cases; módulos → JDBC → PostgreSQL com RLS; P1: outbox → RabbitMQ → worker → webhook permitido | [C4 — container](architecture/C4/02-container.md), [sequências](architecture/sequence/README.md), [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md) | Coberto | Não implementado |
| BP-ARC-03 | `organizations`: tenant, identidade global, membership, convite, provisionamento e autorização de contexto | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [C4 — componentes](architecture/C4/03-component.md), [modelo relacional](architecture/data/relational-model.md), [casos de uso](product/USE_CASES.md) | Coberto com ajuste nesta revisão | **Parcial:** tenant, identidade global, membership e provisionamento em `organizations` (provisionamento `ORG-02`, em `main`); convites com `INV` |
| BP-ARC-04 | `access`: principal por issuer + subject, matriz de permissões e tenant resolver; portas consultam membership | [Arquitetura](architecture/ARCHITECTURE.md) seção 3.4, [ADR-005](adr/ADR-005-contextual-rbac.md), [backend](../.junie/guidelines_backend.md), [resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md) | Coberto com ajuste nesta revisão | **Implementado:** principal por issuer e subject e tenant resolver (`ISO-06`, em `main`), consultando membership pelo use case publicado de `organizations`; matriz de permissões (`ACC-01`, em `main`). Regras ArchUnit: nenhum módulo além do `bootstrap` depende de `access`; só `access` cria `TenantContext` e `AuthenticatedIdentity` |
| BP-ARC-05 | `projects`: projeto e tarefa, status, responsável e versão; depende de porta de `entitlements` | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md) | Coberto | Não implementado |
| BP-ARC-06 | `entitlements`: FREE/PRO, consumo e limites atômicos; ativa o PRO após a confirmação de `payments`; feature flags no P1 | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [C4 — componentes](architecture/C4/03-component.md) | Coberto com ajuste nesta revisão | **Parcial:** catálogo, período base FREE e contador no módulo `entitlements` (`ENT-01`, em `main`); limites atômicos (`ENT-02`) e ativação do PRO (`PAY`) pendentes |
| BP-ARC-07 | `audit` e `integrations`: auditoria append-only, outbox e jobs; não decidem permissão de negócio | [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Coberto | **Parcial:** auditoria append-only no módulo `audit` (`AUD-01`, em `main`), sem decisão de permissão; outbox e jobs com `MSG` |
| BP-ARC-08 | `payments`: checkout, confirmação e deduplicação; a porta `PaymentGateway` isola os provedores | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [pagamentos](../.junie/guidelines_payments.md) | Coberto | Não implementado |
| BP-ARC-09 | Estrutura: `backend/src/main/java/.../nexus/<module>/{domain,application,adapter}`, `frontend/src/{features,shared}`, `infra/`, `openapi/`, `docs/`, `scripts/` | [Arquitetura](architecture/ARCHITECTURE.md) seção 3.1, [frontend](../.junie/guidelines_frontend.md), [CI/CD](operations/CI_CD_STRATEGY.md) | Parcial — `openapi/` e `frontend/` ainda não existem (`API-03`, `WEB-01`); `infra/` e `scripts/` chegam com o bootstrap | Parcial: `backend/`, `infra/`, `docs/` e `scripts/` existem; `frontend/` e `openapi/` não |
| BP-ARC-10 | Comunicação síncrona por interfaces de aplicação; nenhum módulo consulta tabelas privadas de outro; ArchUnit valida fronteiras e domínio puro | [`CLAUDE.md`](../CLAUDE.md) seção 6, [Arquitetura](architecture/ARCHITECTURE.md) seção 3, [backend](../.junie/guidelines_backend.md) | Coberto | Demonstrado: 13 regras ArchUnit, 12 delas provadas contra violação proposital (`FND-03`) |
| BP-ARC-11 | ADRs obrigatórios: monólito × microsserviços; shared schema/RLS × schema ou banco dedicado; autorização RBAC contextual; quotas, cache e processamento assíncrono | [índice de ADRs](adr/README.md): ADR-001, ADR-002, ADR-005, ADR-006 + ADR-009 + ADR-008 | Coberto com ajuste nesta revisão | Documental (ADRs com status `Proposto`, aceite em `GOV-11`) |

### 2.5 Modelo de dados

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-DAT-01 | `tenants` e `identities`: UUID v4, slug único, ciclo `ACTIVE`/`SUSPENDED`, identidade única por (issuer, subject) | [modelo relacional](architecture/data/relational-model.md), [identidade global](architecture/GLOBAL_IDENTITY.md), [modelo conceitual](architecture/data/conceptual-model.md), [princípios de dados](architecture/data/README.md) | Coberto com ajuste nesta revisão | **Parcial:** `identities` em `main` (`IAM-04`, PR 19): UUID v4 verificado no banco, `UNIQUE (issuer, subject)`, identidade única provada sob concorrência e, com o `IAM-02` (PR 23, em `main`), registrada no login ([identidade global](architecture/GLOBAL_IDENTITY.md)). `tenants` implementada e integrada no `ORG-01` (PRs 28 e 29, `main` em `69dbf07`): UUID v4 verificado no banco, `UNIQUE (slug)` provado sob concorrência, `CHECK (status IN ('ACTIVE','SUSPENDED'))`, RLS sobre `id` ([organização](architecture/ORGANIZATION.md)) |
| BP-DAT-02 | `memberships` com chave primária (tenant, identidade) e papel | [modelo relacional](architecture/data/relational-model.md), [ADR-005](adr/ADR-005-contextual-rbac.md), [memberships](architecture/MEMBERSHIPS.md) | Coberto com ajuste nesta revisão | **Implementado no `ORG-06`, integrado (PR 34, `main` em `f4c0640`; CI e CodeQL verdes):** PK `(tenant_id, identity_id)`, FKs para `tenants` e `identities`, papel e estado com `CHECK`, RLS canônica; 40 testes, inclusive concorrência e isolamento como `nexus_app` |
| BP-DAT-03 | Convite com hash do token, expiração e consumo único | [modelo relacional](architecture/data/relational-model.md), [sequência de convite](architecture/sequence/invitation.md), [máquinas de estado](architecture/data/state-machines.md) | Coberto | Hash do token e expiração no `ACC-03`; consumo único no `ACC-04` (integrado): transição `PENDING → ACCEPTED` com `accepted_by`, sob lock, provada com 20 aceites simultâneos; **extensão aprovada (`GOV-33`, em revisão):** convites pendentes revogados quando o emissor perde a autoridade de concedê-los, sem reativação |
| BP-DAT-04 | `projects` e `tasks` com chave primária (tenant, id), FK composta para o pai e para o responsável, `version` para ETag | [modelo relacional](architecture/data/relational-model.md), [banco](../.junie/guidelines_database.md) | Coberto com ajuste nesta revisão | Não implementado |
| BP-DAT-05 | FREE com 5 projetos ativos e PRO com 50 (demonstração); quota com lock de linha | [regras de domínio](product/DOMAIN_RULES.md), [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md) | Coberto | **Parcial:** catálogo FREE 5 e PRO 50 implementado no `ENT-01` (em `main`), fonte única com conformidade testada; quota com lock de linha no `ENT-02` |
| BP-DAT-06 | Assinatura com status `ACTIVE`/`SUSPENDED` | [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md), [regras de domínio](product/DOMAIN_RULES.md), [modelo relacional](architecture/data/relational-model.md), [máquinas de estado](architecture/data/state-machines.md) seções 6 e 7 | Decidido em 2026-12-20 (`GOV-15`): o status armazenado é `ACTIVE`/`SUSPENDED`, como no blueprint; o vencimento **não** é status, é derivado do período; `SUSPENDED` é o bloqueio do benefício PRO por estorno ou chargeback confirmado; o estado da assinatura é independente do estado da organização. Sem alteração de contrato (D-05) | **Parcial:** `subscriptions` com status `ACTIVE`/`SUSPENDED` e FREE como período base (`ENT-01`, em `main`); transições e PRO com `PAY` |
| BP-DAT-07 | PRO exige pagamento confirmado | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [sequência de confirmação](architecture/sequence/payment-confirmation.md) | Coberto | Não implementado |
| BP-DAT-08 | Auditoria com tenant, ator, ação, recurso, instante e correlation id, sem payload sensível | [modelo relacional](architecture/data/relational-model.md), [observabilidade](../.junie/guidelines_observability.md), [PRD](product/PRD.md) seção 4.8 | Coberto | **Implementado no `AUD-01` (em `main`):** tenant, ator, ação, tipo e identificador do recurso, instante do banco e correlation id; sem payload, sem `metadata` livre ([auditoria](architecture/AUDIT.md)) |
| BP-DAT-09 | Outbox (P1) com identificador de evento único | [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Coberto | Não implementado |

### 2.6 Contratos de API e erros

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-API-01 | API em `/api/v1`; BFF em `/app/api/v1` para o navegador | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [desenho da solução](fde/SOLUTION_DESIGN.md) | Coberto | Não implementado |
| BP-API-02 | `POST /organizations`: `201`, `Idempotency-Key`, tenant e owner criados atomicamente | [PRD](product/PRD.md) seção 4.2, [sequência de provisionamento](architecture/sequence/tenant-provisioning.md) | Coberto | **Implementado no `ORG-02` (em `main`):** `POST /app/api/v1/organizations` com `201`, `Location` e `Idempotency-Key`; organização, OWNER, FREE, consumo e auditoria numa transação; replay com a mesma resposta; demonstrado em laboratório ([provisionamento](architecture/ORGANIZATION_PROVISIONING.md)) |
| BP-API-03 | Criar convite (`201`, owner ou admin) e aceitar convite (`200`, uma única vez, vinculando a identidade) | [PRD](product/PRD.md) seção 4.4, [sequência de convite](architecture/sequence/invitation.md), [casos de uso](product/USE_CASES.md) | Coberto | Criação (`201`) no `ACC-03`; aceite `200` uma única vez, vinculando a identidade, no `ACC-04` (em revisão, [ADR-017](adr/ADR-017-invitation-acceptance.md)) |
| BP-API-04 | Projetos: listagem por cursor, criação com quota, `If-Match` na atualização, arquivar em vez de excluir | [PRD](product/PRD.md) seção 4.5, [sequência de criação com quota](architecture/sequence/project-creation-with-quota.md) | Coberto | Não implementado; o suporte de paginação por cursor que a listagem de projetos usará está pronto (`API-02`, integrado em 2026-12-24); o suporte de `ETag`/`If-Match` com `428` e `412` que a atualização de projetos usará está pronto (`API-04`, em revisão) |
| BP-API-05 | Tarefas: autorização do projeto, responsável membro e status válido | [PRD](product/PRD.md) seção 4.6, [regras de domínio](product/DOMAIN_RULES.md) | Coberto | Não implementado |
| BP-API-06 | `GET /organizations/{t}/usage`, `/audit` e `/subscription`: quota, trilha paginada e plano atual | [PRD](product/PRD.md) seções 4.7 e 4.8, [casos de uso](product/USE_CASES.md) | Coberto com ajuste nesta revisão | Não implementado |
| BP-API-07 | Erros 400, 401, 403, 404 (recurso alheio), 409 (quota ou estado), 412 (ETag), 429 (limite); RFC 9457 com `code` e `correlationId`, sem vazar tenant | [backend](../.junie/guidelines_backend.md), [PRD](product/PRD.md) seção 4.11, [sequência de criação com quota](architecture/sequence/project-creation-with-quota.md) | Coberto com ajuste nesta revisão; contrato publicado no [catálogo de erros](api/ERROR_CATALOG.md) | Implementado em `API-01` para 400, 401, 403, 404, 405, 406, 415, 500 e 503 e para as categorias de negócio (409, 412, 422), com testes de contrato; nenhum módulo de negócio emite erro ainda. `429` fica com `SEC-02` |
| BP-API-08 | UI: provisionar A e B, convidar, trocar contexto, criar projetos e tarefas, ver uso e auditoria, contratar PRO | [PRD](product/PRD.md) seção 4.9, [jornadas](product/USER_JOURNEYS.md) | Coberto | Não implementado |

### 2.7 Segurança, invariantes e testes

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-SEC-01 | Tenant vem da rota e da membership ativa consultada no servidor; identidade por issuer e subject; nunca confiar em header, slug ou claim isolado | [`CLAUDE.md`](../CLAUDE.md) seção 8, [segurança](../.junie/guidelines_security.md), [sequência de autorização](architecture/sequence/authorization.md), [resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md) | Coberto | **Implementado no `ISO-06`em `main`:** o tenant vem só da rota e é confrontado, a cada requisição, com a membership ativa lida no servidor; a pessoa vem só da sessão do BFF (issuer e subject do token validado); cabeçalho, query, corpo e claims da requisição são ignorados (provado por testes e mutação). Sem membership ativa: `404`; organização suspensa: `403 tenant.suspended`. Usado em produção pelas rotas de membros (`ACC-02`) e de organização (`ORG-03`, aceito e em `main`), que também provam por HTTP que `X-Tenant-ID` é ignorado e que duas abas em organizações diferentes não interferem |
| BP-SEC-02 | Descoberta de membership por lookup restrito à identidade autenticada, com role de acesso mínimo separada, sem superusuário | [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [ADR-013](adr/ADR-013-lookup-function-ownership.md) (**aceito** em 2026-12-21, `GOV-23`), [lookup restrito](architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md), [modelo relacional](architecture/data/relational-model.md), [resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md) | Coberto | **Implementado:** schema `lookup`, privilégios e verificação de catálogo no build; funções de produção `lookup.identity_of_principal` (`IAM-04`), `lookup.memberships_of_principal` (`ORG-06`, em `main`) e `lookup.organizations_of_principal` (`ORG-03`, em `main`: a lista das organizações da pessoa numa instrução, sem N+1), role `nexus_lookup` sem login, sem `BYPASSRLS`, sem superusuário. Restrição à identidade autenticada na aplicação entregue no `ISO-06` (em `main`): só o módulo `access` constrói o valor com issuer e subject, lidos da sessão validada |
| BP-SEC-03 | Toda transação tenant-scoped executa `set_config('app.tenant_id', ?, true)` parametrizado, na mesma conexão, antes de qualquer SQL | [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [contexto de tenant por transação](architecture/TENANT_TRANSACTION_CONTEXT.md), [fluxo de isolamento](architecture/sequence/tenant-isolation-flow.md), [banco](../.junie/guidelines_database.md) | Coberto | Implementado na fronteira transacional (`ISO-01`): porta `TenantTransactionRunner` e adapter JDBC, provados com PostgreSQL real em pool de uma conexão. Ainda sem tabela de negócio que o use (`ISO-02`) |
| BP-SEC-04 | RLS com `USING` e `WITH CHECK`, `FORCE ROW LEVEL SECURITY`, runtime sem propriedade nem `BYPASSRLS`, role de migrations separada, ausência de contexto nega, FKs compostas impedem cruzamento | [ADR-002](adr/ADR-002-shared-database-row-level-security.md), [banco](../.junie/guidelines_database.md) | Coberto com ajuste nesta revisão | Parcial: roles separadas e runtime sem propriedade, sem `BYPASSRLS` e sem DDL provados em PostgreSQL real (`FND-04`). Linha de base de RLS (`ISO-02`, entregue para revisão): forma canônica com `USING`, `WITH CHECK`, `FORCE` e FKs compostas exigida no build por verificação de catálogo; ausência de contexto, acesso cruzado, FK cruzada e reuso de conexão provados sobre tabelas de teste ([isolamento com RLS](architecture/TENANT_ROW_LEVEL_SECURITY.md)). Falta aplicar às tabelas de negócio, que ainda não existem; suíte adversarial sobre as tabelas de negócio existentes (`ISO-05`, em `main`): `row_security = off` e `SET ROLE` recusados, associação cruzada recusada em seis tabelas |
| BP-SEC-05 | BFF: Authorization Code + PKCE, sessão `HttpOnly`/`Secure`/`SameSite=Lax`, CSRF em mutações, cookies sem JWT | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [sequência de autenticação](architecture/sequence/authentication.md), [cadeias HTTP](security/HTTP_SECURITY_CHAINS.md) | Coberto | **Implementado e em `main` (`IAM-02`, PR 23):** PKCE S256, sessão `HttpOnly`/`Secure`/`SameSite=Lax` com id trocado no login, CSRF em mutações (cookie legível + header), nenhum JWT em cookie ou resposta; provado em teste de integração e contra o Keycloak real. Sem frontend ainda (`WEB-01`) |
| BP-SEC-06 | M2M: client credentials e scopes; service principal vinculado a um tenant | [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md), [sequência M2M](architecture/sequence/m2m-authentication.md) | Coberto | **Parcial** (`IAM-01`, `IAM-03`, em `main`): Client Credentials com os scopes `projects:read` e `tasks:read`, realm com privilégio mínimo, scope exato por operação e negação por padrão em `/api/v1`, provados por teste e contra o Keycloak real. Vínculo do service principal com **um** tenant implementado no `IAM-05` ([ADR-016](adr/ADR-016-service-principal-links.md)), em revisão: organização da rota conferida a cada requisição, claims de tenant ignoradas. Nenhuma operação de negócio é aberta ainda |
| BP-SEC-07 | RBAC com OWNER, ADMIN, MANAGER, MEMBER e VIEWER | [ADR-005](adr/ADR-005-contextual-rbac.md), [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | Coberto | **Implementado no `ACC-01`em `main`:** os cinco papéis em `TenantRole`, matriz central papel × ação (22 ações, com as decisões do `GOV-25`), negação por padrão, sem hierarquia; [autorização por papel](architecture/AUTHORIZATION.md) |
| BP-SEC-08 | Operador da plataforma sem acesso implícito | [ADR-005](adr/ADR-005-contextual-rbac.md), [segurança](../.junie/guidelines_security.md), [modelo de ameaças](security/threat-model/README.md), [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | Coberto com ajuste nesta revisão | **Implementado:** não existe papel de plataforma; o contexto de tenant só nasce de membership ativa (`ISO-06`, em `main`) e a matriz só conhece os cinco papéis de organização (`ACC-01`, em `main`) |
| BP-SEC-09 | Revogação consultada a cada operação | [ADR-005](adr/ADR-005-contextual-rbac.md), [sequência de autorização](architecture/sequence/authorization.md) | Coberto | **Implementado (`ISO-06`, em `main`):** a membership e o papel são lidos no banco a cada requisição, sem cache; revogação e troca de papel valem na requisição seguinte (testes de banco e HTTP) |
| BP-SEC-10 | Quota: lock na linha de consumo/assinatura, validar plano, inserir projeto e atualizar contador na mesma transação | [ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md), [sequência de criação com quota](architecture/sequence/project-creation-with-quota.md) | Coberto | Não implementado |
| BP-SEC-11 | P1: Redis apenas como cache tenant-scoped; jobs carregam tenant validado | [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md), [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Coberto | Não implementado |
| BP-SEC-12 | P1: webhook de saída com HMAC e timestamp, allowlist/egress e deduplicação | [PRD](product/PRD.md) seção 5, [matriz de integração](fde/INTEGRATION_MATRIX.md) | Coberto — o ADR de segurança de webhooks de saída será criado quando a capacidade começar ([índice de ADRs](adr/README.md)) | Não implementado |
| BP-SEC-13 | OWNER: plano, gestão de membros e todos os projetos | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md) | Coberto | **Implementado na matriz (`ACC-01`, em `main`):** plano, pagamentos, configurações, membros e todos os projetos para o OWNER; OWNER concede OWNER (`GOV-25`, C); nunca menos de um OWNER é invariante do `ACC-02`, implementada na administração de membros (aceita em 2026-12-23: lock ordenado e `OwnerContinuity`, provados com concorrência forçada no PostgreSQL). Fatos de cada recurso com cada capacidade |
| BP-SEC-14 | ADMIN: convites, membros não-owner, projetos e auditoria | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md) | Decidido em 2026-12-20 (`GOV-16`): vale a leitura literal do blueprint — o ADMIN atua sobre qualquer membro não-owner, inclusive outro ADMIN, e concede qualquer papel exceto OWNER; sem contratação de plano e sem operações financeiras (D-06) | **Implementado na matriz (`ACC-01`, em `main`):** convites e membros não-OWNER (inclusive outro ADMIN), todos os projetos e auditoria; nada financeiro, nunca concede OWNER nem age sobre OWNER (`GOV-16`). Exercido em rotas de negócio pelo `ACC-02` (troca de papel e remoção, com o papel do alvo lido sob lock); convites com o `ACC-03` |
| BP-SEC-15 | MANAGER: cria e gerencia projetos e tarefas | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md) | Decidido em 2026-12-20 (`GOV-16`): o MANAGER cria projetos e administra os projetos que gerencia e as tarefas deles; não administra a organização nem os projetos de terceiros. É mais restritivo que a leitura literal do blueprint, por decisão do responsável (D-06) | **Implementado na matriz (`ACC-01`, em `main`), com a leitura restritiva do `GOV-16`:** cria projetos; administra só os projetos a que está atribuído e as tarefas deles |
| BP-SEC-16 | MEMBER lê projetos atribuídos e atualiza tarefas atribuídas; VIEWER lê os projetos permitidos | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | Coberto | **Implementado na matriz (`ACC-01`, em `main`):** MEMBER lê projetos e tarefas atribuídos e atualiza o progresso só das tarefas pelas quais responde; VIEWER só lê projetos e tarefas atribuídos |
| BP-SEC-17 | Impedir a remoção do último OWNER; ação não listada é negada | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md), [ADR-005](adr/ADR-005-contextual-rbac.md), [PRD](product/PRD.md) seção 7 | Coberto | **Coberto (aceito em 2026-12-23):** ação não listada é negada (`ACC-01`, em `main`: matriz completa obrigatória, negação por padrão, teste de completude); remover ou rebaixar o último OWNER é recusado com `409 organization.last_owner`, inclusive com duas operações concorrentes em conexões independentes, e o controle negativo sem lock mostra a organização ficando sem OWNER ([administração de membros](architecture/MEMBER_ADMINISTRATION.md), `ACC-02`) |
| BP-TST-01 | Unitário: matriz de papéis, expiração, estado do plano, quota | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [testes](../.junie/guidelines_testing.md) | Coberto | **Parcial:** matriz de papéis coberta célula a célula contra tabela escrita à mão (`RolePermissionMatrixTest`, `ACC-01`, em `main`); expiração, estado do plano e quota com `ENT` |
| BP-TST-02 | Integração com PostgreSQL: A não lê nem altera B, insert com tenant falso, FK cruzada, ausência de contexto, reuso do pool entre A e B, role sem bypass | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [ADR-002](adr/ADR-002-shared-database-row-level-security.md) | Coberto | Não implementado (`ISO-*`) |
| BP-TST-03 | Concorrência: 20 criações com 5 vagas resultam em 5 sucessos; convite concorrente tem um único consumo | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [PRD](product/PRD.md) seção 4.7, [homologação](fde/HOMOLOGATION_PLAN.md) | Coberto | **Parcial:** convite concorrente com um único consumo provado no `ACC-04` (20 aceites simultâneos, em revisão); a parte de quotas (20 criações com 5 vagas) depende de projetos (`ENT`) |
| BP-TST-04 | E2E e segurança: onboarding A/B, convite, projeto e tarefa, troca de contexto, revogação, IDOR, CSRF, JWT inválido, ETag | [estratégia de testes](testing/TEST_STRATEGY.md), [estratégia de segurança](security/SECURITY_STRATEGY.md) seção 6, [UAT](fde/UAT_PLAN.md) | Coberto | **Parcial:** a parte de segurança das rotas existentes está provada no `ACC-05` (em revisão, [evidência de autorização](security/AUTHORIZATION_EVIDENCE.md)): IDOR/BOLA, troca de contexto, revogação, CSRF e token na superfície errada, por HTTP; JWT inválido e ETag em suítes anteriores. Projeto e tarefa e o E2E no navegador dependem de rotas e de frontend que ainda não existem |
| BP-TST-05 | Carga: 50 req/s por 10 min com alvo de p95 de leitura em 200 ms | [estratégia de testes](testing/TEST_STRATEGY.md) seção 2, [PRD](product/PRD.md) seção 7, [hipóteses](product/HYPOTHESES_AND_METRICS.md) | Coberto com ajuste nesta revisão | Não implementado (`VAL-02`) — nenhum número medido |
| BP-TST-06 | Recuperação: banco indisponível e restore isolado | [estratégia de testes](testing/TEST_STRATEGY.md) seção 2, [testes](../.junie/guidelines_testing.md) | Coberto com ajuste nesta revisão | Não implementado |
| BP-TST-07 | P1: cache e fila com mensagens duplicadas | [estratégia de testes](testing/TEST_STRATEGY.md) seção 4, [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md) | Coberto com ajuste nesta revisão | Não implementado |
| BP-TST-08 | Metas são hipóteses de laboratório: fixar hardware, dataset, versão, warm-up, duração, concorrência, cenário e taxa de erros; registrar p50, p95, p99 e throughput; comparar com baseline; anexar artefatos brutos; não afirmar SLA de produção | [testes](../.junie/guidelines_testing.md) seção 11, [estratégia de testes](testing/TEST_STRATEGY.md) | Coberto com ajuste nesta revisão | Não implementado |

### 2.8 Pipelines, ambientes e governança

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-QLT-01 | PR (backend): `./gradlew clean check`, unitários, integração real, ArchUnit, formatação, SAST, dependências, segredos, SBOM e scan de imagem | [CI/CD](operations/CI_CD_STRATEGY.md) seção 2, [Git](../.junie/guidelines_git.md) | Coberto com ajuste nesta revisão | Parcial: pipeline executado com sucesso no GitHub por disparo manual; **ainda não como gate de PR** (não existe `main`, `GOV-18`) |
| BP-QLT-02 | PR (frontend): `npm ci`, lint de HTML, CSS e JS, testes, build e Playwright | [CI/CD](operations/CI_CD_STRATEGY.md) seção 2, [frontend](../.junie/guidelines_frontend.md) | Coberto | Não implementado (`WEB-*`) |
| BP-QLT-03 | Gate vermelho bloqueia merge | [CI/CD](operations/CI_CD_STRATEGY.md) seção 6, [Git](../.junie/guidelines_git.md) | Coberto | Não implementado — `main` existe e os gates rodam em todo PR (`GOV-18`), mas não há proteção de branch: um gate vermelho ainda não bloqueia o merge (`EXT-06`) |
| BP-QLT-04 | Branch principal: repetir gates, imagem por SHA, smoke HTTP, E2E com serviços reais, upgrade de migrations, publicar relatórios; tag de release sem prometer produção | [CI/CD](operations/CI_CD_STRATEGY.md) seção 3, [Git](../.junie/guidelines_git.md) | Coberto | Não implementado |
| BP-QLT-05 | PRs pequenas; o responsável aprova o merge; não simular teste; registrar comando, commit, ambiente, contagem, falhas e ignorados | [`CLAUDE.md`](../CLAUDE.md) seções 3 e 10, [revisão](../.junie/guidelines_code_review.md), [estratégia de testes](testing/TEST_STRATEGY.md) seção 7 | Coberto | Documental (registro de testes no [checklist](PROJECT_CHECKLIST.md)) |
| BP-QLT-06 | Compose core com recursos limitados; profiles `integration` e `observability`; suítes completas em CI ou ambiente remoto autorizado (notebook de 4 GB) | [`CLAUDE.md`](../CLAUDE.md) seção 11, [ADR-011](adr/ADR-011-deployment-and-observability.md), [C4 — deployment](architecture/C4/04-deployment.md), [estratégia de testes](testing/TEST_STRATEGY.md) seção 5 | Coberto com ajuste nesta revisão | Parcial: conjunto core com limites (soma 1.664 MiB) executado na sessão remota; **não medido no notebook de 4 GB** (`FND-10`) |
| BP-QLT-07 | Segredos externos, `.env.example` fictício, healthchecks, readiness e backup/restore comprovado | [estratégia de segurança](security/SECURITY_STRATEGY.md) seção 3, [ADR-011](adr/ADR-011-deployment-and-observability.md), [observabilidade](../.junie/guidelines_observability.md) | Coberto | Parcial: `.env.example` só com placeholders, healthchecks e readiness provados. Backup e restore implementados e exercitados em laboratório (`VAL-03`, em `main`): [runbook](operations/runbooks/database-recovery.md) |

### 2.9 Repositório e entregáveis

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-DLV-01 | `README.md` em PT-BR com resumo em inglês | [`README.md`](../README.md) | Coberto | Documental |
| BP-DLV-02 | `docs/architecture/` com C4, sequências e STACK | [C4](architecture/C4/README.md), [sequências](architecture/sequence/README.md), [STACK](architecture/STACK.md), [visões renderizadas](architecture/diagrams/README.md) | Coberto | Documental |
| BP-DLV-03 | `docs/adr/` | [índice de ADRs](adr/README.md) (ADR-000 a ADR-014) | Coberto | Documental |
| BP-DLV-04 | `docs/product/` com PRD, discovery e métricas | [PRD](product/PRD.md), [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md); o discovery por organização fictícia está em [`docs/fde/`](fde/README.md) | Coberto | Documental |
| BP-DLV-05 | `docs/fde/` com onboarding, UAT e handoff | [onboarding](fde/ONBOARDING_PLAN.md), [UAT](fde/UAT_PLAN.md); o handoff existe como seção do onboarding e do [desenho da solução](fde/SOLUTION_DESIGN.md) | Parcial — não há documento próprio de handoff (`DOC-02`) | Documental (parcial) |
| BP-DLV-06 | `docs/security/threat-model` | [modelo de ameaças](security/threat-model/README.md) | Coberto | Documental |
| BP-DLV-07 | `docs/testing` | [estratégia de testes](testing/TEST_STRATEGY.md) | Coberto | Documental |
| BP-DLV-08 | `docs/operations/runbooks` | Lista e formato definidos em [observabilidade](../.junie/guidelines_observability.md) seção 9 | Parcial — nove runbooks das capacidades existentes em [`operations/runbooks/`](operations/runbooks/README.md); os doze restantes da lista dependem de capacidades futuras (`OBS-06`) | Parcial: procedimentos executados contra o Compose local (`OBS-05`) |
| BP-DLV-09 | `docs/PROJECT_CHECKLIST.md` | [checklist](PROJECT_CHECKLIST.md) | Coberto | Documental |
| BP-DLV-10 | `SECURITY.md` | [`SECURITY.md`](../SECURITY.md) | Coberto | Entregue para revisão (`FND-07`) |
| BP-DLV-11 | `compose.yaml`, `.github/workflows`, `scripts` e `openapi/` | [ADR-011](adr/ADR-011-deployment-and-observability.md), [CI/CD](operations/CI_CD_STRATEGY.md) | Parcial — `openapi/` depende de `API-03`; os demais chegam com o bootstrap (`FND-06`, `FND-08`) | Parcial: `compose.yaml`, `.github/workflows` e `scripts/` entregues; `openapi/` depende de `API-03` |
| BP-DLV-12 | Código e nomes em inglês; documentação pública em PT-BR | [`CLAUDE.md`](../CLAUDE.md) seção 4, [Git](../.junie/guidelines_git.md) | Coberto | Documental |
| BP-DLV-13 | Não publicar rótulos de fases internas | [`CLAUDE.md`](../CLAUDE.md) seção 4, [Git](../.junie/guidelines_git.md) | Coberto | Documental — busca por rótulos executada nesta revisão ([checklist](PROJECT_CHECKLIST.md), `GOV-17`) |

### 2.10 Operação

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-OPS-01 | Dashboard RED por rota, contagem de rejeições de autorização, pool do banco, quota e backlog | [observabilidade](../.junie/guidelines_observability.md) seção 7, [PRD](product/PRD.md) seção 4.12 | Coberto com ajuste nesta revisão | Não implementado (`OBS-*`) |
| BP-OPS-02 | Não usar tenant ID bruto como label de alta cardinalidade | [ADR-011](adr/ADR-011-deployment-and-observability.md), [observabilidade](../.junie/guidelines_observability.md) | Coberto | Não implementado |
| BP-OPS-03 | Runbooks: suspeita cross-tenant (conter e preservar evidências), noisy neighbor, quota, migração, restauração; medir RTO e RPO | [observabilidade](../.junie/guidelines_observability.md) seção 9, [PRD](product/PRD.md) seção 4.12, [estratégia de testes](testing/TEST_STRATEGY.md) seção 2, [runbooks](operations/runbooks/README.md) | Coberto com ajuste nesta revisão | Parcial: suspeita cross-tenant e migração escritos e executados (`OBS-05`); noisy neighbor, quota e restauração dependem de `OBS-06`; restauração escrita e executada em laboratório (`VAL-03`, em `main`): duração observada ~10 s para 14 KB e ponto de recuperação igual ao início do dump; RTO e RPO de produção não definidos, por falta de volume e ambiente reais |
| BP-OPS-04 | P1: DLQ de webhook, replay, importação em dry-run e relatório de linhas | [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [PRD](product/PRD.md) seção 5 | Coberto | Não implementado |

### 2.11 Definition of Done e plano de execução

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-DOD-01 | Critérios de aceite aprovados; testes reproduzíveis e regressões protegidas; revisão de segurança, contratos, ADRs e documentação atualizados; dashboard e runbook; riscos residuais registrados | [revisão](../.junie/guidelines_code_review.md), [`CLAUDE.md`](../CLAUDE.md) seção 10 | Coberto | Documental |
| BP-DOD-02 | README com quickstart, diagramas e resultados reais; estudo de caso; vídeo de cerca de 4 min (problema → decisão → demo → evidência → limites) | [checklist](PROJECT_CHECKLIST.md) (`REL-02`, `REL-03`, `DOC-*`) | Parcial — o [README](../README.md) tem quickstart, diagramas renderizados com o estado de cada elemento e uma resposta real do ambiente local (`DOC-03`); resultados de produto, estudo de caso e vídeo são microtarefas de release | Parcial: só a fundação tem resultado a mostrar |
| BP-PLN-01 | Datas são metas condicionadas a gates; P0 completo antes do P1; não sacrificar segurança ou testes por prazo | [plano de entrega](DELIVERY_PLAN.md) seção 4, [backlog](product/PRODUCT_BACKLOG.md), [checklist](PROJECT_CHECKLIST.md) (`GOV-12`) | Coberto com ajuste nesta revisão | Documental |
| BP-PLN-02 | Cinco janelas entre 21/12/2026 e 10/01/2027, cada uma com microtarefas e gate; a última inclui release, estudo de caso, vídeo e publicação em rede profissional | [plano de entrega](DELIVERY_PLAN.md) seção 4, [backlog](product/PRODUCT_BACKLOG.md), [checklist](PROJECT_CHECKLIST.md) (`REL-05`) | Coberto com ajuste nesta revisão | Documental |
| BP-PLN-03 | Extrair requisitos, arquitetura, invariantes, contratos, riscos e critérios de aceite para o checklist; apresentar plano de PRs, conflitos e evidências de compatibilidade; executar só a microtarefa aprovada; a cada PR: diff, decisões, comandos, resultados reais, limitações e próxima tarefa; sem merge sem autorização | [checklist](PROJECT_CHECKLIST.md), [plano de entrega](DELIVERY_PLAN.md), [revisão](../.junie/guidelines_code_review.md), este documento | Coberto | Documental |
| BP-PLN-04 | Validar contra as referências oficiais listadas (Spring Boot, Gradle, springdoc, PostgreSQL, OWASP) | [ADR-000](adr/ADR-000-version-baseline.md), [STACK](architecture/STACK.md) | Parcial — parte dos domínios é inacessível pela rede da sessão (`EXT-05`) | Documental (parcial) |

### 2.12 FDE, produto e evidência

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-FDE-01 | Discovery e UAT com organizações fictícias, hipóteses explícitas, dados sintéticos e evidências reais de laboratório; nunca alegar experiência real com cliente | [FDE](fde/README.md), [brief Lume Digital](fde/DISCOVERY_BRIEF_LUME_DIGITAL.md), [brief Vértice Serviços](fde/DISCOVERY_BRIEF_VERTICE_SERVICOS.md), [UAT](fde/UAT_PLAN.md) | Coberto | Documental — UAT não executado |
| BP-FDE-02 | Documentar stakeholders, dor, fluxo atual, restrições, critérios de sucesso, PRD, escopo e integração | [stakeholders](fde/STAKEHOLDER_MAP.md), briefs de discovery, [PRD](product/PRD.md), [matriz de integração](fde/INTEGRATION_MATRIX.md), [rastreabilidade de requisitos](fde/REQUIREMENTS_TRACEABILITY.md) | Coberto | Documental |
| BP-FDE-03 | Documentar piloto, custos, feedback e handoff | [onboarding](fde/ONBOARDING_PLAN.md), [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md) seção 4, [desenho da solução](fde/SOLUTION_DESIGN.md) | Parcial — piloto e handoff são seções; custos são variáveis a definir; não há registro de feedback (depende do UAT executado, `DOC-01`, `DOC-02`) | Documental (parcial) |
| BP-FDE-04 | Simular duas empresas migrando de planilhas | [FDE](fde/README.md), briefs de discovery, [onboarding](fde/ONBOARDING_PLAN.md) | Coberto | Documental |
| BP-FDE-05 | KPIs: tempo de onboarding, sucesso de convite, tarefas concluídas, adoção e consumo | [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md) seção 2 | Coberto | Não implementado — nenhum valor medido |
| BP-FDE-06 | MRR, ARR e churn apenas com dataset hipotético; modelar custo por tenant e planos | [hipóteses e métricas](product/HYPOTHESES_AND_METRICS.md) seção 4, [riscos](product/PRODUCT_RISKS.md) | Coberto — o modelo está esboçado, sem dataset | Documental |
| BP-FDE-07 | UAT em que duas personas operam sem acesso cruzado | [UAT](fde/UAT_PLAN.md), [homologação](fde/HOMOLOGATION_PLAN.md) | Coberto | Não implementado — UAT não executado |

### 2.13 Checkout do plano PRO

Toda a integração financeira permanece **não homologada**: o contrato do provedor só é
considerado validado com a documentação oficial lida e registrada no ADR-007 (`PAY-00`, `EXT-02`).

| ID | Requisito do Blueprint (paráfrase fiel) | Documentos que cobrem | Situação | Evidência de implementação |
|---|---|---|---|---|
| BP-PAY-01 | FREE opera sem cartão; o OWNER contrata o PRO pela área de planos para ir de 5 a 50 projetos ativos | [PRD](product/PRD.md) seção 4.10, [jornadas](product/USER_JOURNEYS.md) | Coberto | Não implementado |
| BP-PAY-02 | Antes de pagar, exibir organização, plano, período de acesso, total em reais e três opções; o usuário pode voltar ao painel sem perder a configuração | [PRD](product/PRD.md) seção 4.10 (FR-PAY-03), [sequência de checkout](architecture/sequence/checkout.md) | Coberto com ajuste nesta revisão | Não implementado |
| BP-PAY-03 | O servidor define preço e período; cada cobrança cobre um período, sem renovação automática | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md), [regras de domínio](product/DOMAIN_RULES.md) | Coberto — preço e período fictícios aguardam `GOV-04` | Não implementado |
| BP-PAY-04 | Pix: QR Code, Copia e Cola e prazo de validade; consultar status; nova cobrança após expiração confirmada | [sequência de checkout](architecture/sequence/checkout.md), [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md) | Coberto | Não implementado |
| BP-PAY-05 | Débito: autenticação 3DS do provedor; em recusa do emissor, oferecer outro meio | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md) | Coberto | Não implementado |
| BP-PAY-06 | Crédito: total à vista com confirmação; SDK do provedor protege os dados do cartão; número completo e CVV nunca são registrados | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [pagamentos](../.junie/guidelines_payments.md), [estratégia de segurança](security/SECURITY_STRATEGY.md) seção 4 | Coberto | Não implementado |
| BP-PAY-07 | Porta `PaymentGateway` com adapter PagBank (API de Pedidos) em sandbox; Cielo como alternativa de outro adapter | [ADR-007](adr/ADR-007-payment-integration-strategy.md) | Coberto | Não implementado |
| BP-PAY-08 | Validar que os três meios estão habilitados na conta | [PRD](product/PRD.md) seção 8 (premissa A2), [riscos](product/PRODUCT_RISKS.md) (R-13) | Coberto | Não implementado — depende de conta sandbox (`EXT-03`) |
| BP-PAY-09 | Em timeout, consultar a cobrança original antes de tentar outra operação | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [pagamentos](../.junie/guidelines_payments.md), [homologação](fde/HOMOLOGATION_PLAN.md) | Coberto | Não implementado |
| BP-PAY-10 | BFF: `POST /organizations/{t}/payments` com `Idempotency-Key` e `GET /organizations/{t}/payments/{id}`; exigir OWNER e validar o tenant; vincular a cobrança à organização, ao plano, ao período e ao identificador do provedor | [PRD](product/PRD.md) seção 4.10, [sequência de checkout](architecture/sequence/checkout.md), [modelo relacional](architecture/data/relational-model.md) | Coberto | Não implementado |
| BP-PAY-11 | Verificar a autenticidade da notificação e consultar o provedor no backend; conferir referência, valor, moeda e status pago | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [sequência de confirmação](architecture/sequence/payment-confirmation.md) | Coberto — o mecanismo de autenticidade depende da documentação oficial; nenhum esquema é presumido | Não implementado |
| BP-PAY-12 | Na mesma transação: registrar a confirmação, ativar o PRO uma única vez e auditar; o retorno do navegador não autoriza a ativação | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [sequência de confirmação](architecture/sequence/payment-confirmation.md) | Coberto | Não implementado |
| BP-PAY-13 | Aceite em sandbox: três meios; retomada após recarregar a página; pendente, recusado ou expirado preserva o plano; clique duplo; notificação repetida ou falsa; valor divergente; acesso cruzado entre organizações | [homologação](fde/HOMOLOGATION_PLAN.md), [UAT](fde/UAT_PLAN.md), [estratégia de testes](testing/TEST_STRATEGY.md) seção 4 | Coberto | Não implementado (`PAY-11`) |
| BP-PAY-14 | Separar a homologação externa da suíte local | [`CLAUDE.md`](../CLAUDE.md) seção 9, [pagamentos](../.junie/guidelines_payments.md), [CI/CD](operations/CI_CD_STRATEGY.md) seção 4 | Coberto | Não implementado |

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
| Tabela `payment_events` e máquina de estados interna de pagamentos | [ADR-007](adr/ADR-007-payment-integration-strategy.md), [máquinas de estado](architecture/data/state-machines.md) | `GOV-05`, `GOV-11` |
| Máquina de estados de tarefas, incluindo bloqueada e cancelada | [regras de domínio](product/DOMAIN_RULES.md) | `GOV-05` |
| Preço e período fictícios do PRO | [regras de domínio](product/DOMAIN_RULES.md) | `GOV-04` |
| Permissões de listar membros e de ler plano e consumo, por papel | [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md) | **Decidida em 2026-12-22 (`GOV-25`)** |
| Regras de nova contratação com PRO vigente, pagamento tardio, estorno e reativação de projeto arquivado | [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md) | `GOV-14` |
| Códigos HTTP além dos listados pelo blueprint (`202`, `204`, `422`) e valores de `code` no formato `<módulo>.<motivo>`, como `entitlements.quota_exceeded` | [backend](../.junie/guidelines_backend.md), [PRD](product/PRD.md) seção 4.11 | Primeiro contrato REST (`API-01`) |
| Nomes das roles de banco, incluindo a role de lookup | [ADR-002](adr/ADR-002-shared-database-row-level-security.md) | `GOV-11` |
| Schema dedicado para as funções de lookup e modelo de propriedade e de privilégios dessas funções (o blueprint exige o lookup restrito, sem fixar o mecanismo) | [ADR-013](adr/ADR-013-lookup-function-ownership.md) | `GOV-23` |
| Acesso da runtime a `provisioning_requests` (resposta por função de lookup) e a `plans` (exceção declarada para catálogo sem dado de cliente); regra nominal para `tenants` como raiz do tenant (o blueprint lista as tabelas globais sem fixar o acesso de cada uma) | [classificação das tabelas sem `tenant_id`](architecture/GLOBAL_TABLES.md) | `GOV-24` (decidida em 2026-12-21, [ADR-014](adr/ADR-014-runtime-access-to-planned-global-tables.md)) |
| Lacunas de produto do discovery simulado: prazo por tarefa, papel financeiro, auditor somente leitura | [rastreabilidade de requisitos](fde/REQUIREMENTS_TRACEABILITY.md) | `GOV-13` |
| Ação `ORGANIZATION_READ` para os cinco papéis: a leitura de uma organização devolve a mesma projeção (identificador, nome, slug, status) que o UC-ORG-02 já mostra a qualquer membro na listagem | [autorização por papel](architecture/AUTHORIZATION.md), [espaço de trabalho](architecture/ORGANIZATION_WORKSPACE.md) | **Aprovada em 2026-12-23** (aceite do `ORG-03`) |
| `ETag`/`If-Match` na alteração da organização, com `400` para `If-Match` ausente até o `API-04` decidir sobre o `428` (ADR-006) | [espaço de trabalho](architecture/ORGANIZATION_WORKSPACE.md) | `ETag`/`If-Match` **aprovados em 2026-12-23**; o `400` temporário segue pendente (`API-04`) |
| Nome de exibição na identidade global (escopo dedicado com só a claim `name`), para as visões de membros | [identidade global](architecture/GLOBAL_IDENTITY.md), seção 11.2; [ADR-015](adr/ADR-015-display-name-writer.md) | **Aprovado em 2026-12-23** (`GOV-27`, W1); implementação em PR |
| Ação `INVITATION_LIST` (OWNER e ADMIN) para listar convites; validade de 7 dias; prova do destinatário por e-mail verificado do provedor no aceite | [convites](architecture/INVITATIONS.md) | **Aprovado em 2026-12-23** (`GOV-29`, `GOV-28`; `GOV-30` direção A). `INVITATION_LIST` e os 7 dias implementados no `ACC-03`; `GOV-30` no `ACC-04` |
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
| `GOV-04` | Preço e período fictícios do PRO | Blueprint silencioso |
| `GOV-05` | Matriz RBAC detalhada e máquinas de estado de tarefas e pagamentos | Extensões da seção 3.3 |
| `GOV-11` | Aceite dos ADRs 001 a 012 | Todos estão `Proposto` |
| `GOV-12` | Prazo × escopo do P0 | Janelas do blueprint são metas condicionadas a gates |
| `GOV-13` | Lacunas de produto do discovery simulado | Blueprint silencioso |
| `GOV-14` | Nova contratação com PRO vigente e reativação de projeto arquivado | Blueprint silencioso |
| `GOV-15` | Significado de `SUSPENDED` para a assinatura e tratamento do vencimento | Blueprint ambíguo (D-05) — **decidida em 2026-12-20**: status armazenado `ACTIVE`/`SUSPENDED`; vencimento derivado do período; estado da organização independente do estado da assinatura. Detalhes ainda abertos estão em D-05 |
| `GOV-16` | Alcance de ADMIN e de MANAGER | Blueprint × proposta mais restritiva (D-06) — **decidida em 2026-12-20**: ADMIN conforme o blueprint; MANAGER limitado aos projetos que gerencia |
| `GOV-21` | Organização suspensa: leitura durante a suspensão, quem suspende e reativa, e período do PRO | Pontos que a decisão `GOV-15` não fecha; o blueprint só diz que o operador não tem acesso implícito |
| `GOV-22` | Débito com 3DS × política de conteúdo sem curinga | Decisão `GOV-20` × orientação do provedor de não restringir domínios no desafio 3DS |
| `GOV-23` | Modelo de propriedade e de privilégios das funções de lookup — **alternativa A2 aprovada como direção em 2026-12-20 e aprovada pelo responsável em 2026-12-21** (ADR-013 `Aceito`); mecanismo implementado e validado com fixtures no `ISO-03`; função de memberships e Tenant Resolver pendentes | O blueprint exige lookup restrito e role mínima, sem fixar o mecanismo; o padrão documentado falhava em PostgreSQL real ([ADR-013](adr/ADR-013-lookup-function-ownership.md)) |
| `GOV-24` | Acesso da runtime às tabelas globais planejadas — **decidida em 2026-12-21**: alternativa A para as duas ([ADR-014](adr/ADR-014-runtime-access-to-planned-global-tables.md)); `provisioning_requests` só com inserção e leitura por função restrita; `plans` com exceção nominal de leitura do catálogo | O modelo relacional previa `SELECT` da runtime nessas tabelas, o que contraria a regra das tabelas globais ([classificação](architecture/GLOBAL_TABLES.md)) |
| `GOV-25` | Questões abertas da matriz RBAC (Q2 a Q5, leitura de plano e consumo) — **decidida em 2026-12-22**: listagem em duas visões, plano para todos, mais de um OWNER, MEMBER sem criar tarefa, ADMIN sem pagamentos | Extensões da seção 3.3 |
| `GOV-26` | Retenção das chaves de idempotência do provisionamento — **aguardando decisão** | ADR-014, item 6 |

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
