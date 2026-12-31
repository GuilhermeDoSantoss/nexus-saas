# Consulta e alteração de projetos (`PRJ-02`, `PRJ-03`)

> **English summary.** Every member lists and reads the projects of its organization that the
> permission matrix lets it read: OWNER and ADMIN every project, MANAGER, MEMBER and VIEWER only
> the projects they are assigned to. The scope is asked from the matrix on every request and becomes
> a predicate of the one keyset query that pages, so a page is cut from readable projects only and
> never filtered in memory. A hidden, foreign or unknown project answers the same `404
> project.not_found`. OWNER, ADMIN and an assigned MANAGER change the name and the description from
> a known version (`If-Match`, strong `ETag` of the version alone): the transaction locks the
> project, re-checks the caller's role under a share lock, refuses archived projects, evaluates the
> precondition, updates only if the version still matches, and records `project.updated`. A database
> trigger moves the version and the change time, so the application can never reset or skip one.
> None of this touches the plan's quota.

**Estado:** **concluído** (aceito em 2026-12-25; integrado na `main` em `31d16b6`, CI e CodeQL
verdes). Arquivar (`PRJ-04`) está em [arquivamento de projetos](PROJECT_ARCHIVING.md); um projeto
arquivado continua na lista e na leitura. Administrar participantes (`PRJ-05`) está em
[participantes de projetos](PROJECT_PARTICIPANTS.md), e o que aconteceu com um projeto (`PRJ-06`), em
[histórico do projeto](PROJECT_HISTORY.md).

## 1. O que o cliente ganha

Cada pessoa encontra os projetos em que trabalha, na ordem em que foram criados, sem ver os das
outras equipes: o gestor vê os projetos sob sua responsabilidade, a diretoria vê todos. Quem edita um
projeto parte da versão que leu; se alguém mudou antes, a edição é recusada com `412` e nada é
sobrescrito em silêncio, e a pessoa relê, vê o que mudou e repete. Uma organização que atingiu o
limite do plano continua lendo e editando os projetos que já tem.

## 2. Contrato HTTP

Sessão obrigatória; a organização vem da rota pelo resolvedor de tenant. Respostas comuns às três
rotas: `401` sem sessão; `403 tenant.suspended`; `404 tenant.not_found` sem associação ativa.

### 2.1 Listar: `GET …/projects?limit=50&cursor=…`

```json
{"items": [{"id": "…", "name": "Site institucional", "description": null, "status": "ACTIVE",
            "createdAt": "2026-12-25T10:00:00.123456Z", "updatedAt": "2026-12-25T10:00:00.123456Z"}],
 "nextCursor": "cHJvamVjdDox…"}
```

| Situação | Resposta |
|---|---|
| Página | `200`, mais recentes primeiro, empate desfeito pelo identificador; `nextCursor` `null` na última |
| `limit` fora de 1 a 100 | `400 request.validation_failed` |
| Cursor que a API não emitiu para esta organização | `400 project.invalid_cursor` (FR-API-04) |

Sem filtros, busca ou ordenação escolhida pelo cliente: nenhum foi aprovado. Projetos arquivados
aparecem, com o status (FR-PRJ-07). Os itens não levam versão: uma alteração parte da leitura do
projeto, cujo `ETag` a nomeia.

### 2.2 Ler: `GET …/projects/{projectId}`

`200` com o mesmo corpo de um item e `ETag` forte com a versão (`"0"`, `"1"`…). Projeto inexistente,
de outra organização, não visível a quem chama, ou identificador que não é UUID v4 canônico: `404
project.not_found`, igual nos quatro casos (FR-PRJ-04).

### 2.3 Alterar: `PATCH …/projects/{projectId}` com `If-Match`

| Corpo | Efeito |
|---|---|
| Campo ausente | Mantém o valor gravado |
| `"name": "…"` | Novo nome, normalizado e validado como na criação |
| `"name": null` | `400 project.invalid_name`: um projeto sempre tem nome |
| `"description": "…"` | Nova descrição |
| `"description": null` ou em branco | Remove a descrição (como na criação, em branco é "sem descrição") |
| Outro tipo JSON (número, objeto, lista) ou texto além de 600/8000 caracteres | `400 request.validation_failed` |
| `id`, `status`, `version`, `createdBy`, datas | Ignorados: nada disso é editável |
| Nada muda (mesmos valores depois de normalizar, ou nenhum campo editável) | `200` com o projeto atual; nenhuma versão nova, nenhum evento |

