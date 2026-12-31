# Arquitetura do Nexus SaaS

> **Summary (EN):** Nexus SaaS is a modular monolith (single deployable, Java 21 + Spring Boot)
> on a shared PostgreSQL database protected by Row-Level Security. Each business capability is a
> module with `domain`, `application` and `adapter` layers; dependencies point inwards and are
> enforced by ArchUnit. Browsers use a session-based BFF (`/app/api/v1`); integrations use JWT
> Bearer (`/api/v1`), with read use cases of their own over the same domain.

Status: **proposta**, conciliada com o Blueprint v3.1 em 2026-12-20
([rastreabilidade](../BLUEPRINT_TRACEABILITY.md)). As decisões estão registradas em
[`docs/adr/`](../adr/README.md); este documento descreve a estrutura resultante. O estado de
implementação de cada parte está em [`PROJECT_CHECKLIST.md`](../PROJECT_CHECKLIST.md).
Diagramas: [`C4/`](C4/) e [`sequence/`](sequence/). As visões renderizadas (SVG e PNG, tema claro
e escuro), com índice, legenda de estado e regras de geração, ficam em
[`diagrams/`](diagrams/README.md).

## 1. Estilo arquitetural

| Decisão | Escolha | ADR |
|---|---|---|
| Estilo de deployment | Monólito modular, um artefato | [ADR-001](../adr/ADR-001-modular-monolith.md) |
| Isolamento de dados | PostgreSQL compartilhado + RLS | [ADR-002](../adr/ADR-002-shared-database-row-level-security.md) |
| Persistência | Spring JDBC / `JdbcClient`, sem ORM | [ADR-003](../adr/ADR-003-spring-jdbc-over-jpa.md) |
| Identidade | Keycloak, OIDC, BFF com sessão + Resource Server | [ADR-004](../adr/ADR-004-oidc-bff-and-resource-server.md) |
| Autorização | RBAC contextual por tenant e por recurso | [ADR-005](../adr/ADR-005-contextual-rbac.md) |
| Consistência | Transação por use case, quota com lock pessimista | [ADR-006](../adr/ADR-006-transactions-and-quota-enforcement.md) |
| Pagamentos | Porta `PaymentGateway`, adapter PagBank, confirmação por consulta | [ADR-007](../adr/ADR-007-payment-integration-strategy.md) |
| Mensageria (P1) | Transactional Outbox + RabbitMQ, at-least-once | [ADR-008](../adr/ADR-008-transactional-outbox-and-rabbitmq.md) |
| Cache (P1) | Redis tenant-scoped, nunca autoridade | [ADR-009](../adr/ADR-009-tenant-scoped-redis-cache.md) |
| Frontend | HTML/CSS/JS + Vite, mesmo origin | [ADR-010](../adr/ADR-010-framework-free-frontend.md) |
| Operação | Docker Compose (conjunto core + profiles opcionais), OpenTelemetry | [ADR-011](../adr/ADR-011-deployment-and-observability.md) |
| Assinaturas | Plano vigente calculado; expiração não destrutiva | [ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md) |
| Versões | Baseline fixada e política de atualização | [ADR-000](../adr/ADR-000-version-baseline.md) |

## 2. Camadas

```
adapter  ──►  application  ──►  domain
(REST, JDBC, gateways, Spring)   (use cases, portas)   (regras, invariantes)
```

| Camada | Contém | Pode depender de | Não pode depender de |
|---|---|---|---|
| `domain` | Aggregates, entidades, value objects, domain services, eventos, erros, validadores | JDK, `shared.domain` | Spring, JDBC, Jakarta, Jackson, qualquer adapter |
| `application` | Use cases, inputs/outputs, portas de saída, autorização, orquestração | `domain`, `shared.application`, API pública de outros módulos | Spring, JDBC, servlet, HTTP, adapters |
| `adapter` | REST, DTOs de transporte, mappers, `JdbcClient`, gateways HTTP, configuração | `application`, `domain`, frameworks | Adapters de outros módulos |

Consequência prática: use cases são instanciados por classes `@Configuration` em
`adapter/config`; a camada de aplicação não usa `@Service`, `@Transactional` nem `@Autowired`.

## 3. Módulos

Pacote base: `com.guilhermedosantoss.nexus`, definido pelo responsável pelo projeto (`GOV-03`).
O grupo do artefato no Gradle acompanha o prefixo (`com.guilhermedosantoss`). A convenção do Java
associa o prefixo a um domínio controlado por quem publica; isso só tem efeito prático se algum
artefato for publicado em repositório público, o que não está previsto para esta aplicação.

