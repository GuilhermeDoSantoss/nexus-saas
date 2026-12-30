# Sequência — Criação de projeto com quota

> **Summary (EN):** Project creation and quota consumption happen in one tenant-scoped
> transaction. A pessimistic lock on the tenant's `usage` row serializes concurrent creations,
> so the plan limit can never be exceeded. The lock on `usage` is always taken before any lock
> on `projects`.

Status: **Implementada em 2026-12-24** (`PRJ-01`, `ENT-02`, `ENT-03`) e aceita em 2026-12-25. O desenho
abaixo foi seguido com um passo a mais: depois de reservar a vaga, a transação trava a membership de
quem cria (`FOR SHARE`) e reconfere o papel na matriz, e a atribuição de quem cria ao projeto é
gravada antes da auditoria. Descrição completa, decisões e provas em
[criação de projetos](../PROJECTS.md).

```mermaid
sequenceDiagram
    autonumber
    participant B as Cliente
    participant C as ProjectController
    participant R as TenantAccessResolver
    participant UC as CreateProjectUseCase
    participant Q as entitlements - reserva de quota
    participant AU as audit - registro de evento
    participant T as TenantTransactionRunner
    participant DB as PostgreSQL

    B->>C: POST /app/api/v1/organizations/{tenantId}/projects
    C->>R: Principal + tenantId da rota
    R-->>C: TenantContext
    C->>UC: execute com TenantContext e dados do projeto
    UC->>UC: Autoriza: a role pode criar projetos?
    alt Role sem permissão
        UC-->>C: Negado
        C-->>B: 403 Problem Details
    else Autorizado
        UC->>T: Transação tenant-scoped
        T->>DB: BEGIN
        T->>DB: set_config app.tenant_id, local à transação
        UC->>Q: Reservar uma vaga de projeto
        Q->>DB: SELECT usage FOR UPDATE
        Note over Q,DB: Lock pessimista na linha de usage do tenant.<br/>Criações concorrentes do mesmo tenant aguardam aqui.
        Q->>DB: SELECT assinatura vigente e limite do plano
        Q->>Q: Plano efetivo: PRO somente com status ACTIVE e dentro da vigência, senão FREE
        alt active_projects maior ou igual ao limite
            Q-->>UC: Quota excedida
            T->>DB: ROLLBACK
            UC-->>C: Quota excedida
            C-->>B: 409 Problem Details com code entitlements.quota_exceeded
        else Há vaga
            Q->>DB: UPDATE usage incrementa active_projects
            Q-->>UC: Vaga reservada
            UC->>DB: INSERT projects com status ACTIVE e version 0
            UC->>AU: Registrar projeto criado
            AU->>DB: INSERT audit_events
            T->>DB: COMMIT
            Note over T,DB: O COMMIT libera o lock de usage<br/>e encerra o contexto de tenant
            UC-->>C: Projeto criado
            C-->>B: 201 com Location e ETag
        end
    end
```

## Regras e invariantes representadas

- **Quota atômica.** Verificar o limite, inserir o projeto e incrementar o consumo ocorrem na
  mesma transação. Não existe intervalo em que o limite possa ser ultrapassado.
- **Serialização por tenant.** O lock é na linha de `usage` **do tenant**; organizações
  diferentes não disputam o mesmo lock.
- **Ordem de locks consistente:** `usage` sempre antes de `projects`. O arquivamento, que
  libera quota, segue a mesma ordem. Isso evita deadlocks entre criação e arquivamento.
- **Plano efetivo calculado no momento da verificação**, com o relógio do banco: uma
  assinatura `PRO` fora da vigência, ou com status `SUSPENDED`, vale como `FREE`. O vencimento
  não é um status armazenado; é derivado do período (decisão `GOV-15`, 2026-12-20).
- **PostgreSQL é a autoridade da quota.** Nenhum cache participa desta decisão.
- **Comunicação entre módulos por use case.** `projects` não lê `usage` nem `subscriptions`;
  ele chama a API de aplicação de `entitlements` dentro da mesma transação.
- **Auditoria na mesma transação.** Projeto criado sem evento de auditoria, ou o inverso, não
  existe.
- **Sem chamadas externas** dentro da transação; a transação é curta.

## Cenário de concorrência

Com cinco vagas restantes e vinte requisições simultâneas, as transações formam fila no lock
de `usage`. As cinco primeiras incrementam o contador e confirmam; as quinze seguintes leem o
contador já no limite e são rejeitadas. É o critério de aceite do `ENT-03`, provado por
`ProjectQuotaConcurrencyIntegrationTest` contra PostgreSQL real; o resultado está no
[checklist](../../PROJECT_CHECKLIST.md).

## Caminhos de falha

| Situação | Resultado |
|---|---|
| Quota esgotada | `409` com `code` `entitlements.quota_exceeded`; nada é criado; a rejeição alimenta a métrica de quota rejeitada |
| Falha no `INSERT` do projeto ou da auditoria | `ROLLBACK`; o incremento de `usage` é desfeito junto |
| Linha de `usage` ausente | Erro interno tratado como falha fechada; nunca criar projeto sem contador |
| Espera longa pelo lock | Timeout de lock configurado; a requisição falha e pode ser repetida |
| Assinatura `PRO` expirada ou `SUSPENDED`, com projetos ativos acima do limite `FREE` | Novas criações rejeitadas com `409` e `code` `entitlements.quota_exceeded` até o consumo ficar abaixo do limite (arquivando projetos) ou o PRO ser renovado; nenhum projeto ou tarefa é excluído ou arquivado, e os existentes continuam legíveis e editáveis (`GOV-15`) |
| Organização `SUSPENDED` | `403` com `code` específico na resolução do contexto, antes da transação; nada é criado (`GOV-15`) |

## Pontos confirmados na implementação

- **Código HTTP da quota excedida:** `409 entitlements.quota_exceeded`, no
  [catálogo de erros](../../api/ERROR_CATALOG.md).
- **Idempotência da criação de projeto:** não implementada nem exigida por contrato; alternativas
  registradas em [criação de projetos](../PROJECTS.md), seção 8.
- **Atribuição automática do criador:** implementada na mesma transação, para qualquer papel
  (FR-PRJ-02).
- **Liberação de quota no arquivamento:** implementada pelo `PRJ-04`, pela mesma linha de `usage` e
  na mesma ordem de locks ([arquivamento](../PROJECT_ARCHIVING.md)).

## ADRs relacionados

- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
