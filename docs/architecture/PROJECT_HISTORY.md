# Histórico do projeto (`PRJ-06`)

> **English summary.** `GET …/projects/{projectId}/history` tells the life of one project, oldest
> event first: creation, changes, people joining and leaving, archiving. It reads the audit trail
> that every project operation already writes in its own transaction, so there is no second history
> to keep in step and no migration. OWNER and ADMIN read any project of the organization, a MANAGER
> only the ones it takes part in; MEMBER and VIEWER are refused before any database connection. The
> trail stores identifiers only: people appear by their current display name, and an edit says that
> the name or the description changed, never the values. Pages are keyset pages over
> `(occurred_at, id)`, with a cursor bound to the organization and the project, and each page costs
> three business statements whatever its size. The project page of the web interface shows it.

**Estado:** implementado, ainda não integrado na `main`. Autorizado pelo responsável em 2026-12-30, depois que a
[auditoria de aderência](../PROJECT_CHECKLIST.md#auditoria-de-aderência-ao-blueprint-v31) achou o requisito do
PRD (`FR-PRJ-09`, P0) sem implementação e sem registro.

## 1. O que o cliente ganha

Quem responde por um projeto abre a página dele e lê quando foi criado, quem o alterou, quem entrou, quem saiu e quando
foi arquivado, em frases e em ordem. Antes, essa resposta só existia na auditoria da organização, que o gestor não lê, e
separada em dois tipos de item: o projeto e os participantes.

## 2. Contrato HTTP

`GET /app/api/v1/organizations/{tenantId}/projects/{projectId}/history?limit=50&cursor=…`

```json
{"items": [
  {"id": "1f2e3d4c-…", "occurredAt": "2026-12-22T11:30:00Z", "action": "project.created",
   "actor": {"kind": "IDENTITY", "identityId": "8e1d2c3b-…", "currentDisplayName": "Ana Souza"},
   "member": null},
  {"id": "2a3b4c5d-…", "occurredAt": "2026-12-22T14:05:12.480Z", "action": "project.member_assigned",
   "actor": {"kind": "IDENTITY", "identityId": "8e1d2c3b-…", "currentDisplayName": "Ana Souza"},
   "member": {"identityId": "2b6e9f14-…", "currentDisplayName": "Bruno Lima"}}],
 "nextCursor": null}
```

| Item | Regra |
|---|---|
| O que aparece | `project.created`, `project.updated`, `project.member_assigned`, `project.member_unassigned` e `project.archived` |
| O que não aparece | Tarefas, pagamentos, plano, membros da organização, qualquer outro projeto e qualquer outra organização |
| `member` | Quem entrou ou saiu; `null` nas demais ações |
| Nomes | Os **atuais**, como em toda a trilha ([auditoria](AUDIT.md), seção 5.2). Quem saiu da organização ou nunca definiu nome vem com `currentDisplayName: null` e o identificador. Nunca e-mail |
| Ordem | Cronológica: `occurred_at` crescente, desempate por `id` crescente |
| Paginação | [Cursor opaco](../api/PAGINATION.md), amarrado à organização e ao projeto. De outro projeto, de outra organização ou sem uma posição válida: `400 project.invalid_cursor` |
| Cache | `Cache-Control: no-store` |
| API de integração | Não exposta (`GOV-45`) |

### Quem lê

| Quem chama | Resposta |
|---|---|
| OWNER, ADMIN | `200` para qualquer projeto da organização, ativo ou arquivado |
| MANAGER que participa do projeto | `200` |
| MANAGER que não participa | `404 project.not_found`, o mesmo de um projeto inexistente |
| MEMBER, VIEWER | `403 authorization.permission_denied`, também nos projetos de que participam e também para um projeto que não existe: a resposta não revela nada |
| Projeto de outra organização | `404 project.not_found` |
| Sem sessão; organização suspensa; sem associação ativa | `401`; `403 tenant.suspended`; `404 tenant.not_found` |

A permissão é `PROJECT_READ_HISTORY`, que já estava na [matriz](../product/ACCESS_CONTROL_MATRIX.md). Ela é perguntada duas
vezes: antes de abrir conexão, para recusar quem não leria projeto nenhum; e dentro da transação de leitura, com a
participação lida naquele instante. Um gestor retirado do projeto recebe `404` já na página seguinte.

## 3. Decisões

### 3.1 A fonte é a trilha de auditoria

| Alternativa | Vantagem | Por que sim ou não |
|---|---|---|
| **Ler `audit_events` (escolhida)** | Cada evento já é gravado na transação da mudança que descreve, é imutável e existe também para os projetos criados antes desta entrega | Nenhuma tabela, gatilho, migration ou privilégio novo. O que a trilha não guarda, o histórico não mostra |
| Tabela própria, `project_history` | Poderia guardar valores antigos e novos | Segunda verdade sobre o mesmo fato, a manter em acordo com a primeira. Guardar valores antigos conserva texto livre numa tabela imutável, o que a trilha evita de propósito. O requisito pede autor e data, não valores |
| Repassar a rota da auditoria, com filtro | Nenhum código no backend | A rota da auditoria é só do OWNER e do ADMIN, e o requisito inclui o MANAGER. Um filtro só alcança um tipo de item, e as participações são outro |

O módulo `projects` decide quem lê e pede os eventos ao módulo `audit` por um caso de uso, `ReadProjectTrailUseCase`.
Esse caso de uso não verifica permissão, e o contrato dele diz isso: quem chama já autorizou, dentro da transação da
organização. `audit` continua sendo o único que lê a tabela.

### 3.2 A ordem é a do que aconteceu

O critério de aceite do requisito pede ordem cronológica, e a tela conta uma história com começo: a criação abre a lista.
A auditoria da organização continua ao contrário, com o mais recente primeiro, porque responde a outra pergunta.

**Consequência a saber:** num projeto com mais de uma página de eventos (25, na tela), os mais recentes ficam nas páginas
seguintes. Se o uso real mostrar que a pergunta comum é "o que mudou por último", inverter a ordem é uma mudança pequena,
no contrato e na tela.

### 3.3 Os participantes entram no histórico

O requisito cita criação, alterações relevantes e arquivamento. Entrar e sair da equipe muda quem vê o projeto, e a
autorização desta entrega pede os dois eventos pelo nome. As tarefas não entram: têm os próprios eventos, e uma lista com
as duas coisas esconderia as poucas mudanças do projeto entre as muitas das tarefas.

## 4. A consulta e o seu custo

Três consultas de negócio por página, qualquer que seja o tamanho dela: o projeto com a participação de quem lê, a página
da trilha e um único lote com os nomes de todas as pessoas citadas, autores e participantes. Nenhuma por evento.

Os eventos do projeto têm o identificador dele em `resource_id`; os de participação, `<projeto>:<identidade>`. São duas
faixas do índice `audit_events_tenant_resource_idx (tenant_id, resource_type, resource_id, occurred_at, id)`. A primeira já
vem na ordem da página. A segunda vem ordenada por pessoa, e por isso é lida inteira e ordenada antes do corte.

Medido com `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, sob RLS, em 2026-12-31. Cada caso é um só projeto, numa trilha de
210 a 235 mil eventos. Nos dois últimos, as participações são mais recentes que todo o resto da trilha.

| Projeto | Consulta entregue | Com limite também no lado das participações |
|---|---|---|
| Comum: 100 participações | 0,2 ms · 110 buffers | 0,2 ms · 110 |
| 5.000 alterações e 5.000 participações | 4,1 ms · 5.124 | 3,6 ms · 5.124 |
| 5.000 participações | 3,9 ms · 5.129 | 3,6 ms · 5.129 |
| 25.000 participações | **15,9 ms · 1.593** | 31,1 ms · 29.326; 210 mil linhas lidas e descartadas |

**Por que o lado das participações não tem limite próprio.** Com ele, o planejador pode supor que achará logo as participações e
percorrer por data a trilha da organização inteira, como no último caso. Sem ele, a consulta nunca lê evento de outro
projeto: o custo cresce só com as participações do próprio projeto. São números de laboratório, não de produção.

Duas formas descartadas, medidas na mesma trilha antes desta versão da consulta: um filtro só, com `or` e `like`, varria a tabela
(26,8 ms num projeto comum), e um índice novo sobre os 36 primeiros caracteres não era usado, porque sob RLS o banco só leva ao
índice funções `leakproof`, e `left` não é.

Um teste mede isso a cada execução, na instrução real: com 20 mil eventos de outros 500 projetos e 300 participações do
projeto, uma página de 50 lê no máximo 301 linhas da tabela. Vale para o plano feito para os valores pedidos, para o
genérico, que as conexões do pool podem acabar usando, e com o planejador empurrado para percorrer a trilha.

## 5. Na tela

O cartão "Histórico" fica no fim da página do projeto ([interface web](WEB_FRONTEND.md), seção 3.4), só para quem pode
lê-lo. Aos demais, a página nem faz o pedido. Cada evento é uma frase com autor, data e hora: "Ana Souza adicionou Bruno
Lima ao projeto".

## 6. O que o histórico não conta

- **Qual campo mudou, e de quê para quê.** `project.updated` diz que o nome ou a descrição mudou. A trilha não guarda valores.
- **A entrada de quem criou.** Quem cria já participa, na mesma transação, e isso está dito na criação.
- **Os nomes da época.** Quem mudou de nome aparece com o de hoje.
- **Se a pessoa saiu do projeto ou da organização.** Quem é removido da organização sai dos projetos dela, e o registro é o
  mesmo `project.member_unassigned`, com quem removeu como autor. Isso vale também depois do arquivamento: num projeto
  arquivado, o último registro pode ser uma saída.
- **O instante exato da confirmação.** `occurredAt` é a hora do banco no começo da transação da mudança. Duas mudanças
  simultâneas podem aparecer na ordem em que começaram, e não na ordem em que foram confirmadas.
- **O que chega no meio da leitura.** Um evento confirmado entre uma página e outra, com início anterior ao da última
  linha lida, só aparece ao recomeçar a lista.

## 7. Provas

| O que está provado | Onde |
|---|---|
| Quem não leria projeto nenhum é recusado antes da transação; o MANAGER só lê onde participa; um lote de nomes por página | `DefaultListProjectHistoryUseCaseTest` |
| O identificador de participação é lido de volta como a mesma pessoa | `AssignmentIdentifierTest` |
| PostgreSQL real, como `nexus_app`: a vida inteira do projeto em ordem; nada de outro projeto, tarefa, pagamento ou organização; sete eventos no mesmo instante e páginas de 1, 2, 3, 8 e 9 sem lacuna nem repetição; dois eventos separados por um microssegundo; permissão decidida com a participação de agora; quem saiu da organização só com o identificador, também depois do arquivamento; linhas lidas por página | `ProjectHistoryIntegrationTest` |
| Cursor de ida e volta, de outra lista e com posição inválida | `ProjectHistoryCursorCodecTest` |
| HTTP: o que as rotas de projeto fizeram aparece; campos da resposta conferidos um a um; `403`, `404` e `401`; organização vizinha; cursor de outro projeto | `ProjectHistoryHttpIntegrationTest` |
| A rota para os 12 chamadores | `AuthorizationBoundaryHttpIntegrationTest` ([evidência](../security/AUTHORIZATION_EVIDENCE.md)) |
| Contrato publicado igual ao código, e resposta real conforme o contrato | `OpenApiContractIntegrationTest`, `OpenApiResponseConformanceIntegrationTest` |
| Tela: frases, ordem, papéis, paginação por teclado, falha com nova tentativa e largura estreita | `frontend/tests/unit/project-history.test.js`, `frontend/tests/e2e/pages/project.spec.js` |
| Aplicação real, com o Keycloak: o histórico conta, por nome, o que as outras jornadas fizeram com o projeto | `frontend/tests/e2e/runtime/projects.spec.js` |