A divisão de responsabilidades segue a tabela de módulos do Blueprint v3.1. As tabelas dos módulos
P0 existem, e a fonte de verdade delas são as migrations (`backend/src/main/resources/db/changelog`);
as de `integrations` são previsão, e o módulo ainda não tem código.

| Módulo | Responsabilidade | Tabelas próprias | Prioridade |
|---|---|---|---|
| `shared` | Shared Kernel mínimo: abstrações de use case, `TenantId`, `IdentityId`, `TenantContext`, porta de transação, contrato de autorização (seção 3.4), erros base, paginação por cursor | — | P0 |
| `organizations` | Tenant (organização) e seu ciclo de vida, identidade global, membership, convite, provisionamento atômico, vínculo do service principal, suspensão pelo operador da plataforma e os dados que sustentam a autorização de contexto | `tenants`, `identities`, `memberships`, `invitations`, `provisioning_requests`, `service_principal_links`, `platform_operators`, `organization_status_changes` | P0 |
| `access` | Principal autenticado (issuer + subject), matriz de permissões, tenant resolver; consulta membership por use case de `organizations` (seção 3.4), sem tabelas próprias | — | P0 |
| `entitlements` | Planos FREE/PRO, assinaturas, consumo e limites atômicos; ativa o PRO após a confirmação de `payments`; feature flags por organização (P1) | `plans`, `subscriptions`, `usage` | P0 |
| `projects` | Projetos, atribuição de membros, tarefas, status, responsável e versão; depende de `entitlements` para a quota | `projects`, `project_members`, `tasks` | P0 |
| `payments` | Checkout, cobranças, confirmação, reconciliação, histórico para o Proprietário, deduplicação, porta `PaymentGateway`, notificações financeiras | `payments`, `payment_status_changes`, `payment_divergences`, `payment_checks`, `payment_treatments`, `payment_notifications`, `payment_contradictions` ([pagamentos](PAYMENTS.md)) | P0 |
| `audit` | Trilha append-only de ações de negócio; não decide permissão | `audit_events` | P0 |
| `integrations` | Outbox, relay, jobs, consumers, importação CSV, webhooks de saída; não decide permissão | `outbox_events`, `processed_events`, ... (previstas) | P1 |
| `bootstrap` | `main`, composição da aplicação, configuração transversal (segurança HTTP, erros, observabilidade) | — | P0 |

### 3.1 Estrutura interna de um módulo

```
<module>/
├── domain/
│   └── <conceito>/   um pacote por conceito do negócio (ex.: project, task): aggregates, value
│                     objects, regras e exceções de domínio juntos
├── application/
│   ├── usecase/      interfaces de use case (portas de entrada) + Default*
│   ├── port/         portas de saída (*Repository, *Gateway)
│   └── dto/          records de Input/Output
└── adapter/
    ├── inbound/web/          interface *API (anotações OpenAPI), *Controller, Request/Response
    ├── inbound/schedule/     rotinas agendadas (entitlements, payments)
    ├── inbound/notification/ notificações do provedor de pagamento (payments)
    ├── inbound/security/     registro da identidade no login (access)
    ├── outbound/persistence/ implementações JdbcClient
    ├── outbound/provider/    adapters do provedor de pagamento (payments)
    └── config/               @Configuration do módulo
```

Os diretórios se chamam `inbound`/`outbound` porque o nome completo deixa explícita a direção do
adapter em relação à aplicação: `inbound` recebe chamadas de fora e aciona use cases; `outbound`
implementa portas de saída. É uma escolha de legibilidade, não uma restrição da linguagem: `in`
não é palavra reservada do Java (JLS 21, seção 3.9) e seria um nome de pacote válido.

Criar apenas os diretórios que o módulo efetivamente usa.

### 3.2 Dependências permitidas entre módulos

```mermaid
flowchart TD
    bootstrap --> organizations & access & projects & entitlements & payments & audit & integrations
    access --> organizations
    organizations --> entitlements & audit
    projects --> organizations & entitlements & audit
    payments --> organizations & entitlements & audit
    entitlements --> audit
    integrations --> audit
    organizations & access & projects & entitlements & payments & audit & integrations --> shared
```

Regras:

