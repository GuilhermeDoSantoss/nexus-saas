# Paginação por cursor (`API-02`)

> **English summary.** Every paginated list of the browser API uses keyset pagination with an
> opaque cursor: `limit` from 1 to 100 (default 50), `cursor` taken verbatim from the previous
> page's `nextCursor`, and `nextCursor: null` on the last page. The database reads one row more
> than the page to know whether another follows, so no count query runs. The cursor names the list
> and its filter and only a position in the list's total order; it never carries the organization
> or any permission, which are resolved again on every page. An invalid cursor is a `400` problem
> document with the list's code that never echoes the value.

**Estado:** implementado para membros, colaboradores e convites (2026-12-24), projetos e
participantes (`PRJ-02`, `PRJ-05`), tarefas (`TSK-02`), a trilha de auditoria (`AUD-03`, cursor
do tipo `audit` amarrado à organização e a todos os filtros), o histórico de pagamentos (`PAY-10`,
cursor do tipo `payment` amarrado à organização) e o histórico de um projeto (`PRJ-06`, cursor do tipo
`project-history` amarrado à organização e ao projeto). A
lista das organizações da própria pessoa (`ORG-03`) continua sem paginação, por decisão registrada
no checklist.

## 1. Contrato

| Elemento | Regra |
|---|---|
| `limit` | Inteiro de 1 a 100; padrão 50. Fora da faixa: `400 request.validation_failed`; não numérico: `400 request.invalid_parameter` |
| `cursor` | Opcional; o valor exato de `nextCursor` da página anterior, codificado na URL. Inválido: `400` com o código da lista (`organization.invalid_member_cursor` em membros e colaboradores, `invitation.invalid_cursor` em convites, `project.invalid_cursor` em projetos, participantes e histórico do projeto, `task.invalid_cursor` em tarefas, `audit.invalid_cursor` na auditoria, `payment.invalid_cursor` em pagamentos) |
| Resposta | `200 {"items": [...], "nextCursor": "..." \| null}` |
| Ordem | Total, com o identificador como desempate. Membros e colaboradores: identidade, crescente. Convites, projetos, tarefas e pagamentos: instante de criação e identificador, decrescente. Auditoria: instante do evento e identificador, decrescente. Histórico de um projeto: os mesmos campos, crescente, porque conta a história desde a criação |
| Fim | `nextCursor: null`; a lista vazia é uma página vazia com `nextCursor: null` |

**Vínculo do cursor.** Cada cursor vale só para a lista e o filtro em que foi emitido:
`status=ACTIVE` e `status=REVOKED` da lista de membros, a visão de colaboradores e a lista de
convites têm cursores distintos. Usar um cursor em outra lista ou sob outro filtro responde `400`,
como qualquer cursor inválido.

**Incompatibilidade deliberada: cursores de membros emitidos antes do `API-02`.** O formato antigo
(`member:<identidade>`) não dizia a que lista nem a que filtro pertencia, e por isso servia na lista
de membros ativos, na de revogados e na visão de colaboradores. Desde o `API-02` esses cursores
respondem `400 organization.invalid_member_cursor`. Aceitá-los manteria exatamente o defeito
corrigido. A recusa não revela nada e não afeta dados: um cursor é só uma posição, e cada página é
autorizada de novo. Os cursores de convites mantiveram o formato e continuam válidos; um teste
monta um cursor como o codec antigo montava e confirma que ele continua a lista.

**Como o cliente se recupera.** Um `400` de cursor significa que a posição guardada não serve mais:
o cliente descarta o cursor e pede a primeira página, sem `cursor`, com o mesmo filtro. Não deve
repetir o mesmo cursor nem tentar corrigi-lo. Quando o formato dos cursores de membros mudou, nenhuma
tela listava recursos, então nenhum cliente real guardava um cursor antigo. Um cursor nunca
deve ser persistido além da navegação em curso.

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
| Cursor de outra organização | Membros, colaboradores e convites: só posiciona a lista da organização da rota; nada da outra aparece (Row-Level Security e o predicado de tenant). Projetos (`PRJ-02`): `400 project.invalid_cursor`, porque o cursor leva uma impressão digital da organização, como pede o FR-API-04 para a lista de projetos ([consulta de projetos](../architecture/PROJECT_ACCESS.md), seção 3). Participantes, histórico do projeto, tarefas, auditoria e pagamentos: a mesma recusa, com o código da lista |
| Visibilidade por papel (projetos) | O escopo (organização ou projetos atribuídos) vem da matriz em toda página e é predicado da mesma consulta que pagina: projetos invisíveis nunca encurtam uma página |

Não há retrato transacional entre requisições: cada página é uma transação curta de leitura. Uma
transação aberta entre requisições HTTP seguraria uma conexão e locks pelo tempo do usuário.

