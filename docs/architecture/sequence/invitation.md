# Sequência — Convite e aceite

> **Summary (EN):** An OWNER or ADMIN creates an invitation; the token is generated with a
> CSPRNG and only its hash is stored. Acceptance locates the invitation through a narrow lookup
> by token hash, checks the intended recipient, and consumes the invitation under a row lock so
> that concurrent accepts produce exactly one membership.

Status: **implementado** — criação, listagem e revogação no `ACC-03`; aceite no `ACC-04` ([ADR-017](../../adr/ADR-017-invitation-acceptance.md)). Diferenças do desenho acima: a expiração é avaliada pelo relógio da aplicação, não pelo do banco; o lookup devolve `tenant_id` e `invitation_id`; o aceite entra no tenant por `TenantJoining`; a autoridade de quem convidou é conferida de novo; os códigos são os do [catálogo de erros](../../api/ERROR_CATALOG.md) (`invitation.not_pending` cobre vencido, revogado e consumido).

## 1. Criação do convite

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser - OWNER ou ADMIN
    participant C as InvitationController
    participant R as TenantAccessResolver
    participant UC as CreateInvitationUseCase
    participant T as TenantTransactionRunner
    participant DB as PostgreSQL

    B->>C: POST /app/api/v1/organizations/{tenantId}/invitations<br/>email e role
    C->>R: Principal + tenantId da rota
    R-->>C: TenantContext com role
    C->>UC: execute
    UC->>UC: Autoriza na matriz RBAC<br/>papel pode convidar e pode conceder a role pedida
    alt Sem permissão ou tentativa de escalada
        UC-->>C: Negado
        C-->>B: 403 Problem Details
    else Autorizado
        UC->>UC: Gera token com CSPRNG e calcula o hash
        UC->>T: Transação tenant-scoped
        T->>DB: BEGIN e set_config app.tenant_id
        UC->>DB: INSERT invitations com token_hash, expires_at, status PENDING
        UC->>DB: INSERT audit_events - convite criado, sem o token
        T->>DB: COMMIT
        UC-->>C: Convite + token em claro, uma única vez
        C-->>B: 201 com o link de aceite
    end
```

## 2. Aceite do convite

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser - convidado autenticado
    participant C as InvitationController
    participant UC as AcceptInvitationUseCase
    participant T as TenantTransactionRunner
    participant DB as PostgreSQL

    B->>C: POST /app/api/v1/invitations/accept com o token
    C->>UC: execute com identidade autenticada e token
    UC->>UC: Calcula o hash do token
    UC->>DB: Lookup restrito por token_hash
    alt Nenhum convite para o hash
        DB-->>UC: Vazio
        UC-->>C: Não encontrado
        C-->>B: 404 Problem Details
    else Convite localizado
        DB-->>UC: tenant_id e invitation_id
        UC->>T: Transação no tenant do convite
        T->>DB: BEGIN e set_config app.tenant_id
        UC->>DB: SELECT invitations FOR UPDATE
        Note over UC,DB: O lock de linha serializa aceites concorrentes
        alt Destinatário diferente da identidade autenticada
            T->>DB: ROLLBACK
            C-->>B: 404 Problem Details
        else Status diferente de PENDING ou prazo vencido
            T->>DB: ROLLBACK
            C-->>B: 409 Problem Details com code específico
        else Convite válido
            UC->>DB: INSERT memberships no tenant do convite,<br/>ou reativação da linha revogada, com a role do convite
            UC->>DB: UPDATE invitations para ACCEPTED com accepted_by
            UC->>DB: INSERT audit_events - convite aceito
            T->>DB: COMMIT
            UC-->>C: Membership criada
            C-->>B: 200 com a organização
        end
    end
```

## Regras e invariantes representadas

- **Token seguro:** gerado por CSPRNG com entropia suficiente; o banco guarda **apenas o
  hash**. O token em claro existe somente na resposta da criação e no link entregue ao
  destinatário.
- **Uso único:** a transição `PENDING → ACCEPTED` ocorre sob `SELECT ... FOR UPDATE`. Em dois
  aceites simultâneos, o segundo espera, relê o convite já `ACCEPTED` e recebe `409`.
- **Destinatário pretendido:** o e-mail do convite é comparado com o e-mail verificado da
  identidade autenticada. Possuir o token não basta.
- **Tenant correto:** a membership é criada no tenant **do convite**, obtido do banco. O
  payload do aceite não carrega tenant.
- **Sem escalada:** quem convida não pode conceder papel superior ao próprio; `ADMIN` não
  convida `OWNER`.
- **Expiração avaliada no aceite**, contra o relógio da aplicação, sem depender de rotina de
  limpeza.
- **Lookup restrito:** a função devolve apenas `tenant_id` e `invitation_id` para um hash
  exato. Não permite listar convites nem consultar por e-mail.
- **Token fora de logs e auditoria.**

## Caminhos de falha

| Situação | Resposta |
|---|---|
| Token inexistente ou adulterado | `404` |
| Convite de outro destinatário | `404`, sem confirmar que o convite existe |
| Convite expirado, revogado ou já consumido (inclusive aceite concorrente perdedor) | `409` `invitation.not_pending`, o mesmo código para os três |
| Identidade já é membro ativo da organização | `409` `invitation.already_member`; `UNIQUE (tenant_id, identity_id)` é a barreira final |
| Organização `SUSPENDED` | `403` `tenant.suspended`; nenhuma membership é criada e o convite não muda de estado (`GOV-15`) |
| Quem convida não tem permissão | `403` |

## Pontos a confirmar

Desenho detalhado e decisões em [convites](../INVITATIONS.md): validade (`GOV-28`), listagem
(`GOV-29`) e prova do destinatário no aceite (`GOV-30`), todas decididas.

- **Entrega do convite em demonstração:** proposta de exibir o link de aceite uma única vez na
  interface de quem convidou, sem envio de e-mail e sem registrar o token em log. O
  procedimento de demonstração deve ser documentado.
- ~~Prazo de expiração padrão do convite~~: 7 dias a partir da criação (`GOV-28`, 2026-12-23).
- **Comparação de e-mail:** depende de o provedor de identidade emitir e-mail verificado;
  convites para e-mail ainda sem conta exigem cadastro prévio no Keycloak.
- **Revogação:** o endpoint de revogação (`OWNER`/`ADMIN`, `ACC-03`) existe, segue o mesmo padrão de
  transação e não foi desenhado aqui.
- ~~Códigos `404` versus `409`~~: destinatário divergente recebe `404 invitation.not_found`; convite
  que não está mais pendente, `409 invitation.not_pending`.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
