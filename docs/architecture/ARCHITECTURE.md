# Arquitetura do Nexus SaaS

> **Summary (EN):** Nexus SaaS is a modular monolith (single deployable, Java 21 + Spring Boot)
> on a shared PostgreSQL database protected by Row-Level Security. Each business capability is a
> module with `domain`, `application` and `adapter` layers; dependencies point inwards and are
> enforced by ArchUnit. Browsers use a session-based BFF (`/app/api/v1`); integrations use JWT
> Bearer (`/api/v1`). Both delegate to the same use cases.

Status: **proposta inicial**, sem código implementado. As decisões estão registradas em
[`docs/adr/`](../adr/README.md); este documento descreve a estrutura resultante.
Diagramas: [`C4/`](C4/) e [`sequence/`](sequence/).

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
| Operação | Docker Compose por profile, OpenTelemetry | [ADR-011](../adr/ADR-011-deployment-and-observability.md) |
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

Pacote base: `<base>.nexus` (o valor de `<base>` é definido no bootstrap — ver decisão aberta
`GOV-03` no checklist).

| Módulo | Responsabilidade | Tabelas próprias (previstas) | Prioridade |
|---|---|---|---|
| `shared` | Shared Kernel mínimo: abstrações de use case, `TenantId`, `IdentityId`, porta de transação, erros base, paginação por cursor | — | P0 |
| `access` | Identidades globais, memberships, convites, matriz RBAC, resolução do contexto de tenant | `identities`, `memberships`, `invitations` | P0 |
| `organizations` | Ciclo de vida da organização, provisionamento atômico, idempotência de provisionamento | `organizations`, `provisioning_requests` | P0 |
| `entitlements` | Catálogo de planos, assinaturas, consumo e quota | `plans`, `subscriptions`, `usage` | P0 |
| `projects` | Projetos, atribuição de membros, tarefas e máquina de estados | `projects`, `project_members`, `tasks` | P0 |
| `payments` | Cobranças, máquina de estados, gateway, notificações financeiras, ativação | `payments`, `payment_events` | P0 |
| `audit` | Trilha append-only de ações de negócio | `audit_events` | P0 |
| `integrations` | Outbox, relay, consumers, importação CSV, webhooks de saída, feature flags | `outbox_events`, `processed_events`, ... | P1 |
| `bootstrap` | `main`, composição da aplicação, configuração transversal (segurança HTTP, erros, observabilidade) | — | P0 |

### 3.1 Estrutura interna de um módulo

```
<module>/
├── domain/
│   ├── model/        aggregates, entidades, value objects
│   ├── service/      regras que não pertencem a um único aggregate
│   ├── error/        exceções de domínio
│   └── validation/   validadores
├── application/
│   ├── usecase/      interfaces de use case (portas de entrada) + Default*
│   ├── port/         portas de saída (*Repository, *Gateway)
│   └── dto/          records de Input/Output
└── adapter/
    ├── in/api/         interfaces *API com anotações OpenAPI
    ├── in/controller/  *Controller, Request/Response, mappers
    ├── out/persistence/ implementações JdbcClient
    ├── out/gateway/    integrações externas
    └── config/         @Configuration do módulo
```

Criar apenas os diretórios que o módulo efetivamente usa.

### 3.2 Dependências permitidas entre módulos

```mermaid
flowchart TD
    bootstrap --> organizations & access & projects & entitlements & payments & audit & integrations
    organizations --> access & entitlements & audit
    projects --> access & entitlements & audit
    payments --> access & entitlements & audit
    entitlements --> access & audit
    access --> audit
    integrations --> access & audit
    organizations & access & projects & entitlements & payments & audit & integrations --> shared
```

Regras:

1. O grafo é **acíclico**; `audit` e `shared` não dependem de nenhum módulo de negócio.
2. Um módulo consome outro **somente** por `application.usecase` e `application.dto` do módulo
   dono. `domain` e `adapter` de um módulo são privados.
3. Quando o módulo "de baixo" precisa de informação do módulo "de cima" (ex.: `access` precisa
   do status da organização), o módulo de baixo declara uma porta de saída e o de cima a
   implementa (inversão de dependência), preservando o grafo.
4. Nenhum módulo executa SQL sobre tabelas de outro módulo. Integridade entre módulos é garantida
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

## 4. Superfícies HTTP

