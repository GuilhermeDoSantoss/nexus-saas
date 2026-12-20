# C4 — Component

> **Summary (EN):** Inside the single Spring Boot application, each business capability is a
> module (`organizations`, `access`, `projects`, `entitlements`, `payments`, `audit`,
> `integrations`, plus `shared` and `bootstrap`). Module dependencies form an acyclic graph and
> every module follows the same `adapter → application → domain` layering, enforced by ArchUnit.

Status: Proposta inicial — sem código implementado.

## 1. Módulos e dependências permitidas

As setas reproduzem exatamente a seção 3.2 de [`ARCHITECTURE.md`](../ARCHITECTURE.md).
Uma seta `A --> B` significa "A pode consumir a API pública de aplicação de B".

```mermaid
flowchart TD
    bootstrap["bootstrap<br/>main, composição, configuração transversal"]
    organizations["organizations<br/>ciclo de vida e provisionamento"]
    projects["projects<br/>projetos, membros do projeto, tarefas"]
    payments["payments<br/>cobranças, gateway, ativação"]
    entitlements["entitlements<br/>planos, assinaturas, quota"]
    access["access<br/>identidades, memberships, convites, RBAC"]
    integrations["integrations — P1<br/>outbox, consumers, CSV, webhooks, flags"]
    audit["audit<br/>trilha append-only"]
    shared["shared<br/>Shared Kernel mínimo"]

    bootstrap --> organizations
    bootstrap --> access
    bootstrap --> projects
    bootstrap --> entitlements
    bootstrap --> payments
    bootstrap --> audit
    bootstrap --> integrations

    organizations --> access
    organizations --> entitlements
    organizations --> audit

    projects --> access
    projects --> entitlements
    projects --> audit

    payments --> access
    payments --> entitlements
    payments --> audit

    entitlements --> access
    entitlements --> audit

    access --> audit

    integrations --> access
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

| Módulo | Responsabilidade | Tabelas próprias previstas | Prioridade |
|---|---|---|---|
| `shared` | Abstrações de use case, `TenantId`, `IdentityId`, porta `TenantTransactionRunner`, erros base, paginação por cursor | — | P0 |
| `access` | Identidades globais, memberships, convites, matriz RBAC, `TenantAccessResolver` | `identities`, `memberships`, `invitations` | P0 |
| `organizations` | Organização, provisionamento atômico, idempotência de provisionamento | `organizations`, `provisioning_requests` | P0 |
| `entitlements` | Catálogo de planos, assinaturas, consumo e quota | `plans`, `subscriptions`, `usage` | P0 |
| `projects` | Projetos, atribuição de membros, tarefas e máquina de estados | `projects`, `project_members`, `tasks` | P0 |
| `payments` | Cobranças, máquina de estados, `PaymentGateway`, notificações, ativação | `payments`, `payment_events` | P0 |
| `audit` | Trilha append-only de ações de negócio | `audit_events` | P0 |
| `integrations` | Outbox, relay, consumers, importação CSV, webhooks de saída, feature flags | `outbox_events`, `processed_events` e outras | P1 |
| `bootstrap` | `main`, composição, segurança HTTP, tratamento de erros, observabilidade | — | P0 |

## 2. Anatomia de um módulo (exemplo: `projects`)

```mermaid
flowchart LR
    client["Browser via BFF<br/>ou integrador via /api/v1"]

    subgraph projects["Módulo projects"]
        subgraph ain["adapter/in"]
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

        subgraph aout["adapter/out"]
            repo["JdbcProjectRepository<br/>JdbcClient parametrizado"]
        end

        cfg["adapter/config<br/>@Configuration instancia os use cases"]
    end

    subgraph others["API pública de outros módulos"]
        accessApi["access<br/>TenantAccessResolver, autorização"]
        entApi["entitlements<br/>reserva de quota"]
        auditApi["audit<br/>registro de evento"]
    end

    tx["shared<br/>TenantTransactionRunner — porta"]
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
    duc --> accessApi
    duc --> entApi
    duc --> auditApi
    cfg -. "compõe" .-> duc
    cfg -. "compõe" .-> repo
```

Os nomes de classes acima ilustram a convenção; a lista definitiva nasce nas microtarefas de
implementação. Módulos com integração externa (por exemplo `payments`) têm, em `adapter/out`,
um `gateway/` ao lado de `persistence/`.

## Regras e invariantes representadas

1. **Grafo acíclico.** `audit` e `shared` não dependem de nenhum módulo de negócio.
2. **API pública de módulo.** Um módulo consome outro somente por `application.usecase` e
   `application.dto` do módulo dono. `domain` e `adapter` são privados.
3. **Inversão quando necessário.** Se o módulo "de baixo" precisa de dado do módulo "de cima"
   (ex.: `access` precisa do status da organização), ele declara uma porta de saída e o módulo
   de cima a implementa. O grafo não muda.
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
