# Modelo conceitual

> **Summary (EN):** A global `Identity` joins one or more `Organization`s (tenants) through
> `Membership`s. Each organization owns its invitations, subscription, usage counter, projects,
> tasks, payments and audit events. Aggregates are small and each belongs to exactly one module.

Status: implementado nos módulos P0 — conciliado com o Blueprint v3.1 em 2026-12-20.

## 1. Entidades e relacionamentos

```mermaid
classDiagram
    direction LR

    class Identity {
        <<Aggregate Root - global>>
        IdentityId id
        issuer
        subject
        displayName
    }
    class Organization {
        <<Aggregate Root - tenant>>
        TenantId id
        slug
        name
        OrganizationStatus status
    }
    class Membership {
        <<Aggregate Root>>
        TenantId tenantId
        IdentityId identityId
        Role role
        MembershipStatus status
    }
    class Invitation {
        <<Aggregate Root>>
        InvitationId id
        email
        Role role
        tokenHash
        expiresAt
        InvitationStatus status
    }
    class Plan {
        <<Catalogue - global>>
        PlanCode code
        projectLimit
        Money price
        periodDays
    }
    class Subscription {
        <<Aggregate Root>>
        SubscriptionId id
        SubscriptionStatus status
        startsAt
        endsAt
    }
    class Usage {
        <<Aggregate Root>>
        activeProjects
    }
    class Project {
        <<Aggregate Root>>
        ProjectId id
        name
        ProjectStatus status
        version
    }
    class ProjectMember {
        <<Entity of Project>>
        assignedAt
    }
    class Task {
        <<Aggregate Root>>
        TaskId id
        title
        TaskStatus status
        version
    }
    class Payment {
        <<Aggregate Root>>
        PaymentId id
        Money amount
        PaymentMethod method
        PaymentStatus status
        ProviderReference providerReference
        PaymentPeriod period
    }
    class AuditEvent {
        <<Append-only record>>
        action
        resourceType
        resourceId
        occurredAt
        correlationId
    }

    Identity "1" --> "0..*" Membership : participa por
    Organization "1" --> "1..*" Membership : possui
    Organization "1" --> "0..*" Invitation : emite
    Membership "1" --> "0..*" Invitation : convida
    Invitation "0..1" --> "0..1" Identity : aceito por
    Organization "1" --> "1..*" Subscription : contrata
    Subscription "0..*" --> "1" Plan : referencia
    Organization "1" --> "1" Usage : consome
    Organization "1" --> "0..*" Project : possui
    Project "1" *-- "0..*" ProjectMember : atribui
    ProjectMember "0..*" --> "1" Membership : refere
    Project "1" --> "0..*" Task : contém
    Task "0..*" --> "0..1" ProjectMember : responsável
    Organization "1" --> "0..*" Payment : paga
    Payment "0..*" --> "1" Membership : solicitado por OWNER
    Payment "0..*" --> "1" Plan : contrata
    Payment "1" --> "0..1" Subscription : ativa
    Organization "1" --> "0..*" AuditEvent : registra
    AuditEvent "0..*" --> "0..1" Identity : ator, quando é uma pessoa
```

## 2. Fronteiras de aggregates por módulo

```mermaid
flowchart TB
    subgraph organizations["organizations"]
        organization["Organization<br/>id = tenant id"]
        identity["Identity<br/>global, sem tenant"]
        membership["Membership"]
        invitation["Invitation"]
    end
    subgraph access["access — sem aggregates persistidos"]
        matrix["Principal e matriz Role → Permission"]
    end
    subgraph entitlements["entitlements"]
        plan["Plan<br/>catálogo global"]
        subscription["Subscription"]
        usage["Usage"]
    end
    subgraph projects["projects"]
        project["Project<br/>+ ProjectMember"]
        task["Task"]
    end
    subgraph payments["payments"]
        payment["Payment"]
    end
    subgraph audit["audit"]
        auditEvent["AuditEvent<br/>append-only"]
    end

    membership -. "por id" .-> identity
    membership -. "por tenant id" .-> organization
    invitation -. "por tenant id" .-> organization
    subscription -. "por código" .-> plan
    subscription -. "por tenant id" .-> organization
    usage -. "por tenant id" .-> organization
    project -. "por identidade" .-> membership
    task -. "por id; responsável é participante" .-> project
    payment -. "por identidade" .-> membership
    payment -. "por código" .-> plan
    subscription -. "por id" .-> payment
    auditEvent -. "por valor" .-> identity
    matrix -. "consulta por use case" .-> membership
```