1. O grafo é **acíclico**; `audit` e `shared` não dependem de nenhum módulo de negócio.
2. Um módulo consome outro **somente** por `application.usecase` e `application.dto` do módulo
   dono. `domain` e `adapter` de um módulo são privados.
3. Quando um módulo precisa de algo de um módulo que já depende dele (ex.: `organizations`
   precisa de uma decisão de autorização, e `access` depende de `organizations`), a dependência é
   invertida por um contrato em `shared` (seção 3.4) ou por uma porta de saída declarada por quem
   consome e implementada por quem fornece. O grafo não ganha a seta contrária.
4. Nenhum módulo de negócio depende de `access`: só o `bootstrap`, que faz a composição.
5. Nenhum módulo executa SQL sobre tabelas de outro módulo. Integridade entre módulos é garantida
   por foreign keys no banco e por chamadas de use case na mesma transação.

### 3.3 Convenção de portas

- **Portas de entrada** = interfaces de use case em `application/usecase`
  (`CreateProjectUseCase` + `DefaultCreateProjectUseCase`).
- **Portas de saída** = interfaces em `application/port`, nomeadas pelo papel:
  `*Repository` (persistência do aggregate do módulo), `*Gateway` (sistema externo),
  `*Provider`/`*Publisher` quando o papel for outro.
- O domínio **não declara portas**. Um domain service que precise de dados os recebe como
  parâmetro do use case.
- Abstrações base em `shared.application`: `UseCase<IN, OUT>`, `UnitUseCase<IN>`,
  `NullaryUseCase<OUT>`.

### 3.4 Autorização entre módulos sem ciclo

O blueprint coloca membership em `organizations` e a decisão de permissão em `access`, cujas
"portas consultam membership". Como `organizations` também precisa de autorização (convidar,
alterar papel), uma dependência direta nos dois sentidos fecharia um ciclo. O desenho adotado:

| Elemento | Onde fica | Papel |
|---|---|---|
| Contrato de autorização (`TenantAccessResolver`, `TenantAccess`, `AuthenticatedIdentity`, `TenantContext`, `PermissionGuard`; vocabulário `Permission`, `ResourceFacts`, `AuthorizationDecision`) | `shared.application`; `TenantRole` em `shared.domain.tenant`; vocabulário em `shared.domain.authorization` | O que controllers e use cases de qualquer módulo conhecem |
| Implementação do contrato, principal (issuer + subject) e matriz `Role → Permission` | `access` | Única autoridade de decisão; deny-by-default |
| Consulta da membership ativa | `access.application.usecase` chama `FindActiveMembershipUseCase` de `organizations` | Sem porta própria em `access`: o use case publicado já é a interface do módulo dono, e uma porta só o repassaria (decisão do `ISO-06`) |
| Use case de consulta de membership e lookup restrito (`SECURITY DEFINER`) | `organizations` | Dono da tabela `memberships` |
| Ligação entre contrato e implementação | `access.adapter.config` | Composição por `@Configuration`; nenhum módulo além do `bootstrap` importa `access` |

Este mecanismo é **derivado da tabela de módulos do blueprint**. A resolução do tenant está
implementada (`ISO-06`, [resolução do tenant](TENANT_ACCESS_RESOLUTION.md)) e é provada por regras
ArchUnit: grafo de módulos acíclico, nenhum módulo além do `bootstrap` depende de `access`, só
`access` cria `TenantContext` e `AuthenticatedIdentity`. A guarda de permissão e a matriz estão
implementadas (`ACC-01`, [autorização por papel](AUTHORIZATION.md)).

## 4. Superfícies HTTP

| Superfície | Prefixo | Autenticação | Proteções | Público |
|---|---|---|---|---|
| BFF | `/app/api/v1` | Sessão (cookie `HttpOnly`, `SameSite=Lax`, sempre `Secure`) após Authorization Code + PKCE | CSRF em mutações, session fixation protection | Browser (frontend same-origin) |
| API de integração | `/api/v1` | JWT Bearer (Client Credentials) | Assinatura, `exp`, `iss`, `aud`, scopes, vínculo do service principal com o tenant | Sistemas externos (M2M) |
| Notificações financeiras | `/webhooks/payments/pagbank` | Mecanismo oficial do provedor + confirmação por consulta autenticada (`PAY-05`) | Sem sessão, dispensa de CSRF só para esta operação, rate limit, corpo limitado, um único método e endereço | PagBank |
| Operação | `/actuator/**` | Nenhuma nos três probes de saúde (`health`, `health/liveness`, `health/readiness`); todo o resto é negado | Só o endpoint `health` é exposto, sem detalhes dos componentes; não há porta de gestão separada | Operação |

