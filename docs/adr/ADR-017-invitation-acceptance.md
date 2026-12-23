# ADR-017 — Aceite de convite: entrada no tenant pelo token e prova do destinatário (`ACC-04`)

- **Status:** **Aceito** em 2026-12-23 pelo responsável, inclusive a revalidação da autoridade de
  quem convidou (decisão 5); implementado no PR que o introduz (`ACC-04`). Aplica a direção aprovada
  do `GOV-30` (A, e-mail verificado do provedor) e o contrato do blueprint (BP-API-03: aceite `200`,
  uma única vez, vinculando a identidade). **Em aberto:** convites de quem perdeu e depois recuperou
  a autoridade (`GOV-33`, seção "Autoridade recuperada"); hoje eles voltam a valer.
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

### Regras aprovadas para quem convidou (2026-12-23)

A autoridade é julgada pela matriz de permissões no instante do aceite (`decideForRole`, a mesma
regra da criação do convite; nenhuma cópia da matriz):

| Situação de quem convidou no aceite | Resultado | Prova |
|---|---|---|
| Removido da organização (membership revogada) | `409 invitation.inviter_not_authorized`, nada gravado | `aDemotedOrRemovedInviterInvalidatesTheirInvitations` |
| Perdeu a permissão de convidar (por exemplo, ADMIN rebaixado) | `409`, nada gravado | Idem |
| Mudou de papel e ainda pode conceder o papel convidado (OWNER que virou ADMIN, convite de MEMBER) | Aceito | `anInviterWhoChangedRoleButMayStillGrantKeepsTheirInvitationValid` |
| OWNER que convidou um OWNER e deixou de ser OWNER | `409`, nada gravado | `aDemotedOrRemovedInviterInvalidatesTheirInvitations` |
| Organização suspensa | `403 tenant.suspended` (`GOV-15`), conferido antes da autoridade | `aSuspendedOrganizationAdmitsNobody` |
| Rebaixado ou removido ao mesmo tempo que o aceite | Uma das ordens válidas: aceite e depois a mudança, ou a mudança e depois a recusa | `anAcceptanceAndTheInviters{Demotion,Removal}EndInAValidOrder`, `anAcceptanceWaitsForTheInvitersChangeAndThenRefuses` |

O `409` só é devolvido depois de provado que a pessoa autenticada é a destinatária e que o token é
válido, então não revela nada a quem não foi convidado.

### Autoridade recuperada (`GOV-33`, aguardando decisão)

Preferência de produto declarada: um convite invalidado pela perda de autoridade não deve voltar a
valer quando quem convidou recupera os privilégios. **A implementação atual não garante isso.** A
recusa desfaz a transação inteira (atomicidade do aceite), o convite continua `PENDING` e a
autoridade é avaliada de novo a cada tentativa. Sonda executada em 2026-12-23 contra PostgreSQL
real (não versionada, para não fixar o comportamento indesejado):

| Perda | Aceite durante a perda | Convite durante a perda | Aceite depois da recuperação |
|---|---|---|---|
| Membership revogada e depois reativada | `409` | `PENDING` | Aceito, membership `MEMBER ACTIVE` |
| Rebaixado a VIEWER e depois devolvido a ADMIN | `409` | `PENDING` | Aceito, membership `MEMBER ACTIVE` |

Garantir a preferência exige uma invariante persistente; por isso não entra no `ACC-04` sem decisão:

| Alternativa | Como | Impacto | Avaliação |
|---|---|---|---|
| **(A) Revogar na perda** | Remover ou rebaixar um membro (`ACC-02`) revoga, na mesma transação, os convites pendentes dele cujo papel ele não pode mais conceder; auditoria `invitation.revoked` com quem fez a mudança | Muda os casos de uso do `ACC-02`; usa o estado `REVOKED` que já existe; índice novo em `(tenant_id, invited_by)` para os pendentes (migration nova); mesma ordem de locks (memberships → convites) | **Recomendada:** o estado fica visível na listagem e na auditoria, e a garantia vale para qualquer recuperação futura |
| (B) Fotografia da autoridade | Gravar no convite uma versão da membership de quem convidou e recusar se mudou | Colunas novas em `invitations` e `memberships`; invalida também em mudanças inofensivas (promoção); o convite segue `PENDING` na listagem, enganoso | Rejeitada |
| (C) Revogar na tentativa recusada | Gravar `REVOKED` quando o aceite encontra quem convidou sem autoridade | Só invalida se alguém tentar aceitar durante a janela; se a autoridade voltar antes, nada muda. Escreve numa transação de recusa | Rejeitada: não garante |
| (D) Manter como está | Avaliar só no aceite | Nenhum | Contraria a preferência declarada |

Entrega recomendada: (A) em PR próprio, depois do `ACC-04`, com emenda a este ADR.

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
- Revogar ou rebaixar quem convidou impede o aceite dos convites pendentes dele **enquanto** a
  autoridade estiver perdida; eles continuam `PENDING` na listagem e voltam a valer se a autoridade
  voltar (`GOV-33`). Até a decisão, o OWNER ou ADMIN deve revogá-los manualmente.
