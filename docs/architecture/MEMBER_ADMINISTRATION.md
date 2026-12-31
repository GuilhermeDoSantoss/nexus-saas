# Administração de membros e a proteção do último OWNER (`ACC-02`)

> **English summary.** Members of an organization are listed, given another role and removed
> through four browser routes under the tenant resolver and the central permission matrix. The
> administrative list (role, status, dates) is for OWNER, ADMIN and MANAGER; the collaboration view
> (identifier and display name only, a separate DTO) for every role but VIEWER. OWNER changes or removes anyone;
> ADMIN only non-OWNERs and never grants OWNER; nobody else changes roles. The last active OWNER is
> protected under concurrency: each change locks, in one statement and in identity order, the rows
> of every active OWNER, of the actor and of the target, with a bounded wait; the actor is
> re-validated from its locked row; the target's locked role is the fact the matrix receives. The
> change and its audit event (with the previous and the new role) commit together. A removal
> revokes the membership and keeps the row; access ends on the next request. Proven on PostgreSQL
> with a forced interleaving of two transactions on independent connections, a negative control
> without the lock, over real HTTP, and by 12 of 13 controlled mutations killed.

**Estado:** implementado, testado, integrado na `main` (PR 49, `48ee888`, CI e CodeQL verdes) e **aceito em 2026-12-23**. Nenhuma rota de
integração (`/api/v1`) administra membros: a API de integração só lê projetos e tarefas
([API de integração](INTEGRATION_API.md)).

<p align="center">
  <a href="diagrams/rendered/40-member-administration.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/40-member-administration.dark.svg">
      <img src="diagrams/rendered/40-member-administration.light.svg" width="620" alt="Administração de membros: PATCH ou DELETE com sessão e CSRF; o resolvedor de tenant confirma a membership; papéis que nunca administram recebem 403 antes do banco; na transação, lock ordenado dos OWNERs ativos, do ator e do alvo; ator relido sob lock; matriz com o papel do alvo lido sob lock; regra do último OWNER; escrita da membership com revoked_at carimbado pelo banco; auditoria por último; uma operação concorrente espera os locks e é recusada se não restaria OWNER; falha desfaz tudo; leituras paginadas separadas.">
    </picture>
  </a>
</p>

Fonte e variantes: [índice dos diagramas](diagrams/README.md), visão 40.

## 1. Contrato HTTP

Superfície do navegador: sessão do BFF; escrita exige o token CSRF. `{tenantId}` passa pelo
resolvedor de tenant ([resolução do tenant](TENANT_ACCESS_RESOLUTION.md)): sem membership ativa,
`404 tenant.not_found`; organização suspensa, `403 tenant.suspended`.

| Rota | Permissão (`ACC-01`) | Resposta de sucesso |
|---|---|---|
| `GET /app/api/v1/organizations/{tenantId}/members?status=&limit=&cursor=` | `MEMBER_LIST`: OWNER, ADMIN, MANAGER | `200 {items: [{identityId, displayName, role, status, joinedAt, revokedAt}], nextCursor}` |
| `GET /app/api/v1/organizations/{tenantId}/collaborators?limit=&cursor=` | `MEMBER_LIST_COLLABORATORS`: todos menos VIEWER | `200 {items: [{identityId, displayName}], nextCursor}` |
| `PATCH /app/api/v1/organizations/{tenantId}/members/{identityId}` com `{"role": "..."}` | `MEMBER_CHANGE_ROLE`: OWNER; ADMIN com as condições T e G | `200 {identityId, role}`, também quando o papel já era o pedido |
| `DELETE /app/api/v1/organizations/{tenantId}/members/{identityId}` | `MEMBER_REMOVE`: OWNER; ADMIN com a condição T | `204` |

| Erro | Quando | `code` |
|---|---|---|
| `400` | `limit` fora de 1 a 100; corpo sem `role` | `request.validation_failed` |
| `400` | `status` diferente de `ACTIVE`/`REVOKED` | `request.invalid_parameter` |
| `400` | Cursor não emitido pela API; identificador de membro malformado; papel desconhecido | `organization.invalid_member_cursor`, `identity.invalid_identifier`, `organization.invalid_member_role` |
| `401` / `403` | Sem sessão; sem token CSRF | `auth.authentication_required`, `auth.csrf_rejected` |
| `403` | O papel não permite a ação, ou o ADMIN tenta agir sobre um OWNER ou conceder OWNER | `authorization.permission_denied` |
| `404` | Membro inexistente nesta organização (só para quem administra) | `organization.member_not_found` |
| `409` | Último OWNER; membership já revogada; papel do próprio chamador mudou durante a operação | `organization.last_owner`, `organization.membership_already_revoked`, `organization.membership_changed_concurrently` |
| `503` | Banco indisponível, ou outra alteração segurou as linhas além de 5 s; nada mudou | `platform.dependency_unavailable` |
| `500` | O banco não confirmou se a alteração foi gravada: conferir o papel ou a lista | `platform.outcome_unknown` |

