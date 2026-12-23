# ADR-017 — Aceite de convite: entrada no tenant pelo token e prova do destinatário (`ACC-04`)

- **Status:** **Proposto**, implementado no PR que o introduz. Aplica a direção aprovada do
  `GOV-30` (A, e-mail verificado do provedor) e o contrato do blueprint (BP-API-03: aceite `200`,
  uma única vez, vinculando a identidade). Uma decisão de segurança nova, negada por padrão, aguarda
  a confirmação do responsável: a autoridade de quem convidou é conferida de novo no aceite.
- **Data:** 2026-12-23
- **Capacidades afetadas:** Organizations; Identity and Access Management; Tenant Isolation; Audit
- **Prioridade:** P0

> **English summary.** Accepting an invitation is the one moment a person acts in an organization
> before being a member, so the tenant resolver cannot be used. Decision: a narrow shared contract,
> `TenantJoining`, implemented in `access` like `TenantProvisioning`, takes the SHA-256 of the token
> (never a tenant), finds the one invitation carrying it through the restricted function
> `lookup.invitation_by_token_hash` and opens one transaction in its organization; it returns no
> reusable access. The recipient is proved by the `email` and `email_verified` claims of the ID token
> kept in the server-side session, from a dedicated realm scope; the address is never stored. Inside
> the transaction, locks follow the approved order (memberships, invitation, organization) and the
> membership, the consumption and the audit commit together. The inviter's authority is re-checked
> on the locked row: a removed or demoted inviter's invitations can no longer be accepted.

## Contexto

O `ACC-03` cria convites com token de 256 bits e guarda só o SHA-256, ilegível pela runtime. O aceite
precisa: achar o convite pelo token antes de existir contexto de tenant; provar que a pessoa
autenticada é a destinatária (FR-ACC-05; possuir o link não basta); criar a membership e consumir o
convite numa única transação, com um vencedor sob concorrência (FR-ACC-06). Regras de arquitetura
existentes: só `access` cria um `TenantContext` (ArchUnit); o resolvedor de tenant exige membership;
leituras antes do contexto passam por funções restritas (ADR-013).

## Decisão

1. **`TenantJoining`** (contrato em `shared`, implementação em `access`): recebe a pessoa da sessão e
   o hash do token. Sem convite para o hash, nada acontece. Com convite, uma transação no tenant dele,
   com a identidade da pessoa no contexto, entregue só ao trabalho daquela transação. Sem papel, sem
   `TenantAccess`; depois do commit, o acesso é o normal, pelo resolvedor.
2. **Lookup restrito** `lookup.invitation_by_token_hash(bytea)`: igualdade na coluna única do hash,
   devolve `(tenant_id, invitation_id)`. O papel de lookup lê `tenant_id`, `id` e `token_hash`; a
   runtime continua sem `SELECT` do hash.
3. **Prova do destinatário (GOV-30 A):** escopo `nexus-verified-email` no realm, só no ID token, com
   `email` e `email_verified`. O aceite exige `email_verified = true` e compara o endereço normalizado
   com o do convite. Sem a prova: `403 invitation.recipient_unverified`, antes de olhar o token.
   Endereço diferente: `404 invitation.not_found`, a mesma resposta de token desconhecido.
4. **Ordem de locks** (a aprovada no `ACC-03`): memberships (de quem convidou e de quem aceita, pela
   instrução do `ACC-02`, com os OWNERs ativos), convite `FOR UPDATE`, organização `FOR SHARE`.
5. **Regras sobre as linhas travadas:** convite pendente e dentro da validade; organização ativa;
   quem convidou ainda membro ativo cujo papel pode conceder o papel convidado (**negado por padrão**,
   `409 invitation.inviter_not_authorized`); quem aceita não é membro ativo (`409
   invitation.already_member`); membership revogada volta com o papel do convite (modelo relacional,
   ponto 3). Membership, `ACCEPTED` com `accepted_by` e auditoria `invitation.accepted` na mesma
   transação.

## Alternativas

| Alternativa | Por que não |
|---|---|
| Usar o `TenantAccessResolver` | Exige membership, que só existe depois do aceite |
| Contrato que recebe o `tenantId` | Qualquer código poderia abrir transação em qualquer organização; o hash amarra a entrada ao segredo |
| Prova pela posse do token (`GOV-30` B) | Link encaminhado daria acesso a quem não foi convidado |
| Pedir o e-mail só no aceite (step-up com novo login) | Menos dado por sessão, mas um segundo redirecionamento e estado de retorno no BFF; adiado. O e-mail fica só na sessão do servidor, nunca persistido |
| Aceitar convite de quem deixou de poder convidar | Um ADMIN removido continuaria colocando pessoas na organização por convites antigos |
| Aceite repetido responder `200` (idempotente) | Contraria o contrato documentado (`409` para convite consumido); a organização já aparece na lista da pessoa |

## Consequências

- O login do BFF passa a receber `email` e `email_verified` em todo acesso; ficam na sessão do
  servidor pelo tempo dela (no máximo 8 h) e não vão para banco, log nem auditoria. Sessões abertas
  antes do escopo novo recebem `403 invitation.recipient_unverified` até novo login.
- Aceite, criação e revogação se serializam pelas linhas de OWNER da organização; por isso o
  `FOR UPDATE` do convite é hoje redundante (mutação sobrevivente equivalente), mantido como defesa
  para caminhos futuros que não travem memberships.
- `PermissionGuard` ganhou `decideForRole`, para conferir a autoridade de quem convidou sem montar um
  acesso falso.
- Revogar ou rebaixar quem convidou invalida, na prática, os convites pendentes dele; o OWNER vê esses
  convites como pendentes até alguém revogá-los.