BFF e API de integração usam controllers distintos (autenticação e contrato diferentes). A API de
integração só lê projetos e tarefas, por **use cases próprios de leitura** (`*ForIntegrationUseCase`,
`API-07`), sobre o mesmo domínio e a mesma persistência: ela age pela organização, sem pessoa e sem
papel, e por isso é autorizada pelos scopes, e não pela matriz
([API de integração](INTEGRATION_API.md)).

Erros seguem RFC 9457 (`application/problem+json`) com extensões `code`, `correlationId` e
`details`. Recurso de outro tenant responde `404`, nunca `403`, para não confirmar existência.
O vocabulário de erros (`ErrorCode`, `ErrorCategory`, `NexusException`) vive em
`shared.domain.error`, sem HTTP; a tradução para status e documento acontece somente em
`bootstrap.error`, inclusive para falhas anteriores aos controllers (cadeia de segurança, filtros e
dispatch de erro do container). Contrato publicado: [catálogo de erros](../api/ERROR_CATALOG.md).

## 5. Contexto de tenant e transações

```mermaid
sequenceDiagram
    participant C as Controller
    participant A as TenantAccessResolver (contrato em shared, implementação em access)
    participant U as Use Case
    participant T as TenantTransactionRunner (porta)
    participant DB as PostgreSQL
    C->>A: principal + tenantId da rota
    A->>DB: lookup restrito de memberships da identidade (use case de organizations)
    A-->>C: TenantAccess(TenantContext, papel), 404 ou 403 se suspensa
    C->>U: execute(input com TenantContext)
    U->>T: execute(context, trabalho)
    T->>DB: BEGIN
    T->>DB: select set_config('app.tenant_id', $1, true)
    T->>DB: SQL de negócio (filtrado por RLS)
    T->>DB: COMMIT (o contexto morre com a transação)
```

**Estado.** A porta, o adapter JDBC e os value objects estão **implementados** (`ISO-01`) e
provados com PostgreSQL real. O schema `lookup`, seus privilégios e a verificação de catálogo
existem, e a função `lookup.memberships_of_principal` roda no schema real sobre a tabela
`memberships` (`ISO-03`, `ORG-06`; [lookup restrito](RESTRICTED_MEMBERSHIP_LOOKUP.md),
[memberships](MEMBERSHIPS.md)). A raiz do tenant, a tabela `tenants`, existe desde o `ORG-01`
([organização](ORGANIZATION.md)). O `TenantAccessResolver` está implementado (`ISO-06`), a matriz de
permissões decide papel × ação (`ACC-01`), e as rotas de organização do BFF usam os dois. Só quatro
classes de `access.application.usecase` criam um `TenantContext`: `DefaultTenantAccessResolver`
(tenant da rota, conferido contra a membership), `DefaultTenantProvisioning` (organização que está
nascendo), `DefaultTenantJoining` (aceite de convite) e `DefaultSystemTenantAccess` (sem pessoa:
rotinas da plataforma e notificações do provedor de pagamento). Desenho completo, alternativas e provas:
[contexto de tenant por transação](TENANT_TRANSACTION_CONTEXT.md).

- `TenantTransactionRunner` é uma porta em `shared.application.port`, com as operações
  `execute` (leitura e escrita), `read` (somente leitura) e `run` (sem retorno). A implementação,
  `JdbcTenantTransactionRunner`, usa `TransactionTemplate` e define o contexto como **primeiro
  comando** da transação, na mesma conexão em que o trabalho executa.
- O `TenantContext(tenantId, identityId)` é o resultado de uma autorização, não um dado de
  entrada: somente o módulo `access` pode criá-lo (regra ArchUnit). O de uma rotina da plataforma não tem
  pessoa, e só as rotinas citadas pelo nome o pedem ([contexto de tenant](TENANT_TRANSACTION_CONTEXT.md), seção 4). O papel do
  membro não entra no contexto: viaja ao lado, em `TenantAccess`, e é interpretado pela matriz de permissões (`ACC-01`).
- O contexto é local à transação (terceiro argumento `true`): termina no `COMMIT`/`ROLLBACK` e não
  sobrevive à devolução da conexão ao pool.
- Uma chamada aninhada participa da transação aberta **somente** para o mesmo tenant. Tenant
  diferente, escrita dentro de transação somente leitura e transação aberta por outro componente
  são recusados com `TenantTransactionViolationException`, e a transação inteira é marcada para
  rollback.