| Situação | Resposta |
|---|---|
| Alterado | `200` com o projeto gravado e o novo `ETag` |
| Sem token CSRF | `403 auth.csrf_rejected` |
| MEMBER ou VIEWER (atribuídos ou não) | `403 authorization.permission_denied`, antes de olhar o projeto |
| MANAGER não atribuído, ou projeto inexistente ou de outra organização | `404 project.not_found` |
| Papel perdido durante a requisição: ainda lê, não altera | `403 authorization.permission_denied` |
| Associação revogada durante a requisição | `404 tenant.not_found` |
| Projeto arquivado | `409 project.archived` (FR-PRJ-08) |
| `If-Match` ausente ou `*` | `428 request.precondition_required` |
| `If-Match` malformado | `400 request.invalid_precondition` |
| `If-Match` sem a versão atual | `412 project.version_mismatch` |
| Projeto travado por outra alteração por mais de 5 s | `503`; nada é gravado |

O `ETag` de projeto **não tem variante**: o corpo é o mesmo para todo membro que pode lê-lo (nenhum
papel, permissão ou atribuição de quem lê aparece nele). É o oposto do `ORG-03`, cujo corpo mostra o
papel de quem lê e por isso a tag o nomeia (`"3.owner"`). Uma tag de organização nunca casa com um
projeto e vice-versa.

## 3. Autorização contextual

![Consulta e alteração de projetos](diagrams/rendered/46-project-access-and-update.light.svg)

Visão 46 ([fonte](diagrams/source/46-project-access-and-update.mmd), [escuro](diagrams/rendered/46-project-access-and-update.dark.svg)).

| Papel | Lista e lê | Altera |
|---|---|---|
| OWNER, ADMIN | Todos os projetos | Todos os projetos |
| MANAGER | Os atribuídos | Os atribuídos |
| MEMBER, VIEWER | Os atribuídos | Nenhum |

**A matriz é perguntada, nunca reescrita.** `ProjectReadScopes` pergunta à matriz se o papel lê um
projeto ao qual **não** está atribuído: se sim, o escopo é a organização; se só com o fato
"atribuído", o escopo são os projetos atribuídos. O adaptador traduz o escopo num predicado `EXISTS`
sobre a chave primária de `project_members`. Nenhum nome de papel aparece no módulo de projetos nem
no SQL; mudar a matriz muda a lista.

**Leitura antes de alteração.** Ao alterar, a matriz decide primeiro se quem chama **lê** o projeto
(não lê: `404`, como se não existisse) e só depois se **altera** (não altera: `403`). Assim um
MANAGER não atribuído não descobre que o projeto existe, e um MEMBER atribuído, que o vê, recebe a
recusa honesta.

**Reavaliação em toda requisição.** O cursor é só uma posição. O escopo é recalculado a cada página,
com o papel da associação lido nesta requisição; na alteração, o papel é relido sob lock na
transação.

| Cursor usado por | Resultado |
|---|---|
| Outra organização (emitido listando B, usado em A) | `400 project.invalid_cursor`: o cursor leva uma impressão digital da organização (os primeiros 64 bits do SHA-256 do identificador). Não é o que isola tenants (o RLS e o predicado de tenant isolam); faz o mau uso falhar alto, como pede o FR-API-04 |
| Outra pessoa da mesma organização | Só posiciona a lista dela, com o escopo dela |
| Alguém cujo papel mudou entre páginas | A próxima página já usa o papel novo (provado) |
| Alguém removido de um projeto entre páginas | O projeto some da próxima página (provado) |
| Alguém removido da organização | `404 tenant.not_found` antes de qualquer leitura |

## 4. Fluxo da alteração e concorrência

1. **Antes de qualquer conexão:** a matriz com o fato mais favorável (`PROJECT_UPDATE` num projeto
   atribuído). MEMBER e VIEWER param aqui. Os campos enviados passam pelas regras de domínio.
2. **Na transação do tenant**, na ordem global de locks do ADR-006:
   1. `projects`: `select … for update of p`, com `lock_timeout` de 5 s, lendo no mesmo comando se
      quem chama está atribuído (`EXISTS` em `project_members`).
   2. `memberships`: a associação de quem chama, `FOR SHARE` (`LockMembershipRoleUseCase`), e a
      matriz de novo com o papel atual.
