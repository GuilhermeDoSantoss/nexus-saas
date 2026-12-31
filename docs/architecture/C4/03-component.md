# C4 — Component

> **Summary (EN):** Inside the single Spring Boot application, each business capability is a
> module (`organizations`, `access`, `projects`, `entitlements`, `payments`, `audit`,
> `integrations`, plus `shared` and `bootstrap`). Module dependencies form an acyclic graph and
> every module follows the same `adapter → application → domain` layering, enforced by ArchUnit.

Status: módulos P0 implementados; `integrations` (P1) ainda não tem código. Conciliada com a tabela de
módulos do Blueprint v3.1 em 2026-12-20.

## 1. Módulos e dependências permitidas

As setas reproduzem exatamente a seção 3.2 de [`ARCHITECTURE.md`](../ARCHITECTURE.md).
Uma seta `A --> B` significa "A pode consumir a API pública de aplicação de B".

```mermaid
flowchart TD
    bootstrap["bootstrap<br/>main, composição, configuração transversal"]
    organizations["organizations<br/>tenant, identidade, membership, convite, provisionamento"]
    projects["projects<br/>projetos, membros do projeto, tarefas"]
    payments["payments<br/>cobranças, gateway, ativação"]
    entitlements["entitlements<br/>planos, assinaturas, quota"]
    access["access<br/>principal, matriz de permissões, tenant resolver"]
    integrations["integrations — P1<br/>outbox, consumers, CSV, webhooks"]
    audit["audit<br/>trilha append-only"]
    shared["shared<br/>Shared Kernel mínimo"]

    bootstrap --> organizations
    bootstrap --> access
    bootstrap --> projects
    bootstrap --> entitlements
    bootstrap --> payments
    bootstrap --> audit
    bootstrap --> integrations

    access --> organizations

    organizations --> entitlements
    organizations --> audit

    projects --> organizations
    projects --> entitlements
    projects --> audit

    payments --> organizations
    payments --> entitlements
    payments --> audit

    entitlements --> audit

    integrations --> audit

    organizations --> shared
    access --> shared
    projects --> shared
    entitlements --> shared
    payments --> shared
    audit --> shared
    integrations --> shared

    style integrations stroke-dasharray: 5 5
```

| Módulo | Responsabilidade | Tabelas próprias | Prioridade |
|---|---|---|---|
| `shared` | Abstrações de use case, `TenantId`, `IdentityId`, `TenantContext`, porta `TenantTransactionRunner`, contrato de autorização, erros base, paginação por cursor | — | P0 |
| `organizations` | Tenant (organização), identidade global, membership, convite, provisionamento atômico, idempotência de provisionamento, vínculo do service principal, suspensão pelo operador da plataforma | `tenants`, `identities`, `memberships`, `invitations`, `provisioning_requests`, `service_principal_links`, `platform_operators`, `organization_status_changes` | P0 |
| `access` | Principal (issuer + subject), matriz de permissões, implementação do `TenantAccessResolver` (`ISO-06`); consulta membership pelo use case publicado de `organizations` | — | P0 |
| `entitlements` | Catálogo de planos, assinaturas, consumo e quota; ativa o PRO após confirmação de `payments`; feature flags por organização (P1) | `plans`, `subscriptions`, `usage` | P0 |
| `projects` | Projetos, atribuição de membros, tarefas e máquina de estados | `projects`, `project_members`, `tasks` | P0 |
| `payments` | Cobranças, máquina de estados, `PaymentGateway`, notificações, ativação | `payments`, `payment_status_changes`, `payment_divergences`, `payment_checks`, `payment_treatments`, `payment_notifications`, `payment_contradictions` | P0 |
| `audit` | Trilha append-only de ações de negócio | `audit_events` | P0 |
| `integrations` | Outbox, relay, consumers, importação CSV, webhooks de saída | `outbox_events`, `processed_events` e outras (previstas) | P1 |
| `bootstrap` | `main`, composição, segurança HTTP, tratamento de erros, observabilidade | — | P0 |

## 2. Anatomia de um módulo (exemplo: `projects`)