**Por que o cursor não é assinado.** Base64 é codificação, não criptografia nem integridade. Um
cursor editado só pode começar a lista da própria pessoa em outra posição, dentro do que ela já pode
ler. Assinar não protegeria nada a mais e traria uma chave para gerenciar.

**A hora editada tem limite.** O Java lê anos que o PostgreSQL não representa. Uma hora fora do ano 1 ao 9999 é recusada
na borda, com o código da lista, nos cursores e nos filtros de data da auditoria. Antes do `PRJ-06`, ela chegava à
consulta e respondia `500`.

## 4. Implementação

| Componente | Responsabilidade |
|---|---|
| `shared.application.dto.PageRequest<C>` | Posição opcional e tamanho; limites 1 a 100, padrão 50; `rowsToRead()` = tamanho + 1 |
| `shared.application.dto.KeysetSlice<T>` | Corta as linhas lidas na página e calcula a próxima posição a partir do último item mantido |
| `shared.adapter.inbound.web.OpaqueCursor` | Codificação e decodificação estrita: tamanho máximo 128, Base64 URL-safe, tipo da lista, campos do alfabeto seguro |
| `shared.adapter.inbound.web.CursorScope` | A impressão digital do que amarra um cursor (a organização e, onde há, o projeto e os filtros), numa forma só para todas as listas |
| `shared.adapter.inbound.web.ClientInstant` | A hora que vem de quem chama, em microssegundos ou ISO-8601, só na faixa que o banco representa |
| Codecs de cada lista (`MemberCursor`, `InvitationCursorCodec`) | Tipam os campos da posição e escolhem o código de erro da lista |
| Repositórios JDBC | Consulta keyset parametrizada (`(created_at, id) < (:createdAt, :id)` ou `identity_id > :after`) com `limit :size`; sem `OFFSET` e sem `COUNT` |

Cada lista mantém a própria ordem. O suporte compartilhado não impõe chave de ordenação nem gera
SQL.

## 5. Medições

**Como foi medido (2026-12-24).**

- `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` como `nexus_app`, com `app.tenant_id` da organização
  medida, numa transação desfeita.
- PostgreSQL 17.12 do laboratório (Docker, máquina de desenvolvimento em nuvem).
- **Três organizações** recebem o mesmo volume de membros e convites sintéticos ao mesmo tempo: uma é
  medida, as outras duas competem na mesma tabela. O banco do laboratório tinha mais 107
  organizações pequenas.
- Consultas exatamente como os repositórios as executam: todas as colunas, `limit` 51 (página padrão
  de 50 mais a linha que indica a próxima).
- Página intermediária: o cursor na metade da lista. Página profunda: o cursor a 30 itens do fim.
- Cada consulta roda uma vez para aquecer e três vezes medida; os tempos são a mediana.
- Os dados sintéticos são apagados no fim (contagem final: 0).

São números de laboratório, não SLA de produção.