As referências entre aggregates são **por identificador** (linhas tracejadas), nunca por objeto.
Um aggregate é carregado, alterado e persistido como unidade por seu próprio repositório.

## 3. Glossário

| Conceito | Definição | Módulo dono |
|---|---|---|
| Identity | Pessoa autenticada, identificada globalmente por `issuer` + `subject` do provedor de identidade. Não pertence a um tenant. Um service principal não é uma identidade: tem vínculo próprio com a organização, em `service_principal_links` ([ADR-016](../../adr/ADR-016-service-principal-links.md)). | `organizations` |
| Organization | A empresa cliente; nos dados, o **tenant** (tabela `tenants`). Seu identificador é o tenant ID. Estados `ACTIVE` e `SUSPENDED`. | `organizations` |
| Membership | Vínculo entre uma identidade e uma organização, com exatamente um papel (`OWNER`, `ADMIN`, `MANAGER`, `MEMBER`, `VIEWER`). Identificada pelo par tenant + identidade. | `organizations` |
| Invitation | Convite de uso único para um destinatário pretendido, com expiração e papel de entrada. Só o hash do token é armazenado. | `organizations` |
| Plan | Item do catálogo controlado pelo backend (`FREE`, `PRO`): limite de projetos ativos, preço e período. | `entitlements` |
| Subscription | Plano de uma organização em um período. Status armazenado `ACTIVE` ou `SUSPENDED`; o vencimento é derivado da data de fim. | `entitlements` |
| Principal e matriz de permissões | Identidade autenticada na requisição (issuer + subject) e a tabela estática `Role → Permission` que decide autorização. Não são persistidos. | `access` |
| Usage | Contador de consumo da organização (projetos ativos), protegido por lock na criação de projetos. | `entitlements` |
| Project | Unidade de trabalho da organização; `ACTIVE` ou `ARCHIVED`. Inclui a lista de membros atribuídos. | `projects` |
| Task | Item de trabalho de um projeto, com responsável opcional e máquina de estados. | `projects` |
| Payment | Cobrança de contratação do PRO: valor, método, estado, referência do provedor e período contratado. | `payments` |
| AuditEvent | Registro imutável de uma ação de negócio: quem, o quê, sobre qual recurso, quando. Quem agiu é uma pessoa, um operador da plataforma ou o próprio sistema. | `audit` |

## Regras e invariantes representadas

- Uma identidade pode participar de **várias** organizações; em cada uma tem **no máximo uma**
  membership.
- Toda organização tem **pelo menos um** `OWNER` ativo (o último não pode ser removido nem
  rebaixado).
- Toda organização tem **exatamente uma** linha de `Usage` e **exatamente uma** assinatura
  vigente em qualquer instante.
- Uma tarefa pertence a **um** projeto do **mesmo** tenant; seu responsável, quando existe, é um
  participante desse projeto (`ProjectMember`).
- Um pagamento confirmado ativa **no máximo uma** assinatura PRO.
- `AuditEvent` nunca é alterado nem removido.

## Decisões de modelagem

| Decisão | Justificativa | Alternativa descartada |
|---|---|---|
| `Task` é aggregate root próprio, não entidade de `Project` | Tarefas são atualizadas com alta frequência e têm controle de versão próprio (`ETag`); carregar o projeto inteiro a cada alteração geraria contenção. | Tarefas dentro do aggregate `Project` |
| `ProjectMember` é entidade do aggregate `Project` | A lista de atribuídos só faz sentido junto do projeto e muda pouco. | Aggregate separado |
| `Usage` separado de `Subscription` | `Usage` é o ponto de lock da quota; isolar o contador reduz a duração e o escopo do lock. | Contador na assinatura |
| `Identity` global, sem `tenant_id` | Necessário para uma pessoa atuar em mais de uma organização. | Usuário duplicado por tenant |
| `Plan` como catálogo global somente leitura em runtime | Preço e limite não podem ser alterados por parâmetros do browser. | Plano definido por tenant |

## ADRs relacionados

- [ADR-001 — Monólito modular](../../adr/ADR-001-modular-monolith.md)
- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