```mermaid
flowchart LR
    client["Browser via BFF"]

    subgraph projects["Módulo projects"]
        subgraph ain["adapter/inbound"]
            apiI["ProjectAPI<br/>interface com contrato OpenAPI"]
            ctrl["ProjectController<br/>valida, converte, delega"]
            dto["Request / Response DTOs<br/>e mappers"]
        end

        subgraph appl["application"]
            uc["CreateProjectUseCase<br/>porta de entrada"]
            duc["DefaultCreateProjectUseCase<br/>orquestração e autorização"]
            io["Input / Output<br/>records imutáveis"]
            port["ProjectRepository<br/>porta de saída"]
        end

        subgraph dom["domain"]
            agg["Project, Task<br/>aggregates e invariantes"]
            vo["Value objects<br/>ProjectId, TaskStatus"]
            err["Erros de domínio"]
        end

        subgraph aout["adapter/outbound"]
            repo["JdbcProjectRepository<br/>JdbcClient parametrizado"]
        end

        cfg["adapter/config<br/>@Configuration instancia os use cases"]
    end

    subgraph others["API pública de outros módulos"]
        orgApi["organizations<br/>consulta de membership"]
        entApi["entitlements<br/>reserva de quota"]
        auditApi["audit<br/>registro de evento"]
    end

    tx["shared<br/>TenantTransactionRunner — porta"]
    authz["shared<br/>contrato de autorização<br/>implementado por access"]
    db[("PostgreSQL<br/>tabelas projects, project_members, tasks")]

    client --> apiI
    apiI -. "implementada por" .-> ctrl
    ctrl --> dto
    ctrl --> uc
    uc -. "implementada por" .-> duc
    duc --> io
    duc --> agg
    agg --> vo
    agg --> err
    duc --> port
    port -. "implementada por" .-> repo
    repo --> db
    duc --> tx
    duc --> authz
    duc --> orgApi
    duc --> entApi
    duc --> auditApi
    cfg -. "compõe" .-> duc
    cfg -. "compõe" .-> repo
```

O exemplo segue a criação de projeto pelo BFF; o módulo tem outros use cases e, para a API de
integração, um controller e use cases próprios de leitura. `payments`, que fala com um sistema
externo, tem em `adapter/outbound` um pacote `provider/` ao lado de `persistence/`.

## Regras e invariantes representadas

1. **Grafo acíclico.** `audit` e `shared` não dependem de nenhum módulo de negócio.
2. **API pública de módulo.** Um módulo consome outro somente por `application.usecase` e
   `application.dto` do módulo dono. `domain` e `adapter` são privados.
3. **Inversão quando necessário.** `access` depende de `organizations` para consultar
   membership; `organizations` e os demais módulos obtêm a decisão de autorização por um contrato
   em `shared`, implementado por `access` e ligado pelo `bootstrap`
   ([`ARCHITECTURE.md`, seção 3.4](../ARCHITECTURE.md#34-autorização-entre-módulos-sem-ciclo)).
   Nenhum módulo de negócio depende de `access`; o grafo continua acíclico.
4. **Sem SQL cruzado.** Nenhum módulo lê ou escreve tabelas de outro. A integridade entre
   módulos vem de foreign keys e de chamadas de use case na mesma transação.
5. **Camadas.** `domain` é Java puro; `application` não conhece Spring, JDBC nem HTTP; os use
   cases são instanciados por `@Configuration` em `adapter/config`.
6. **Controllers finos.** Validam, convertem, delegam e traduzem a resposta. Nenhuma regra de
   negócio.
7. **Portas.** Entrada = interfaces em `application/usecase`. Saída = interfaces em
   `application/port`. O domínio não declara portas.

## Como as regras são protegidas

| Regra | Proteção |
|---|---|
| Direção das dependências entre camadas | ArchUnit — violação quebra o build |
| Fronteiras e ausência de ciclos entre módulos | ArchUnit |
| Domínio e aplicação livres de framework | ArchUnit (pacotes proibidos) |
| Ausência de acesso cruzado a tabelas | Revisão de código + testes de integração por módulo |

## Caminhos de falha de design a observar

| Sintoma | Causa provável | Correção |
|---|---|---|
| Módulo precisa importar `domain` de outro | Contrato público insuficiente | Expor um use case ou DTO no módulo dono |
| Surge uma seta que fecha ciclo | Responsabilidade no módulo errado | Inverter a dependência com uma porta ou mover a regra |
| `shared` cresce com regras de negócio | Shared Kernel usado como atalho | Devolver a regra ao módulo dono |

## ADRs relacionados

- [ADR-001 — Monólito modular](../../adr/ADR-001-modular-monolith.md)
- [ADR-003 — Spring JDBC em vez de JPA](../../adr/ADR-003-spring-jdbc-over-jpa.md)
- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