- Nenhum outro componente demarca transação nem toca em `app.tenant_id`: as duas regras são
  verificadas no build (ArchUnit e varredura do bytecode).
- As policies comparam `tenant_id` com `NULLIF(current_setting('app.tenant_id', true), '')::uuid`.
  Contexto ausente resulta em `NULL` (nenhuma linha visível, nenhum `INSERT` aceito); contexto
  malformado falha no cast. Em ambos os casos o resultado é negação.
- Repositórios tenant-scoped recebem o tenant como parâmetro e chamam
  `TenantTransactionGuard.requireActive(tenantId)` antes de executar SQL (defesa em profundidade
  na aplicação; o banco nega de qualquer forma).
- Leituras que precisam ocorrer **sem** contexto de tenant (por exemplo, memberships de uma
  identidade, convite por hash do token, pagamento pela cobrança que o provedor anunciou) usam
  funções `SECURITY DEFINER` de escopo mínimo, de propriedade de uma role dedicada sem `BYPASSRLS`
  (ver ADR-002; o modelo de propriedade e de privilégios foi decidido no
  [ADR-013](../adr/ADR-013-lookup-function-ownership.md)). A lista fechada das funções aprovadas é
  conferida por teste (`ApprovedLookupAccess`). Não existe repositório genérico cross-tenant.
- Tabelas globais (`identities`, `plans`, `provisioning_requests`, `platform_operators`) não têm
  `tenant_id`; são protegidas por grants mínimos e RLS (ADR-002;
  [classificação das tabelas globais](GLOBAL_TABLES.md)).
- Nomenclatura: **organização** é o termo de produto e o recurso da API (`/organizations`);
  **tenant** é o termo de dados e de isolamento (tabela `tenants`, coluna `tenant_id`,
  `app.tenant_id`). São a mesma entidade.

## 6. Consistência

- Um use case = uma transação curta, exceto fluxos com chamada externa (pagamentos), que são
  divididos em transações separadas com a chamada HTTP entre elas.
- Quota de projetos: lock pessimista (`SELECT ... FOR UPDATE`) na linha de `usage` do tenant,
  sempre adquirido **antes** de qualquer lock em `projects`.
- Atualizações concorrentes de projetos e tarefas: versão inteira no aggregate, `ETag`/`If-Match`
  no contrato e `UPDATE ... WHERE id = ? AND version = ?` na persistência; divergência → `412`.
- Idempotência persistida em tabela com constraint única (chave + escopo) e hash do payload:
  mesma chave e mesmo payload devolvem o resultado original; payload diferente → `409`.

## 7. Topologia de execução

Um único `compose.yaml` na raiz do repositório.

| Ambiente | Componentes | Uso |
|---|---|---|
| Conjunto core (padrão, sem profile) | app, PostgreSQL, Keycloak e o job de migração, que termina antes de a app iniciar ([ADR-018](../adr/ADR-018-separate-migration-job.md)); frontend compilado e servido pela app no mesmo origin (Vite dev fora de container durante o desenvolvimento) | Desenvolvimento diário em máquina de 4 GB, com limites de memória |
| Profile `observability` | + OTel Collector, Prometheus, Grafana, Tempo, Loki | Sob demanda |
| Profile `integration` (P1, **ainda não existe** no `compose.yaml`) | + Redis, RabbitMQ e o worker (mesmo artefato, outro profile do Spring) | Sob demanda |
| CI (GitHub Actions) | Todos os gates, Testcontainers, Playwright, scanners | Fonte de evidência das suítes pesadas |

Profiles do Compose (`observability` e, no P1, `integration`) selecionam **serviços**. Profiles do Spring
selecionam **configuração da aplicação**: `dev` para execução local e `integration` para os
testes de integração. Os dois conceitos são independentes, apesar do nome em comum.

Em produção de referência (não provisionada): app atrás de um proxy TLS, em uma instância enquanto a
sessão do navegador ficar em memória ([ADR-004](../adr/ADR-004-oidc-bff-and-resource-server.md)), PostgreSQL
gerenciado, Keycloak dedicado. O worker P1 é o mesmo artefato executado com outro profile.

## 8. Decisões abertas

Listadas com dono e impacto em [`docs/PROJECT_CHECKLIST.md`](../PROJECT_CHECKLIST.md#decisões-abertas).
