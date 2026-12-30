# Sequência — Provisionamento de organização

> **Summary (EN):** `POST /organizations` with an `Idempotency-Key` creates, in a single
> transaction, the idempotency record, the organization, the OWNER membership, the FREE
> subscription, the usage row and the audit event. The identity already exists: it is registered
> at login (`IAM-02`, `IAM-04`) and taken from the session. A replay with the same
> payload returns the original result; a different payload is rejected with `409`. Concurrent
> duplicates are resolved by a unique constraint.

Status: **implementado no `ORG-02`** (integrado na `main` em 2026-12-22 (`7adf83d`); detalhes em
[provisionamento](../ORGANIZATION_PROVISIONING.md)). Diferenças em relação à proposta, por
segurança: o registro de idempotência usa `ON CONFLICT DO NOTHING` sem alvo (o alvo exigiria `SELECT`
da runtime, vedado pelo ADR-014), a coluna da organização criada é `organization_id`, e o ramo de
replay **não** abre uma transação ligada à organização existente: devolve o identificador vindo da
função de lookup com o nome e o slug do próprio pedido, iguais aos originais porque a impressão
digital é igual. O diagrama abaixo mostra o fluxo implementado.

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
            T->>DB: COMMIT sem nenhuma escrita
            alt payload_hash igual
                UC-->>C: Resultado original: id do lookup, nome e slug do pedido
                C-->>B: 201, como na operação original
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

- ~~Código HTTP do replay~~: implementado no `ORG-02` repetindo o status original (`201`), fixado no
  OpenAPI.
- **Retenção de `provisioning_requests`:** prazo de expurgo das chaves ainda não definido (`GOV-26`).
- **Limite de organizações por identidade:** não há total máximo; a taxa de criação por pessoa é
  limitada ([ADR-019](../../adr/ADR-019-http-rate-limiting.md)).
- **Superfície M2M:** a API de integração só lê projetos e tarefas (`GOV-34`); criar organização por
  `/api/v1` exigiria nova decisão.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