3. Projeto arquivado: `409`.
4. Precondição, só agora (RFC 9110, 13.2.1).
5. Nada muda: devolve o atual, sem escrita.
6. `update … set name, description where tenant_id, id and version = :lida returning version,
   updated_at`. O trigger `projects_stamp_revision` grava versão + 1 e o horário da alteração
   (`clock_timestamp()`, lido depois dos locks; [ADR-006](../adr/ADR-006-transactions-and-quota-enforcement.md), seção 4).
7. `project.updated` na auditoria. Qualquer falha desfaz tudo.

**Duas proteções contra perda de atualização, de propósito.** O lock da linha serializa as
alterações do mesmo projeto, e a comparação da versão no próprio `UPDATE` recusa uma gravação a
partir de versão antiga. Cada uma sozinha bastaria hoje; as duas ficam porque protegem contra
mudanças diferentes no futuro (um caminho novo que esqueça o lock, ou um que esqueça a precondição).
Há teste para cada uma em separado.

**Atribuição válida até o commit sem travar a atribuição.** Travar uma linha de `project_members`
exigiria `UPDATE` nela, que a aplicação não tem. Em vez disso, o contrato da porta exige que todo
fluxo que mude atribuições trave antes a linha do projeto, como o `PRJ-05` faz; como a alteração já
a segura, a atribuição lida continua válida até o commit. A única exceção é a saída da organização,
que apaga atribuições segurando a associação `FOR UPDATE` ([participantes](PROJECT_PARTICIPANTS.md),
seção 4).

**Sem ciclo com os fluxos existentes.** A criação trava `usage` e a associação de quem cria, e insere
linhas novas; a administração de membros trava associações `FOR UPDATE` e nunca projetos. A
alteração trava o projeto e depois a associação `FOR SHARE`, na ordem do ADR-006.

## 5. Quota

Listar, ler e alterar nunca chamam a reserva de vaga nem tocam `usage`, `subscriptions` ou o plano.
Provado: o contador não muda em leituras, páginas, alterações, conflitos de versão nem rollbacks, e
uma organização no limite do FREE altera seus projetos normalmente. Liberar vaga ao arquivar é o
[`PRJ-04`](PROJECT_ARCHIVING.md).

## 6. Dados e permissões

Changeset `projects/project-read-and-update.sql`, novo (nada aplicado foi editado):

| Objeto | Permissão nova da aplicação (`nexus_app`) | Por quê |
|---|---|---|
| `projects` | `SELECT (name, description, created_by, updated_at)` | Representação e reconstrução do agregado |
| `projects` | `UPDATE (name, description)` | Só os dois campos editáveis; também é o que permite `FOR UPDATE` |
| `project_members` | `SELECT (tenant_id, project_id, identity_id)` | Escopo da lista e fato de atribuição |
| Função `projects_stamp_revision` e trigger | Nenhuma (`revoke all … from public`) | Move versão e horário em toda alteração de projeto |

Sem `UPDATE` em status, `archived_at`, criador, organização, identificador, datas ou versão; sem
`DELETE`; sem escrita em atribuições. Isto é o que esta entrega trouxe: o arquivamento acrescentou
`UPDATE (status)` ([`PRJ-04`](PROJECT_ARCHIVING.md)) e a administração de participantes, `DELETE` em
`project_members` ([`PRJ-05`](PROJECT_PARTICIPANTS.md)). Um índice novo, `projects_listing (tenant_id, created_at desc,
id desc)`, criado depois de medido (seção 9). RLS inalterado (políticas `FOR ALL` com `USING` e
`WITH CHECK`).

## 7. Auditoria

`project.updated`, recurso `project`, com o identificador do projeto, o ator do contexto, o horário do
banco e o `correlationId`; nunca o nome ou a descrição, antigos ou novos. Na mesma transação da
alteração: se a auditoria falha, a alteração é desfeita e a versão fica a anterior (provado).
Alteração que não muda nada não gera evento. A consulta da trilha é o `AUD-03`.

## 8. Decisões e alternativas

| Tema | Decisão | Alternativas consideradas |
|---|---|---|
| Onde filtrar a visibilidade | Predicado da consulta que pagina, com escopo vindo da matriz | Filtrar em memória depois do `LIMIT` (páginas curtas e vazamento de contagem); uma consulta por papel no SQL (regra duplicada fora da matriz); um motor genérico de autorização (desproporcional) |
| Campo ausente × `null` no `PATCH` | Corpo lido como nós JSON | Campos `Optional<String>`: o Jackson 3 converte ausente e `null` no mesmo vazio (verificado); JSON Merge Patch com outro media type (sem necessidade) |
| Quem move a versão | Trigger no banco | `UPDATE (version)` para a aplicação, como no `ORG-03` (um defeito poderia zerar ou pular versões) |
| Cursor e organização | Impressão digital da organização no cursor | Só posicionar, como membros e convites (contraria o FR-API-04 para projetos); HMAC (segredo e rotação sem necessidade) |
| Ordem da lista | Mais recentes primeiro | Por nome (instável quando o nome muda; exigiria cursor diferente) |
| Edição sem mudança | `200` com o atual, sem versão nova | `400` (cliente que reenvia o mesmo formulário receberia erro); nova versão (eventos artificiais) |