**Paginação.** Ordem estável por identidade; padrão de 50 itens, máximo de 100; `nextCursor` é
opaco (Base64url) e nulo na última página. Um cursor só indica "depois de qual identidade" e é lido
dentro da organização do chamador, sob RLS: copiado de outra organização, ou inventado, pode no
máximo pular membros desta organização, nunca revelar os de outra. As listas usam a
[paginação](../api/PAGINATION.md) da plataforma desde o `API-02`.

## 2. Quem pode o quê

Fonte única: `RolePermissionMatrix` ([autorização por papel](AUTHORIZATION.md)). Os casos de uso
não comparam papéis: entregam fatos lidos sob lock e a matriz decide.

| Ator \ ação | Listar com papel e status | Visão de colaboração | Alterar papel | Remover |
|---|:-:|:-:|---|---|
| OWNER | ✅ | ✅ | Qualquer membro, qualquer papel | Qualquer membro |
| ADMIN | ✅ | ✅ | Alvo não OWNER, para papel não OWNER (inclui outro ADMIN) | Alvo não OWNER |
| MANAGER | ✅ | ✅ | ❌ | ❌ |
| MEMBER | ❌ | ✅ | ❌ | ❌ |
| VIEWER | ❌ | ❌ | ❌ | ❌ |

Em todos os casos vale a regra do último OWNER (seção 4). "Ninguém eleva o próprio papel" (ADR-005)
decorre da matriz: o ADMIN nunca concede OWNER e o OWNER já está no topo.

**Privacidade.** A visão administrativa traz identificador, nome de exibição, papel, status e
datas; a de colaboração só o identificador e o nome de exibição, num DTO próprio. Nenhuma das duas
traz emissor, sujeito ou e-mail. O nome de exibição (`GOV-27`, [ADR-015](../adr/ADR-015-display-name-writer.md))
vem do último login da pessoa, é lido numa única chamada por página pela função restrita
`lookup.display_names`, que só responde por membros ativos da organização da transação, e é `null`
quando a pessoa não tem nome e para membros removidos. O cliente mostra um rótulo neutro com um
sufixo curto do identificador quando o nome falta, e escapa o nome como texto.

## 3. Transação, ordem e auditoria

Cada alteração (papel ou remoção) roda numa transação da organização (`TenantTransactionRunner`,
`set_config` local antes de tudo), nesta ordem:

1. **Antes do banco:** um papel que nunca administra membros (MANAGER, MEMBER, VIEWER) recebe `403`.
   Nada é travado ou lido para ele, e ele não descobre por tentativa quem é membro.
2. **Lock** (seção 4) das linhas dos OWNERs ativos, do ator e do alvo.
3. **Ator relido da linha travada:** revogado no meio do caminho é `404`, como seria a próxima
   requisição; papel mudado é `409`, porque a requisição foi autorizada com um papel que o chamador
   não tem mais. Daqui até o commit, o papel do `TenantAccess` é o do banco.
4. **Alvo:** ausente é `404`. Seu papel atual, lido sob lock, é o fato entregue à matriz
   (`ResourceFacts.roleChange` ou `ResourceFacts.member`), nunca um valor da requisição.
5. **Regra do último OWNER** (`OwnerContinuity`).
6. **Escrita:** `UPDATE` de `role` e `status`. O banco carimba `revoked_at` pela transição de status
   (trigger `memberships_stamp_revocation`).
7. **Auditoria, por último:** `membership.role_changed` com `previous_role` e `new_role` (colunas
   tipadas, ambas ou nenhuma, verificadas no domínio e por `CHECK`), ou `membership.removed`. Se a
   auditoria falhar, a transação inteira é desfeita.
8. **Convites do membro (`GOV-33`).** Se o papel novo deixou de conceder algum papel que o anterior
   concedia, ou se o membro foi removido, os convites pendentes e ainda válidos que ele emitiu e não
   pode mais conceder são revogados por um único `UPDATE … RETURNING id`, e cada um recebe um
   evento `invitation.revoked_on_authority_loss`, gravados em lote. A decisão usa a mesma célula da
   matriz que autoriza criar o convite (`INVITATION_CREATE` com o papel convidado). Uma promoção, ou
   uma troca entre papéis que não convidam, não lê nada. Falha aqui desfaz a mudança de membership
   também. Detalhes em [convites](INVITATIONS.md), seção 12.