| Superfície | Prefixo | Autenticação | Proteções | Público |
|---|---|---|---|---|
| BFF | `/app/api/v1` | Sessão (cookie `HttpOnly`, `SameSite=Lax`, `Secure` em HTTPS) após Authorization Code + PKCE | CSRF em mutações, session fixation protection | Browser (frontend same-origin) |
| API de integração | `/api/v1` | JWT Bearer (Client Credentials) | Assinatura, `exp`, `iss`, `aud`, scopes, vínculo do service principal com o tenant | Sistemas externos (M2M) |
| Notificações financeiras | `/webhooks/payments/pagbank` | Mecanismo oficial do provedor + confirmação por consulta autenticada | Sem sessão, sem CSRF, rate limit, corpo limitado | PagBank |
| Operação | `/actuator/**` | Restrito por rede/porta de gestão | Apenas health/info expostos publicamente | Operação |

BFF e API de integração usam controllers distintos (autenticação e contrato diferentes) que
**delegam aos mesmos use cases**. Nenhuma regra é duplicada entre as duas superfícies.

Erros seguem RFC 9457 (`application/problem+json`) com extensões `code`, `correlationId` e
`details`. Recurso de outro tenant responde `404`, nunca `403`, para não confirmar existência.

## 5. Contexto de tenant e transações

```mermaid
sequenceDiagram
    participant C as Controller
    participant A as TenantAccessResolver (access)
    participant U as Use Case
    participant T as TenantTransactionRunner (porta)
    participant DB as PostgreSQL
    C->>A: principal + tenantId da rota
    A->>DB: lookup restrito de memberships da identidade
    A-->>C: TenantContext(tenantId, identityId, role) ou 404
    C->>U: execute(input com TenantContext)
    U->>T: inTenantTransaction(tenantId, trabalho)
    T->>DB: BEGIN
    T->>DB: select set_config('app.tenant_id', $1, true)
    T->>DB: SQL de negócio (filtrado por RLS)
    T->>DB: COMMIT (o contexto morre com a transação)
```

- `TenantTransactionRunner` é uma porta em `shared.application`; a implementação usa
  `TransactionTemplate` e define o contexto como **primeiro comando** da transação.
- O contexto é `SET LOCAL` (terceiro argumento `true`): termina no `COMMIT`/`ROLLBACK` e não
  sobrevive à devolução da conexão ao pool.
- As policies comparam `tenant_id` com `NULLIF(current_setting('app.tenant_id', true), '')::uuid`.
  Contexto ausente resulta em `NULL` (nenhuma linha visível, nenhum `INSERT` aceito); contexto
  malformado falha no cast. Em ambos os casos o resultado é negação.
- Repositórios tenant-scoped recusam executar fora de uma transação com tenant vinculado
  (defesa em profundidade na aplicação; o banco nega de qualquer forma).
- Lookups que precisam ocorrer **antes** de existir contexto de tenant (memberships de uma
  identidade, convite por hash do token, cobrança por referência do provedor) usam funções
  `SECURITY DEFINER` de escopo mínimo, de propriedade de uma role dedicada sem `BYPASSRLS`
  (ver ADR-002). Não existe repositório genérico cross-tenant.
- Tabelas globais (`identities`, `plans`, `provisioning_requests`) não têm `tenant_id`; são
  protegidas por grants mínimos e, no caso de `identities`, por policy própria (ADR-002).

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

| Ambiente | Componentes | Uso |
|---|---|---|
| `core` (padrão) | app, PostgreSQL, Keycloak, frontend (Vite dev ou assets servidos pela app) | Desenvolvimento diário em máquina de 4 GB |
| `observability` | + OTel Collector, Prometheus, Grafana, Tempo, Loki | Sob demanda ou em CI |
| `messaging` (P1) | + RabbitMQ, Redis | Sob demanda ou em CI |
| CI (GitHub Actions) | Todos os gates, Testcontainers, Playwright, scanners | Fonte de evidência das suítes pesadas |

Em produção de referência (não provisionada): app stateless atrás de um proxy TLS, PostgreSQL
gerenciado, Keycloak dedicado. O worker P1 é o mesmo artefato executado com outro profile.

## 8. Decisões abertas

Listadas com dono e impacto em [`docs/PROJECT_CHECKLIST.md`](../PROJECT_CHECKLIST.md#decisões-abertas).