## 9. Evidências e medições

Testes e laboratórios: registro de testes do checklist (`PRJ-02`, `PRJ-03`).

**Medições** (2026-12-25, `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` no contexto da organização,
PostgreSQL 17 do Compose, cache quente, uma execução). **Dataset de laboratório:** três organizações
com 10, 1.000 e 10.000 projetos, todos arquivados menos 5, e um MANAGER atribuído a um a cada 50
projetos, gravados pelo superusuário só para medir. Passam do limite comercial de propósito:
projetos arquivados não contam na quota e se acumulam com o tempo. Nenhum caminho de produção ignora
a quota. Uma instrução por requisição em todos os casos (sem N+1, sem `COUNT`). Não é desempenho de
produção.

| Projetos | Consulta | Acesso | Linhas examinadas em `projects` | Linhas devolvidas | Buffers | ms |
|---|---|---|---|---|---|---|
| 10.000 | Organização, 1ª página, **sem** `projects_listing` | Seq Scan `projects` + ordenação | 11.034 (inclui outras organizações, filtradas) | 51 | 197 | 6,108 |
| 10.000 | Organização, 1ª página | Index Scan `projects_listing` | 51 | 51 | 4 | 0,116 |
| 10.000 | Organização, página profunda | Bitmap `projects_listing` | 30 | 30 | 10 | 0,253 |
| 10.000 | Atribuídos, 1ª página | Seq Scan `projects` + hash de `project_members` | 11.034 | 51 | 200 | 1,724 |
| 10.000 | Atribuídos, página profunda | Bitmap `projects_listing` + `project_members` | 30 | 1 | 13 | 0,276 |
| 10.000 | Leitura de um projeto | Index Scan `projects_pkey` | 1 | 1 | 6 | 0,154 |
| 10.000 | Trava para alterar (`FOR UPDATE`) | Index Scan `projects_pkey` | 1 | 1 | 7 | 0,184 |
| 10.000 | `UPDATE` condicional (com trigger e FKs) | Index Scan `projects_pkey` | 1 | 1 | 87 | 0,989 |
| 1.000 | Organização, 1ª página | Index Scan `projects_listing` | 51 | 51 | 4 | 0,137 |
| 1.000 | Atribuídos, 1ª página | `project_members` + `projects_pkey` | 20 | 20 | 69 | 0,288 |
| 10 | Organização, 1ª página | Bitmap `projects_listing` | 10 | 10 | 9 | 0,155 |

**Índice criado com evidência.** Sem `projects_listing`, a primeira página da organização de 10.000
projetos varria a tabela inteira (inclusive linhas de outras organizações, descartadas pelo filtro)
e ordenava todos os projetos dela; com ele, lê só as linhas da página.

**Observação sem índice.** No escopo "atribuídos" com 10.000 projetos, o planejador ainda escolhe
varredura com hash de `project_members` (1,7 ms), porque a tabela de atribuições é pequena no
laboratório. Um índice `(tenant_id, identity_id)` em `project_members` foi medido e não mudou o
plano. O `PRJ-05` criou esse índice (`project_members_by_identity`) por outro motivo: apagar as
atribuições de quem sai da organização ([participantes](PROJECT_PARTICIPANTS.md)).

## 10. Limites conhecidos

- A suspensão da organização é verificada na resolução da requisição, não de novo na transação
  (como na criação); uma requisição já resolvida pode terminar ([suspensão](ORGANIZATION_SUSPENSION.md),
  seção 4).
- Cursores de membros e convites continuam só posicionando a lista quando vêm de outra organização;
  a vinculação à organização começou nos projetos, por causa do FR-API-04, e vale também para as
  listas criadas depois ([paginação](../api/PAGINATION.md)).
- Sem idempotência na alteração: repetir o mesmo `PATCH` com o `ETag` já consumido responde `412`,
  o que protege de duplicidade sem chave extra.