9. **Atribuições a projetos (GOV-05 Q6, `PRJ-05`).** Numa remoção, o contrato
   `MembershipEndedHandler` (em `shared`, implementado por `projects`) apaga todas as atribuições do
   membro nesta organização, inclusive em projetos arquivados, com um `project.member_unassigned`
   por projeto. Sem isso, a mesma linha reativada por um convite novo (`ACC-04`) devolveria os
   projetos antigos. Falha aqui desfaz a remoção. Detalhes em
   [participantes de projetos](PROJECT_PARTICIPANTS.md), seção 4.

Pedir o papel que o membro já tem não grava nem audita nada e responde `200`. Remover um membro já
removido é `409`, para que um comando duplicado seja visível.

**O que a remoção toca.** Uma linha de `memberships` desta organização, que passa a `REVOKED` e
fica como histórico (`GET .../members?status=REVOKED`). A identidade global e as memberships da
pessoa em outras organizações são outras linhas, fora do alcance desta transação pelo RLS. O acesso
termina na requisição seguinte, porque o resolvedor lê a membership no banco a cada vez. Os convites
pendentes que a pessoa emitiu nesta organização são revogados na mesma transação (passo 8), e as
atribuições dela a projetos desta organização são apagadas (passo 9); as de outras organizações não
são tocadas.

## 4. O último OWNER sob concorrência

**Invariante (I1, `GOV-25` C):** a organização nunca fica sem OWNER ativo.

**Estratégia escolhida: lock das linhas de `memberships`, numa instrução, em ordem de identidade.**

```sql
select tenant_id, identity_id, role, status
  from public.memberships
 where tenant_id = :tenantId
   and (identity_id in (:actor, :target) or (role = 'OWNER' and status = 'ACTIVE'))
 order by identity_id
   for update
```

- **Por que funciona.** Em `READ COMMITTED`, uma instrução que esperou por uma linha relê a versão
  confirmada e reaplica o `WHERE`. Quem segura todos os OWNERs ativos faz qualquer outra alteração
  que possa remover um OWNER esperar; quando ela retoma, um OWNER rebaixado ou removido já não
  satisfaz o `WHERE` e não é contado. A segunda operação conta os OWNERs que de fato restam.
- **Deadlock: o que está garantido e o que não está.** O `ORDER BY` é aplicado antes dos locks, e
  `identity_id` não pode mudar (a runtime não tem `UPDATE` nessa coluna), então toda transação que
  trava linhas de `memberships` por esta instrução as trava numa única passagem, na mesma ordem
  global. Entre transações que só usam esta instrução, um ciclo de espera sobre linhas de
  `memberships` não se forma. Isso é **raciocínio, não teste**: a mutação que remove o `ORDER BY`
  sobreviveu, porque a ausência de deadlock não é demonstrável de forma determinística com duas
  transações. Fora desse escopo não há garantia: código futuro que trave `memberships` por outro
  caminho, ou que trave outra tabela antes e `memberships` depois em ordem diferente, pode formar
  ciclo. Hoje as transações que tocam as duas tabelas seguem a mesma ordem (`memberships`, depois
  `tenants`: a alteração de nome do `ORG-03`; a inserção de auditoria só pega `KEY SHARE` em
  `tenants`, que não conflita com a alteração do nome). Se um ciclo acontecer, o PostgreSQL o
  detecta e aborta uma das transações (`40P01`); esse caminho não tem teste próprio e a resposta
  esperada, `503` transitório, não foi exercitada.
- **Espera limitada.** `SET LOCAL lock_timeout = '5s'` na mesma transação; estourado, o PostgreSQL
  cancela com `55P03`, o adapter traduz para `CannotAcquireLockException` (transitória), a transação
  é desfeita e a resposta é `503`.
- **Isolamento:** `READ COMMITTED`, o padrão do ADR-006. Nenhum `synchronized`, nenhum lock em
  memória: funciona com várias instâncias da aplicação, porque o lock é do banco.
- **Custo.** Uma instrução a mais por alteração. A leitura percorre as memberships da organização
  pela chave primária e trava só as linhas devolvidas (com 500 membros, lê 500 e trava 2 a 3; plano
  registrado pelo `MemberAdministrationQueryPlanIntegrationTest`). Toda administração de membros de
  uma organização é serializada, o que é aceitável para o volume de uma equipe e não afeta outras
  organizações.
