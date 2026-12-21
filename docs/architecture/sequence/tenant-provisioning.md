# Sequência — Provisionamento de organização

> **Summary (EN):** `POST /organizations` with an `Idempotency-Key` creates, in a single
> transaction, the idempotency record, the organization, the OWNER membership, the FREE
> subscription, the usage row and the audit event. The identity already exists: it is registered
> at login (`IAM-02`, `IAM-04`) and taken from the session. A replay with the same
> payload returns the original result; a different payload is rejected with `409`. Concurrent
> duplicates are resolved by a unique constraint.

Status: Proposta — sem código implementado. Pertence ao `ORG-02`; o `ORG-01` entrega a
organização (tabela `tenants`, aggregate e ciclo de vida), sem rota de criação, e o `ORG-06`
entrega `memberships`. O acesso a `provisioning_requests` foi decidido na `GOV-24`
([ADR-014](../../adr/ADR-014-runtime-access-to-planned-global-tables.md)): a runtime só insere, e
o ramo de replay lê o resultado anterior por uma função de lookup restrita. Ponto aberto do
`ORG-02`: abrir o contexto de um tenant recém-gerado para a identidade autenticada, sem que isso
sirva para entrar em um tenant existente ([organização](../ORGANIZATION.md), seção 4).
Revisado em 2026-12-21: a identidade deixou de ser criada aqui, porque o login já a registra.

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser
    participant C as OrganizationController
    participant UC as CreateOrganizationUseCase
    participant T as TenantTransactionRunner
    participant DB as PostgreSQL

    B->>C: POST /app/api/v1/organizations<br/>Idempotency-Key, name, slug
    C->>C: Valida sessão, CSRF, header e payload
    alt Idempotency-Key ausente ou payload inválido
        C-->>B: 400 Problem Details
    else Requisição válida
        C->>UC: execute com o IdentityId da sessão, chave e payload
        UC->>UC: Calcula payload_hash e gera tenantId UUID v4
        UC->>T: Transação com tenantId novo
        T->>DB: BEGIN
        T->>DB: set_config app.tenant_id com o tenantId novo, local à transação
        UC->>DB: INSERT provisioning_requests (identidade, operação, chave, impressão digital)<br/>ON CONFLICT DO NOTHING
        alt Linha inserida - primeira execução
            UC->>DB: INSERT tenants
            alt Slug já utilizado
                DB-->>UC: Violação de unicidade
                T->>DB: ROLLBACK
                UC-->>C: Conflito de slug
                C-->>B: 409 Problem Details
            else Slug disponível
                UC->>DB: INSERT memberships com role OWNER
                UC->>DB: INSERT subscriptions com plano FREE
                UC->>DB: INSERT usage com active_projects 0
                UC->>DB: INSERT audit_events - organização provisionada
                T->>DB: COMMIT
                UC-->>C: Organização criada
                C-->>B: 201 com Location
            end
        else Conflito - a chave já existe para esta identidade
            UC->>DB: Função de lookup restrita: resultado da identidade, operação e chave<br/>(a runtime não tem SELECT na tabela)
            T->>DB: ROLLBACK da tentativa
            alt payload_hash igual
                UC->>T: Transação com o tenant_id registrado
                T->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: SELECT tenants
                T->>DB: COMMIT
                UC-->>C: Resultado original
                C-->>B: Mesma resposta da operação original
            else payload_hash diferente
                UC-->>C: Chave reutilizada com outro payload
                C-->>B: 409 Problem Details
            end
        end
    end
```

## Regras e invariantes representadas

- **Atomicidade:** organização, membership `OWNER`, assinatura `FREE`, linha de
  `usage`, auditoria e registro de idempotência são confirmados juntos ou não existem. Não há
  organização sem `OWNER`, sem plano ou sem contador de consumo.
- **Idempotência persistida:** a chave tem escopo por identidade e operação
  (`UNIQUE (identity_id, operation, idempotency_key)`) e guarda a impressão digital do comando.
  Outra identidade com a mesma chave tem um registro independente e nunca vê o resultado desta. Mesma chave e mesmo
  payload devolvem o resultado original; mesma chave e payload diferente resultam em `409`.
- **Concorrência resolvida pelo banco:** em duas requisições simultâneas com a mesma chave, o
  segundo `INSERT` em `provisioning_requests` espera o primeiro terminar. Se o primeiro
  confirmar, o segundo cai no ramo de replay; se o primeiro abortar, o segundo prossegue como
  primeira execução.
- **RLS desde o primeiro `INSERT`:** o tenant ID é gerado pela aplicação e definido como
  contexto antes das inserções, de modo que `WITH CHECK` valida todas as linhas do novo tenant.
  Não há bypass de RLS no provisionamento.
- **A primeira organização não exige membership.** Criar uma organização exige só a identidade
  autenticada; o `OWNER` nasce na mesma transação. Isso não dá acesso a nenhuma organização
  existente: operações sobre uma organização passam pelo Tenant Resolver (`ISO-06`).
- **O criador é o principal autenticado.** O `OWNER` inicial é o `IdentityId` da sessão, registrado
  no login; nunca vem do payload.
- **Slug único global:** garantido por constraint; a aplicação não depende de "verificar
  antes de inserir".

## Caminhos de falha

| Situação | Resultado |
|---|---|
| Falha em qualquer `INSERT` (ex.: membership) | `ROLLBACK` completo; nenhuma linha persiste, inclusive o registro de idempotência; a mesma chave pode ser reenviada |
| Slug duplicado | `409`; nada é criado |
| Mesma chave, mesmo payload (retry, clique duplo) | Resposta da operação original; nenhuma organização nova |
| Mesma chave, payload diferente | `409` |
| Resposta perdida após `COMMIT` | O cliente reenvia com a mesma chave e recebe o resultado original |
| Banco indisponível | `503`; nada é criado |

## Pontos a confirmar

- **Código HTTP do replay:** proposta de repetir o status original (`201`). A alternativa é
  `200` no replay. O contrato será fixado no OpenAPI.
- **Retenção de `provisioning_requests`:** prazo de expurgo das chaves ainda não definido.
- **Limite de organizações por identidade:** não há limite nesta proposta; é um vetor de abuso
  a avaliar no threat model.
- **Superfície M2M:** não está definido se a criação de organização será exposta em `/api/v1`.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
