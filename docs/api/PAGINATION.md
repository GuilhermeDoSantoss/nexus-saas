# Paginação por cursor (`API-02`)

> **English summary.** Every paginated list of the browser API uses keyset pagination with an
> opaque cursor: `limit` from 1 to 100 (default 50), `cursor` taken verbatim from the previous
> page's `nextCursor`, and `nextCursor: null` on the last page. The database reads one row more
> than the page to know whether another follows, so no count query runs. The cursor names the list
> and its filter and only a position in the list's total order; it never carries the organization
> or any permission, which are resolved again on every page. An invalid cursor is a `400` problem
> document with the list's code that never echoes the value.

**Estado:** implementado para membros, colaboradores e convites (2026-12-24). Projetos, tarefas e
a consulta da auditoria usarão o mesmo suporte quando existirem (`PRJ-02`, `TSK-02`, `AUD-03`). A
lista das organizações da própria pessoa (`ORG-03`) continua sem paginação, por decisão registrada
no checklist.

## 1. Contrato

| Elemento | Regra |
|---|---|
| `limit` | Inteiro de 1 a 100; padrão 50. Fora da faixa: `400 request.validation_failed`; não numérico: `400 request.invalid_parameter` |
| `cursor` | Opcional; o valor exato de `nextCursor` da página anterior, codificado na URL. Inválido: `400` com o código da lista (`organization.invalid_member_cursor` em membros e colaboradores, `invitation.invalid_cursor` em convites) |
| Resposta | `200 {"items": [...], "nextCursor": "..." \| null}` |
| Ordem | Total, com o identificador como desempate. Membros e colaboradores: identidade, crescente. Convites: instante de criação e identificador, decrescente |
| Fim | `nextCursor: null`; a lista vazia é uma página vazia com `nextCursor: null` |

**Vínculo do cursor.** Cada cursor vale só para a lista e o filtro em que foi emitido:
`status=ACTIVE` e `status=REVOKED` da lista de membros, a visão de colaboradores e a lista de
convites têm cursores distintos. Usar um cursor em outra lista ou sob outro filtro responde `400`,
como qualquer cursor inválido. Cursores de membros emitidos antes dessa separação também respondem
`400`; o cliente recomeça a lista. Os de convites mantiveram o formato e continuam válidos.

## 2. Exemplos

Primeira página:

```http
GET /app/api/v1/organizations/{tenantId}/members?status=ACTIVE&limit=2
```
```json
{ "items": [ { "identityId": "1b6f…", "role": "OWNER", … }, { "identityId": "4c02…", … } ],
  "nextCursor": "bWVtYmVyLWFjdGl2ZTo0YzAy…" }
```

Próxima página (o cursor vai como veio, codificado na URL):

```http
GET /app/api/v1/organizations/{tenantId}/members?status=ACTIVE&limit=2&cursor=bWVtYmVyLWFjdGl2ZTo0YzAy…
```

Última página: os itens restantes e `"nextCursor": null`.

Cursor inválido (o valor enviado não aparece na resposta):

```json
{ "type": "/problems/bad-request", "title": "Bad request", "status": 400,
  "code": "organization.invalid_member_cursor",
  "detail": "The cursor is not valid; use the nextCursor of the previous page.",
  "instance": "/app/api/v1/organizations/{tenantId}/members", "correlationId": "…" }
```

## 3. Garantias e limites

| Situação | O que acontece |
|---|---|
| Lista sem mudanças | Cada item aparece uma única vez, na ordem total |
| Item removido antes da sua página | Não aparece |
| Item novo depois da posição atual | Aparece numa página seguinte |
| Item novo antes da posição atual | Não aparece nesta navegação; aparece na próxima, a partir do início |
| Campo de ordenação muda durante a navegação | Hoje nenhuma lista ordena por campo mutável (identidade e instante de criação não mudam). Uma lista futura que ordene por campo mutável pode repetir ou omitir esse item; a garantia vale para a posição, não para um retrato |
| Membro removido entre páginas | A página seguinte responde `404 tenant.not_found`: cada página é autorizada de novo |
| Cursor de outra organização | Só posiciona a lista da organização da rota; nada da outra aparece (Row-Level Security e o predicado de tenant) |

Não há retrato transacional entre requisições: cada página é uma transação curta de leitura. Uma
transação aberta entre requisições HTTP seguraria uma conexão e locks pelo tempo do usuário.

**Por que o cursor não é assinado.** Base64 é codificação, não criptografia nem integridade. Um
cursor editado só pode começar a lista da própria pessoa em outra posição, dentro do que ela já pode
ler. Assinar não protegeria nada a mais e traria uma chave para gerenciar.

## 4. Implementação

| Componente | Responsabilidade |
|---|---|
| `shared.application.dto.PageRequest<C>` | Posição opcional e tamanho; limites 1 a 100, padrão 50; `rowsToRead()` = tamanho + 1 |
| `shared.application.dto.KeysetSlice<T>` | Corta as linhas lidas na página e calcula a próxima posição a partir do último item mantido |
| `shared.adapter.inbound.web.OpaqueCursor` | Codificação e decodificação estrita: tamanho máximo 128, Base64 URL-safe, tipo da lista, campos do alfabeto seguro |
| Codecs de cada lista (`MemberCursor`, `InvitationCursorCodec`) | Tipam os campos da posição e escolhem o código de erro da lista |
| Repositórios JDBC | Consulta keyset parametrizada (`(created_at, id) < (:createdAt, :id)` ou `identity_id > :after`) com `limit :size`; sem `OFFSET` e sem `COUNT` |

Cada lista mantém a própria ordem. O suporte compartilhado não impõe chave de ordenação nem gera
SQL.

## 5. Medições

`EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, com o contexto da organização. Dados sintéticos
commitados numa organização do banco descartável do laboratório, medição em transação desfeita e
limpeza no fim. São números de laboratório, não SLA de produção.

| Linhas na organização | Membros, 1ª página | Membros, página do meio | Convites, 1ª página | Convites, página do meio |
|---|---|---|---|---|
| 100 | 0,07 ms (varredura, tabela pequena) | 0,05 ms | 0,05 ms | 0,07 ms |
| 1.000 | 0,05 ms (`memberships_identity_id_idx`) | 0,05 ms | 0,30 ms (top-N) | 0,22 ms |
| 10.000 | 0,10 ms (`memberships_pkey`) | 0,10 ms | 0,10 ms (`invitations_listing`, de trás para frente) | 0,10 ms |

Em 10 mil linhas, as duas consultas descem pelo índice existente a partir da posição e leem 51
linhas. Não foi criado índice. A medição de convites selecionou só o identificador; a consulta real
lê as demais colunas na tabela, com o mesmo acesso pelo índice.