| Recurso | Linhas por organização | Página | Plano (índice) | Linhas examinadas | Linhas retornadas | Buffers (hit/read) | Planejamento (ms) | Execução (ms) |
|---|---|---|---|---|---|---|---|---|
| Membros (ativos) | 100 | primeira | varredura sequencial `memberships` | 458 | 51 | 8/0 | 0,529 | 0,156 |
| Membros (ativos) | 100 | intermediária | varredura sequencial `memberships` | 458 | 51 | 8/0 | 0,571 | 0,124 |
| Membros (ativos) | 100 | profunda | varredura sequencial `memberships` | 458 | 31 | 8/0 | 0,551 | 0,112 |
| Colaboradores | 100 | primeira | varredura sequencial `memberships` | 458 | 51 | 8/0 | 0,500 | 0,130 |
| Colaboradores | 100 | intermediária | varredura sequencial `memberships` | 458 | 51 | 8/0 | 0,519 | 0,112 |
| Colaboradores | 100 | profunda | varredura sequencial `memberships` | 458 | 31 | 8/0 | 0,513 | 0,112 |
| Convites | 100 | primeira | varredura sequencial `invitations` | 360 | 51 | 15/0 | 0,657 | 0,208 |
| Convites | 100 | intermediária | varredura sequencial `invitations` | 360 | 49 | 15/0 | 0,638 | 0,229 |
| Convites | 100 | profunda | varredura sequencial `invitations` | 360 | 29 | 15/0 | 0,647 | 0,233 |
| Nomes da página (lote de 50) | 100 | primeira | Function Scan `display_names` | 50 | 1 | 500/0 | 0,081 | 2,075 |
| Membros (ativos) | 1.000 | primeira | Index Scan `memberships_pkey` | 51 | 51 | 50/0 | 0,553 | 0,097 |
| Membros (ativos) | 1.000 | intermediária | Index Scan `memberships_pkey` | 51 | 51 | 50/0 | 0,627 | 0,100 |
| Membros (ativos) | 1.000 | profunda | Bitmap Heap Scan `memberships`, Bitmap Index Scan `memberships_pkey` | 67 | 31 | 17/0 | 0,633 | 0,127 |
| Colaboradores | 1.000 | primeira | Index Scan `memberships_pkey` | 51 | 51 | 50/0 | 0,515 | 0,097 |
| Colaboradores | 1.000 | intermediária | Index Scan `memberships_pkey` | 51 | 51 | 50/0 | 0,547 | 0,096 |
| Colaboradores | 1.000 | profunda | Bitmap Heap Scan `memberships`, Bitmap Index Scan `memberships_pkey` | 67 | 31 | 17/0 | 0,551 | 0,118 |
| Convites | 1.000 | primeira | Index Scan `invitations_listing` | 51 | 51 | 7/0 | 0,607 | 0,132 |
| Convites | 1.000 | intermediária | Index Scan `invitations_listing` | 51 | 51 | 7/0 | 0,648 | 0,156 |
| Convites | 1.000 | profunda | Bitmap Heap Scan `invitations`, Bitmap Index Scan `invitations_listing` | 58 | 29 | 11/0 | 0,652 | 0,219 |
| Nomes da página (lote de 50) | 1.000 | primeira | Function Scan `display_names` | 50 | 0 | 689/0 | 0,084 | 2,078 |
| Membros (ativos) | 10.000 | primeira | Index Scan `memberships_pkey` | 51 | 51 | 54/0 | 0,559 | 0,159 |
| Membros (ativos) | 10.000 | intermediária | Index Scan `memberships_pkey` | 51 | 51 | 54/0 | 0,568 | 0,143 |
| Membros (ativos) | 10.000 | profunda | Index Scan `memberships_pkey` | 31 | 31 | 33/0 | 0,605 | 0,119 |
| Colaboradores | 10.000 | primeira | Index Scan `memberships_pkey` | 51 | 51 | 54/0 | 0,523 | 0,148 |
| Colaboradores | 10.000 | intermediária | Index Scan `memberships_pkey` | 51 | 51 | 54/0 | 0,539 | 0,144 |
| Colaboradores | 10.000 | profunda | Index Scan `memberships_pkey` | 31 | 31 | 33/0 | 0,559 | 0,117 |
| Convites | 10.000 | primeira | Index Scan `invitations_listing` | 51 | 51 | 7/0 | 0,620 | 0,142 |
| Convites | 10.000 | intermediária | Index Scan `invitations_listing` | 51 | 51 | 5/0 | 0,642 | 0,147 |
| Convites | 10.000 | profunda | Index Scan `invitations_listing` | 29 | 29 | 5/0 | 0,663 | 0,139 |
| Nomes da página (lote de 50) | 10.000 | primeira | Function Scan `display_names` | 50 | 0 | 693/0 | 0,080 | 2,185 |

**O que os números mostram.**

- **100 linhas por organização:** o planejador prefere varrer a tabela inteira (cerca de 458 linhas
  de membros no total, de todas as organizações), mais barato que o índice nesse tamanho. Row-Level
  Security e o filtro de tenant descartam o que não é da organização.
- **1.000 e 10.000 linhas:** as consultas descem pelos índices existentes (`memberships_pkey` e
  `invitations_listing`) a partir da posição e examinam a página mais uma linha. O custo não cresce
  com a profundidade: a página profunda de 10 mil custa o mesmo que a primeira. Em 1.000 linhas, a
  página profunda usou leitura por bitmap, porque restam poucas linhas.
- **Nomes de exibição:** uma única instrução por página (`lookup.display_names` com as 50
  identidades), não uma por pessoa. Leva cerca de 2 ms em qualquer volume. As identidades
  sintéticas não têm nome de exibição, por isso a coluna de linhas retornadas fica em 0 ou 1; o
  custo é o da busca, que acontece de qualquer forma.
- Nenhuma consulta usa `OFFSET` ou `COUNT`. Nenhum índice foi criado.

**Correção da medição anterior.** A rodada anterior selecionava só o identificador nos convites e
media uma única organização; por isso registrou, em 1.000 linhas, um "top-N" de 0,30 ms. Com as
colunas reais e três organizações, o plano é o índice `invitations_listing`.

**Hipóteses, não medidas.** Comportamento com cache frio de disco, sob concorrência de muitas
requisições e com centenas de milhares de membros numa organização. O produto não tem hoje lista que
chegue a esse volume.