- **Promoção concorrente.** Uma promoção a OWNER confirmada depois do início da instrução pode não
  ser vista; a única consequência possível é recusar uma saída que seria válida (`409`), nunca
  aceitar uma inválida. Repetir a requisição resolve.

| Alternativa | Por que não |
|---|---|
| Lock na linha da organização (`tenants ... FOR NO KEY UPDATE`) | Uma linha por organização, simples; exige dar à role de runtime `UPDATE` em `tenants` só para travar, que o `ORG-01` não concede, e acrescentar `tenants` à ordem global de locks do ADR-006. Contradiz contratos aprovados |
| `pg_advisory_xact_lock` por organização | Lock invisível no schema, colisão de hash, fácil de esquecer; descartado pelo ADR-006 pelo mesmo motivo |
| `SERIALIZABLE` com nova tentativa | Retentativas em toda a aplicação e falhas de serialização difíceis de testar (ADR-006) |
| Trigger que conta OWNERs depois do `UPDATE` | Em `READ COMMITTED` a contagem não vê a alteração concorrente ainda não confirmada: duas remoções simultâneas passam. Só funcionaria com o mesmo lock; e bloquearia correções administrativas legítimas |
| Travar só os OWNERs, em instruções separadas | Conjuntos vistos em instantes diferentes podem travar em ordens diferentes: risco de deadlock. Uma instrução ordenada elimina o ciclo |

**Consequências de mudanças futuras.** Convites (`ACC-04`) que reativam uma membership devem passar
pelo mesmo lock se puderem conceder OWNER. Qualquer nova escrita em `memberships` que possa remover
um OWNER precisa usar `lockForAdministration`; um caminho que escreva sem ele reabre a corrida que o
controle negativo demonstra. Organizações com dezenas de milhares de membros justificariam um índice
parcial dos OWNERs ativos; hoje não há medição que o peça.

## 5. Schema (changesets novos, forward-only)

| Changeset | O que faz |
|---|---|
| `organizations/membership-administration.sql` | `GRANT UPDATE (role, status)` a `nexus_app` (nunca `tenant_id`, `identity_id`, `created_at` ou `revoked_at`; nenhum `DELETE`); função e trigger `memberships_stamp_revocation`, que carimba `revoked_at` pela transição de status e descarta valor escrito à mão |
| `audit/audit-role-change.sql` | Colunas `previous_role` e `new_role` em `audit_events`, com `CHECK` "ambas ou nenhuma, papéis válidos e diferentes"; `GRANT INSERT` nas duas colunas |

A policy canônica de `memberships` é `FOR ALL`: o `UPDATE` só alcança linhas da organização da
transação (`USING`) e não move linha para outra (`WITH CHECK`). Os testes de isolamento que
dependiam da ausência de `UPDATE` agora provam a garantia que passa a valer: o RLS devolve zero
linhas para a organização alheia, e as demais colunas seguem sem privilégio.

## 6. Evidências

| Prova | Onde |
|---|---|
| Regra do último OWNER, papel, parsing, cursor, auditoria tipada | `OwnerContinuityTest`, `MembershipTest`, `IdentityIdTest`, `MemberCursorTest`, `AuditEventTest` |
| Todas as 125 combinações ator × alvo × papel pedido contra a matriz real; último OWNER; revalidação do ator; rollback de auditoria; paginação | `MemberAdministrationUseCaseTest` |
| PostgreSQL real: listagens por papel, histórico, escrita e auditoria lidas como superusuário, revalidação, alvo de outra organização, espera limitada, `CHECK` da auditoria | `MemberAdministrationIntegrationTest` |
| **Concorrência:** 2 famílias (cada OWNER sobre si; um sobre o outro) × 4 combinações de remoção e rebaixamento × 2 rodadas, conexões independentes, intercalação forçada pelo `pg_stat_activity` | Idem, `twoConcurrentChangesNeverLeaveTheOrganizationWithoutAnOwner` |
| **Controle negativo:** a mesma intercalação sem lock deixa a organização sem OWNER | Idem, `withoutTheLockTheSameInterleavingLeavesTheOrganizationWithoutAnOwner` |
| HTTP real: campos de cada visão, códigos, CSRF, sessão, revogação na próxima requisição, token de integração | `MemberHttpIntegrationTest` |
| Isolamento com o novo privilégio | `MembershipRowLevelSecurityIntegrationTest`, `BusinessTablesIsolationIntegrationTest` |
| Planos com 20 organizações × 500 membros | `MemberAdministrationQueryPlanIntegrationTest` |

