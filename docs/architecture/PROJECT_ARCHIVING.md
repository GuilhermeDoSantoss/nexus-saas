# Arquivamento de projetos (`PRJ-04`)

> **English summary.** `DELETE` on a project archives it; nothing is ever deleted. OWNER, ADMIN and
> an assigned MANAGER archive from a known version (`If-Match`). One tenant transaction locks the
> organization's usage counter first (ADR-006 order), then the project, then the caller's
> membership; re-checks the role; evaluates the precondition; writes the status; returns exactly one
> slot to the plan's quota; and records `project.archived`. Archiving an archived project changes
> nothing and frees nothing (UC-PRJ-06, A1). A database trigger stamps when a project was archived
> and refuses any way back to `ACTIVE`, so a project can never re-enter the quota outside the quota's
> own transaction. The archived project stays readable and listed, and refuses every change (`409`).

**Estado:** **concluído** (aceito em 2026-12-25; integrado na `main` em `d587439`, CI e CodeQL
verdes). Desarquivar não faz parte do escopo
(`DOMAIN_RULES`, seção 1, regra 5).

## 1. O que o cliente ganha

Uma organização no limite do plano arquiva o projeto que terminou e libera a vaga para o próximo,
sem perder nada: o projeto arquivado continua consultável, com o histórico de criação, alterações e
arquivamento. Ninguém precisa apagar dados para continuar trabalhando, e a vaga nunca é devolvida
duas vezes.

## 2. Contrato HTTP

`DELETE …/organizations/{tenantId}/projects/{projectId}` com `If-Match` e token CSRF.

| Situação | Resposta |
|---|---|
| Arquivado | `204`; a vaga volta ao consumo |
| Já arquivado, com a tag atual | `204`; nada muda, nenhuma vaga devolvida de novo, nenhum evento |
| Já arquivado, com a tag anterior ao arquivamento | `412 project.version_mismatch`; quem reler vê `ARCHIVED` |
| Sem `If-Match` ou `*` | `428 request.precondition_required` |
| `If-Match` malformado | `400 request.invalid_precondition` |
| `If-Match` sem a versão atual | `412 project.version_mismatch` |
| MEMBER ou VIEWER | `403 authorization.permission_denied`, antes de olhar o projeto |
| MANAGER não atribuído, projeto de outra organização ou inexistente | `404 project.not_found` |
| Papel perdido durante a requisição | `403` (ainda lê) ou `404` (não lê mais) |
| Associação revogada durante a requisição | `404 tenant.not_found` |
| Contador ou projeto travado por mais de 5 s | `503`; nada é gravado |

Depois de arquivado, o projeto aparece na lista e na leitura com `status: ARCHIVED` e um `ETag` novo,
e qualquer `PATCH` responde `409 project.archived` (FR-PRJ-08).

**Repetição.** A precondição tem a mesma semântica de toda alteração (`API-04`): um cliente que
arquivou, perdeu a resposta e repete com a tag antiga recebe `412`. O efeito continua idempotente,
porque a segunda tentativa nunca devolve outra vaga, e reler o projeto mostra que ele já está
arquivado.

## 3. Transação e ordem de locks

![Ciclo de vida do projeto e quota](diagrams/rendered/47-project-lifecycle-and-quota.light.svg)

Visão 47 ([fonte](diagrams/source/47-project-lifecycle-and-quota.mmd), [escuro](diagrams/rendered/47-project-lifecycle-and-quota.dark.svg)).

1. **Antes de qualquer conexão:** a matriz (`PROJECT_ARCHIVE` com o fato mais favorável). MEMBER e
   VIEWER param aqui.
2. **Uma transação do tenant**, na ordem global do ADR-006 (`usage` → `projects` → `memberships`):
   1. `entitlements` trava o contador (`LockProjectQuotaUseCase`, `FOR UPDATE`, 5 s);
   2. o projeto é travado com o fato de atribuição de quem arquiva (`FOR UPDATE OF p`);
   3. a associação de quem arquiva é travada (`FOR SHARE`) e a matriz decide de novo, lendo
      primeiro (senão `404`) e depois arquivando (senão `403`);
   4. a precondição;
   5. projeto já arquivado: fim, sem escrita;
   6. `update … set status = 'ARCHIVED' where … and version = :lida and status = 'ACTIVE'`; os
      triggers gravam `archived_at`, versão + 1 e `updated_at`;
   7. `entitlements` devolve uma vaga (`ReleaseProjectSlotUseCase`): `active_projects - 1` com o
      piso na mesma instrução (`and active_projects > 0`);
   8. `project.archived` na auditoria. Qualquer falha desfaz tudo: o projeto continua ativo e a vaga
      continua ocupada.

**Por que travar o contador primeiro.** Só depois de travar e conferir o projeto se sabe se uma vaga
será devolvida, mas o ADR-006 põe `usage` antes de `projects`. Por isso `entitlements` publica dois
passos: travar (no início) e devolver (no fim). Travar o contador primeiro também serializa o
arquivamento com a criação na mesma organização: uma criação no limite e um arquivamento nunca veem
um estado intermediário.