Mutações controladas: 12 de 13 reprovadas pelos testes (lock sem `FOR UPDATE`, ator não
revalidado, regra desligada, fato do papel concedido trocado, fato da remoção fixo, permissão da
visão de colaboração trocada, remoção sem auditoria, trigger sem carimbo, ator fora do lock,
timeout não transitório, cursor sem prefixo, visão de colaboração com papel). A sobrevivente é o
lock sem `ORDER BY`: a ausência de deadlock depende da ordem e não é demonstrável de forma
determinística com duas transações; fica protegida por revisão e por este documento.

## 7. O que quebra se alguém mudar

| Mudança | Consequência | Proteção |
|---|---|---|
| Tirar o `FOR UPDATE` ou escrever em `memberships` sem `lockForAdministration` | Duas saídas concorrentes deixam a organização sem OWNER | Teste de concorrência (16 casos) e controle negativo |
| Tirar o `ORDER BY` do lock | Deadlocks esporádicos sob concorrência (respondidos como `503`) | Revisão; comentário acima do SQL |
| Usar o papel da requisição ou do `TenantAccess` sem reler sob lock | Decisão com papel velho | `theActorIsReValidatedUnderTheLock`; mutação M2 |
| Reusar o DTO administrativo na visão de colaboração | MEMBER passa a ver papel, status e datas | Teste HTTP dos campos; mutação M13 |
| Dar `UPDATE` em `revoked_at` ou `DELETE` à runtime | Remoção sem registro de quando, ou apagada | `MembershipRowLevelSecurityIntegrationTest` |
| Auditar antes da escrita ou fora da transação | Evento sem mudança, ou mudança sem evento | `aFailingAuditRollsTheChangeBack`; mutação M7 |

## 8. A tela (`WEB-06`, 2026-12-28)

A página de membros (`/members?organization=<id>`) usa a lista administrativa, a alteração de papel
e a remoção desta capacidade ([interface web](WEB_FRONTEND.md), seção 3.3). Nada mudou neste
backend. O que vale lembrar ao mexer em qualquer um dos dois lados:

- **A tela não decide nada.** Ela oferece o que o papel lido ao abrir a página permite; a decisão
  é a deste documento, a cada pedido, com o papel relido sob lock. Por isso a tela trata cada
  recusa (`organization.last_owner`, `organization.membership_changed_concurrently`,
  `organization.membership_already_revoked`, `organization.member_not_found`) e lê a lista de novo.
- **O último OWNER não é escondido na tela.** Quantos proprietários ativos existem é um fato que
  só a transação da seção 4 conhece; a tela deixa a tentativa acontecer e explica a recusa.
- **Removidos aparecem sem nome.** A lista administrativa responde `displayName` nulo para
  membership revogada (seção 2, `GOV-27`). A tela mostra "Pessoa removida (final …)", com o papel
  e as datas, e explica o motivo na própria vista.
- **Consequências ditas antes, com o alcance de cada uma.** O que a remoção e o rebaixamento
  fazem junto na mesma transação (convites revogados, tarefas desatribuídas, saída dos projetos) é
  dito na confirmação, porque não se desfaz devolvendo o papel. Os dois textos são diferentes
  porque as regras são: a remoção desatribui **todas** as tarefas da pessoa, concluídas e de
  projetos arquivados inclusive; o papel de leitor, só as abertas de projetos ativos
  ([tarefas](TASKS.md), seção 4).
- **Nenhuma repetição automática.** As rotas não aceitam chave de idempotência. Quando a resposta de uma
  alteração se perde, a tela lê o papel em vigor ou as listas e diz o que encontrou; repetir é seguro nas
  duas operações ([resultado desconhecido](WEB_FRONTEND.md#resultado-desconhecido-r-19)).
- **O diálogo de alteração de papel não pode ser deixado durante o pedido.** A resposta aparece
  nele e em nenhum outro lugar, e a alteração não pode ser chamada de volta; a espera é limitada
  pelo tempo máximo de todo pedido da interface.
- **A leitura também traz notícia.** A lista que recebe `403 tenant.suspended` ou
  `404 tenant.not_found` (ao trocar de vista, ao paginar, ao reler) entrega a recusa à página, que
  troca as duas listas pelo estado correspondente e não pede mais nada àquela organização.
- **Sessão encerrada não relê nada.** Sem sessão nada mudou e nada pode ser lido: a página avisa
  uma vez e deixa as listas como estavam.