**Sem ciclo com os outros fluxos.** A criação trava `usage` e a associação; a alteração trava o
projeto e a associação; a administração de membros trava associações e nunca `usage` nem projetos. O
arquivamento segue a mesma ordem de todos.

## 4. Quota

- O arquivamento de um projeto ativo devolve **exatamente uma** vaga, na mesma transação.
- O contador nunca fica negativo: o piso está na instrução e a constraint
  `usage_active_projects_not_negative` o confirma. Devolver vaga com o contador em zero é defeito de
  consistência e desfaz a transação inteira (provado).
- A mesma vaga nunca é devolvida duas vezes: a segunda tentativa encontra o projeto arquivado (sem
  efeito) ou a versão já mudada (`412`).
- Depois de cada arquivamento, contador = projetos ativos (provado em todos os cenários, inclusive
  concorrentes).
- A lógica de quota fica toda em `entitlements`; `projects` só chama os dois passos.

## 5. Dados e permissões

Changeset `projects/project-archiving.sql`, novo:

| Objeto | Permissão nova da aplicação | Por quê |
|---|---|---|
| `projects` | `UPDATE (status)` | O único estado que o produto muda |
| Função `projects_stamp_archive` e trigger | Nenhuma (`revoke all … from public`) | Grava `archived_at` ao arquivar e recusa voltar de `ARCHIVED` |

A aplicação não escreve `archived_at`, versão nem `updated_at`. O trigger existente
`projects_stamp_revision` move a versão uma única vez por `UPDATE`; o novo trigger não toca a versão,
então não há incremento duplo (provado: arquivar leva a versão de 0 a 1). Sem `DELETE`.

## 6. Concorrência provada

| Disputa | Desfechos aceitos | Invariante |
|---|---|---|
| Cinco arquivamentos do mesmo projeto, mesma versão | 1 arquivado, 4 `412` | Contador desce uma vez, um evento |
| Arquivamento e alteração do mesmo projeto, mesma versão | Um aplica; o outro recebe `409` (arquivado primeiro) ou `412` (alterado primeiro) | Contador = projetos ativos |
| Arquivamento e sexta criação no limite FREE | Arquivamento sempre aplica; a criação aplica só se veio depois | Contador 4 ou 5, sempre = projetos ativos, nunca acima do limite |

Em cada disputa, uma conexão segura a linha que todos precisam e o teste espera o PostgreSQL mostrar
todos esperando antes de liberar; repetido 3 vezes.

## 7. Desempenho medido

`EXPLAIN (ANALYZE, BUFFERS)` das instruções reais do adapter, como `nexus_app` com o contexto do
tenant, na base do laboratório (PostgreSQL 17 do Compose, 11.074 projetos em 176 organizações;
organizações de 10, 1.000 e 10.000 projetos), em 2026-12-25, cada uma desfeita com `rollback`:

| Instrução | Plano | Tempo | Buffers |
|---|---|---|---|
| Trava do contador (`usage … for update`) | `LockRows > Seq Scan usage` | 0,06–0,08 ms | 2–3 |
| `UPDATE` do status, projeto em organização de 10 / 1.000 / 10.000 projetos | `Index Scan` pela chave primária | 1,10 / 1,42 / 1,30 ms | 99 / 111 / 116 |
| Devolução da vaga | `Seq Scan usage` | 0,08–0,16 ms | 2–11 |

O custo do arquivamento não cresce com o tamanho da organização: o projeto é achado pela chave
primária, e os ~100 buffers do `UPDATE` são a manutenção dos índices de `projects` e as conferências
de constraint da linha nova, iguais em 10 e em 10.000 projetos. `usage` tem uma linha por
organização (176 no laboratório), em duas páginas; o planejador prefere ler as duas a usar a chave
primária. Com milhares de organizações, a chave primária passa a ser escolhida sem mudança de
código. Números de laboratório, não de produção.

## 8. Auditoria

`project.archived`, recurso `project`, com o identificador; nunca nome ou descrição. Na mesma
transação: falha da auditoria desfaz o status e a devolução da vaga (provado).

## 9. Decisões

| Tema | Decisão | Alternativa considerada |
|---|---|---|
| Repetição com a tag antiga | `412`, a mesma semântica do `API-04` | `204` ignorando a precondição em projeto arquivado: uma segunda interpretação de `If-Match` só para esta rota |
| Volta de `ARCHIVED` | Recusada pelo banco | Só pela aplicação: um defeito poderia reativar fora da quota |
| Resposta | `204` sem corpo | `200` com a representação: o cliente que precisar relê |
| Passos de quota | Travar e devolver, publicados por `entitlements` | Um passo só com callback: inverte o controle entre módulos sem ganho |
