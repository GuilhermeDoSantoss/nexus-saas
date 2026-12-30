# Tarefas de projetos (`TSK`)

> **English summary.** A task belongs to one project of one organization, is born `TODO` and only
> moves along the state machine approved on 2026-12-25 (`GOV-05`): `TODO → IN_PROGRESS | CANCELED`,
> `IN_PROGRESS → TODO | BLOCKED | DONE | CANCELED`, `BLOCKED → IN_PROGRESS | DONE | CANCELED`,
> `DONE → IN_PROGRESS` (reopening), `CANCELED` terminal. Progress is the status itself: no approved
> requirement defines another progress field. The due date is an optional calendar date with no
> reminder (`GOV-13`). The database refuses a task whose project or creator belongs to another
> organization, and an assignee who does not take part in the project; removing a participant, or a
> member leaving the organization, first unassigns its tasks in the same transaction, each audited
> as `task.unassigned`. `TSK-01` delivers the domain, the table and its store; creating, listing,
> changing and assigning through the API came with `TSK-02` and `TSK-03`; a VIEWER never holds a
> task.

**Estado:** `TSK-01` integrado na `main` em `8a34abe`, `TSK-02` em `b890f6a` e `TSK-03` em
`6863c0d` e `TSK-04` (regressão e isolamento) em `7c1d5ae`.

## 1. O que o cliente ganha

Cada projeto passa a ter tarefas com estado, responsável e prazo, sob as mesmas garantias dos
projetos: isolamento por organização, versão para alterações concorrentes e trilha de auditoria.
Quem sai do projeto ou da empresa nunca deixa tarefa presa a si: ela fica sem responsável, e o
histórico registra quem causou a remoção.

## 2. Máquina de estados (`GOV-05`, decidida em 2026-12-25)

![Ciclo de vida da tarefa](diagrams/rendered/49-task-lifecycle.light.svg)

Visão 49 ([fonte](diagrams/source/49-task-lifecycle.mmd), [escuro](diagrams/rendered/49-task-lifecycle.dark.svg)).

| De \ Para | TODO | IN_PROGRESS | BLOCKED | DONE | CANCELED |
|---|:-:|:-:|:-:|:-:|:-:|
| **TODO** | — | ✅ | ❌ | ❌ | ✅ |
| **IN_PROGRESS** | ✅ | — | ✅ | ✅ | ✅ |
| **BLOCKED** | ❌ | ✅ | — | ✅ | ✅ |
| **DONE** | ❌ | ✅ reabrir | ❌ | — | ❌ |
| **CANCELED** | ❌ | ❌ | ❌ | ❌ | — terminal |

- Mudança fora da tabela: `409 task.invalid_transition`, qualquer que seja o papel.
- Pedir o mesmo estado não é transição: não grava, não versiona, não audita.
- A tabela vive num só lugar (`TaskStatus`); o banco guarda só os nomes (`tasks_status_valid`).
- **Progresso.** Nenhum requisito aprovado define campo de progresso (matriz N5, FR-TSK-06,
  ADR-005 e personas falam em "estado e progresso" sem tipo, escala ou regra). O progresso é o
  próprio estado. Um campo novo só entra por requisito aprovado e changeset novo.

## 3. Modelo e invariantes

Changeset `tasks/tasks.sql`:

| Coluna | Regra |
|---|---|
| `tenant_id`, `id` | Chave `(tenant_id, id)`; `id` UUID v4 gerado no servidor |
| `project_id` | FK composta `(tenant_id, project_id) → projects` |
| `title` | Mesma regra do nome de projeto: NFC, 1 a 150, uma linha, sem controle nem direção de texto |
| `description` | Opcional; mesma regra da descrição de projeto: 1 a 2000, só a quebra de linha como controle |
| `status` | Os cinco estados; nasce `TODO` (default) |
| `assignee_identity_id` | Opcional; FK composta `(tenant_id, project_id, assignee) → project_members`, `NO ACTION` |
| `due_date` | Opcional; `date`, sem hora nem fuso (`GOV-13`) |
| `created_by` | FK composta `(tenant_id, created_by) → memberships` |
| `version`, `created_at`, `updated_at` | Do banco; o trigger `tasks_stamp_revision` move versão e data em toda alteração, com a data lida no momento da alteração (`clock_timestamp()`), nunca antes da criação ([ADR-006](../adr/ADR-006-transactions-and-quota-enforcement.md), seção 4) |

**Por que o responsável aponta para `project_members`, e não para `memberships`.** O banco garante
sozinho que o responsável participa do próprio projeto, não só da organização. Com `NO ACTION`,
remover uma participação a que uma tarefa ainda aponta falha: a aplicação precisa desatribuir as
tarefas antes, auditando cada uma. Um `SET NULL` silencioso perderia a trilha.

**Grants da aplicação:** `INSERT` sem status, versão nem datas; `UPDATE` só de título, descrição,
status, responsável e prazo; `SELECT` das colunas da representação; sem `DELETE`.

**Índices:** `tasks_listing (tenant_id, project_id, created_at desc, id desc)` para a lista do
`TSK-02`; `tasks_by_assignee (tenant_id, assignee_identity_id, project_id)`, parcial (só com
responsável), para a desatribuição e para a conferência da FK a cada remoção de participação.

## 4. Desatribuição na saída do participante (`GOV-05`)

| Evento | Efeito, na mesma transação | Auditoria |
|---|---|---|
| Remoção do participante de um projeto ativo (`PRJ-05`) | As tarefas dele nesse projeto ficam sem responsável; depois a participação é removida | `task.unassigned` por tarefa, autor = quem removeu |
| Saída da organização (`ACC-02`) | As tarefas dele em todos os projetos, inclusive arquivados, ficam sem responsável; depois as participações | `task.unassigned` por tarefa, autor = o administrador |
| Remoção do participante de projeto arquivado | Recusada (`409 project.archived`): operação de negócio | Nada |

A tarefa mantém título, estado e histórico; a versão avança uma vez. Uma falha da trilha desfaz a
desatribuição e a remoção juntas.

**Projetos arquivados.** Operações de negócio sobre as tarefas (criar, alterar, atribuir) são
recusadas com `409 project.archived` (`TSK-02`, `TSK-03`). A desatribuição por saída da organização
é a única escrita permitida ali: ela preserva a integridade referencial e é auditada. O
rebaixamento a VIEWER não toca tarefas de projetos arquivados.

## 5. Ordem de locks (ADR-006, emenda de 2026-12-25 e correção de 2026-12-26)

```
usage → subscriptions → payments → projects → memberships → invitations → project_members → tasks → tenants → payment_notifications → payment_checks
```

Na remoção de participante e na saída da organização, as tarefas são desatribuídas **antes** de
apagar a participação (a chave estrangeira exige), segurando a linha que serializa esses escritores;
a exceção está registrada no ADR-006.

A saída de um membro trava a associação `FOR UPDATE` e só então escreve tarefas e participações;
a remoção de participante trava o projeto, depois as associações, depois escreve. Quem altera
tarefas (`TSK-02`, `TSK-03`) segue `projects (FOR SHARE) → memberships (FOR SHARE) → tasks`, com a
versão comparada no `UPDATE`; o rebaixamento a VIEWER trava a associação `FOR UPDATE` e só então
escreve tarefas, sem travar projetos.
Comprovado por `TaskLockOrderConcurrencyIntegrationTest` (saída × remoção de participante e saída ×
arquivamento, cada uma 3 vezes, sem deadlock) e pelas suítes concorrentes existentes de projetos,
participantes, arquivamento, criação e administração de membros, todas verdes.

## 6. Desempenho medido

`EXPLAIN (ANALYZE, BUFFERS)` das instruções reais do adapter, como `nexus_app` com o contexto do
tenant, na base do laboratório (organização de 10.000 projetos e 20.000 tarefas, 400 delas de um
mesmo responsável), em 2026-12-25, cada uma desfeita com `rollback`:

| Instrução | Plano | Tempo | Buffers |
|---|---|---|---|
| Ler uma tarefa | `Index Scan` na chave primária | 0,15 ms | 3 |
| Inserir uma tarefa com responsável e prazo | Inserção com as três FKs conferidas | 2,15 ms | 117 |
| Alterar com versão | `Index Scan` na chave primária | 1,04 ms | 84 |
| Desatribuir num projeto | `Index Scan` em `tasks_by_assignee` | 1,10 ms | 117 |
| Desatribuir na saída (400 tarefas) | `Bitmap Index Scan` em `tasks_by_assignee` | 6,11 ms | 4.940 |
| Conferência da FK ao remover uma participação | Trigger de `tasks_assignee_fkey` | 0,20 ms | — |

Nenhuma instrução cresce com o número de tarefas da organização: todas chegam pela chave ou por
`tasks_by_assignee`. Sem esse índice, cada remoção de participação varreria as tarefas da
organização para conferir a FK. Números de laboratório, não de produção.

## 7. Provas do `TSK-01`

| Tema | Teste |
|---|---|
| 25 combinações de estado, terminal, reabertura, texto, prazo, mudança sem efeito, identificador | `TaskRulesTest` |
| Nasce `TODO` na versão 0, versão comparada no `UPDATE`, responsável só participante, nada cruza organizações, grants mínimos, constraints, participação com tarefa não sai em silêncio | `TaskStoreIntegrationTest` |
| Desatribuição auditada na remoção e na saída, arquivados incluídos, recusa em arquivado, rollback | `TaskUnassignmentIntegrationTest`, `ProjectMemberUseCasesTest` |
| Ordem de locks emendada sob concorrência | `TaskLockOrderConcurrencyIntegrationTest` |

## 8. Criar, listar e ler (`TSK-02`)

![Criação, listagem e leitura de tarefas](diagrams/rendered/50-task-creation-and-reading.light.svg)

Visão 50 ([fonte](diagrams/source/50-task-creation-and-reading.mmd), [escuro](diagrams/rendered/50-task-creation-and-reading.dark.svg)).

| Rota | Quem | Respostas |
|---|---|---|
| `POST …/projects/{p}/tasks` `{title, description?, assigneeId?, dueDate?}` | OWNER, ADMIN, MANAGER atribuído | `201` com `Location`, `ETag "0"` e a tarefa em `TODO`; `403` MEMBER e VIEWER; `404 project.not_found`; `409 project.archived`; `400 task.invalid_title`, `task.invalid_description`, `task.invalid_due_date`; `422 task.assignee_not_participant` |
| `GET …/projects/{p}/tasks?status=&assigneeId=&limit=&cursor=` | Quem lê o projeto | `200` `{items, nextCursor}`, mais recentes primeiro, desempate por identificador; `400 task.invalid_filter`, `task.invalid_cursor`; `404 project.not_found` |
| `GET …/projects/{p}/tasks/{t}` | Quem lê o projeto | `200` com `ETag` da versão; `404 task.not_found` (inclusive tarefa de outro projeto) |

**Criação, na ordem do ADR-006.** Antes do banco, a matriz recusa MEMBER e VIEWER e o domínio
valida título e descrição. Na transação:

1. O projeto `FOR SHARE`: bloqueia o arquivamento (que usa `FOR UPDATE`) sem bloquear outras
   tarefas do mesmo projeto.
2. As associações de quem cria e do responsável, juntas, `FOR SHARE`.
3. A matriz de novo com o papel travado.
4. Projeto arquivado é recusado; o responsável precisa ter associação ativa e participar do
   projeto (o banco confere a participação de novo pela FK).
5. A tarefa nasce `TODO` na versão 0, e `task.created` é auditado por último.

O corpo não escolhe estado, versão, criador nem projeto.

**Leitura.** Quem lê o projeto lê as tarefas (`TASK_READ`, as mesmas células de `PROJECT_READ`).
Uma transação de leitura com duas instruções por página: o projeto com o fato de atribuição, e uma
página de tarefas com `limit + 1`, sem consulta por tarefa. Os filtros fazem parte da mesma
consulta, então uma página filtrada nunca vem curta. O cursor guarda a última posição e uma
impressão digital da organização, do projeto e dos filtros.

**Responsável VIEWER.** O `TSK-02` foi entregue aceitando qualquer participante como responsável;
a regra do VIEWER (seção 9) foi decidida depois e passou a valer também na criação
(`422 task.assignee_not_eligible`).

**Desempenho medido** (`EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, laboratório, projeto com
5.002 tarefas, 1 em cada 5 `DONE`):

| Consulta | Plano | Tempo | Buffers |
|---|---|---|---|
| 1ª página sem filtro | `Index Scan` em `tasks_listing`, para em 51 linhas | 0,23 ms | 53 |
| Página do meio (keyset) | O mesmo, a partir da posição | 0,24 ms | 55 |
| Filtro `status=DONE` | `tasks_listing` com filtro: lê ~255 linhas para achar 51 | 1,58 ms | 217 |
| Filtro por responsável | `tasks_by_assignee` | 0,15 ms | 8 |
| Ler uma tarefa do projeto | Chave primária | 0,17 ms | 6 |

O filtro por estado lê, no pior caso, todas as tarefas de um projeto quando o estado é raro: o custo
fica limitado ao projeto, nunca à organização. Um índice por estado só entra com medição que o
justifique. Números de laboratório, não de produção.

## 9. Alterar, transicionar e atribuir (`TSK-03`)

![Alteração de tarefa e regra do VIEWER](diagrams/rendered/51-task-change-and-assignment.light.svg)

Visão 51 ([fonte](diagrams/source/51-task-change-and-assignment.mmd), [escuro](diagrams/rendered/51-task-change-and-assignment.dark.svg)).

`PATCH …/projects/{p}/tasks/{t}` com `If-Match` e qualquer de `title`, `description`, `status`,
`assigneeId`, `dueDate`, como num merge JSON: campo ausente fica como está, `null` remove a
descrição, o responsável ou o prazo e é recusado para o título e o estado.

**Cada parte pede a sua permissão.**

| Parte | Permissão | Quem |
|---|---|---|
| Título, descrição, prazo | `TASK_UPDATE` | OWNER, ADMIN, MANAGER atribuído |
| Responsável | `TASK_ASSIGN` | OWNER, ADMIN, MANAGER atribuído |
| Estado (o progresso) | `TASK_UPDATE_PROGRESS` | OWNER, ADMIN, MANAGER atribuído, MEMBER responsável |

Pedido sem campo nenhum pede a mais fraca (`TASK_UPDATE_PROGRESS`). O MEMBER responsável conclui e
reabre a própria tarefa e não muda mais nada; VIEWER não altera nada.

**Ordem.** Antes do banco, cada permissão pedida com os fatos mais favoráveis (VIEWER e MEMBER
mandando título recusados sem conexão) e título e descrição validados. Na transação: projeto `FOR
SHARE`; a tarefa lida; as associações de quem chama e do responsável a julgar `FOR SHARE`; a matriz
de novo com o papel travado (`404 project.not_found`, `404 task.not_found`, `403`; "é o
responsável" vem da tarefa gravada); arquivado `409`; transição `409 task.invalid_transition`;
responsável `422`; `If-Match` `428`/`412`. Sem mudança efetiva, a resposta é a tarefa como está, sem
versão nem evento. Com mudança, o `UPDATE` compara a versão de novo e grava um evento por tipo de
mudança, por último.

**Eventos de auditoria.** `task.updated` (título, descrição ou prazo), `task.status_changed`,
`task.completed` (→ `DONE`), `task.canceled` (→ `CANCELED`), `task.reopened` (`DONE → IN_PROGRESS`),
`task.assigned` e `task.unassigned`; recurso `task`, nunca o título.

### Regra do VIEWER (decidida em 2026-12-25)

| Situação | Comportamento |
|---|---|
| Atribuir a um VIEWER (criação ou `PATCH`) | `422 task.assignee_not_eligible` |
| Membro rebaixado a VIEWER | Na mesma transação da mudança de papel: `TODO`, `IN_PROGRESS` e `BLOCKED` de projetos ativos ficam sem responsável, cada uma com `task.unassigned` e o administrador como autor |
| Tarefas `DONE` e `CANCELED` do rebaixado | Guardam o responsável: histórico |
| Tarefas de projetos arquivados | Não mudam (somente leitura) |
| Reabrir `DONE → IN_PROGRESS` com responsável VIEWER | `422 task.assignee_not_eligible`; o mesmo pedido pode trocar ou remover o responsável |
| Promoção posterior | Não restaura atribuições |

**Decisões de interpretação.** Aprovadas pelo responsável em 2026-12-25: reabrir com responsável
VIEWER é recusado com `422`, e o mesmo pedido pode corrigir a atribuição; tarefas de projetos já
arquivados são preservadas no rebaixamento. **Corrida entre arquivamento e rebaixamento:** evidência
apresentada (`TaskDemotionArchiveOrderIntegrationTest`, 4 ordens fixadas por travas seguradas, cada
uma 3 vezes), **exceção aprovada pelo responsável em 2026-12-25**, com a auditoria e a ordem de locks
do ADR-006 preservadas:

| Ordem | Resultado |
|---|---|
| Arquivamento confirmado antes do rebaixamento | Tarefa do projeto arquivado mantém o responsável; nenhum `task.unassigned` |
| Rebaixamento confirmado antes do arquivamento | Tarefa sem responsável, um `task.unassigned`; o arquivamento acontece depois |
| Arquivamento (por MANAGER) confirmado enquanto o rebaixamento espera na linha da tarefa | O arquivamento não espera nada; o rebaixamento termina e desatribui, auditado, porque o PostgreSQL relê a linha da tarefa, não o projeto lido no snapshot do comando |
| Arquivamento por OWNER enquanto o rebaixamento segura as associações | O arquivamento espera a associação do OWNER, atrás do rebaixamento; os dois terminam, sem deadlock |

Em todas as ordens: as duas operações terminam, cada mudança é auditada, nenhuma tarefa aberta de
projeto ativo fica com VIEWER, e a única espera possível é a do arquivamento atrás do rebaixamento,
como permite a ordem do ADR-006 (o rebaixamento nunca espera algo que o arquivamento segura).

**Onde a regra mora.** Na matriz central, como permissão `TASK_HOLD_ASSIGNMENT` (N6), perguntada
sobre o papel do responsável e sobre o papel novo na mudança de papel: nenhum `VIEWER` escrito no
código de tarefas. O banco garante a participação (FK); o papel ele não vê, por isso a regra vale
com travas: atribuir trava a associação do responsável `FOR SHARE`, e rebaixar a trava `FOR UPDATE`.
Quem chega primeiro decide; quem chega depois enxerga o estado já gravado.

**Atribuições anteriores incompatíveis.** A regra chegou depois do `TSK-02`, que aceitava VIEWER.
Verificado em 2026-12-25 no banco do laboratório: 0 tarefas com VIEWER responsável, em qualquer
estado, entre 25.001. Não há ambiente de produção. Proposta de regularização, para quando houver
dados reais: (1) detectar, por organização e com o contexto de tenant da aplicação, as tarefas
abertas de projetos ativos com responsável VIEWER (a consulta acima); (2) desatribuí-las pela mesma
operação do rebaixamento, com auditoria, num procedimento revisado e executado por operador; (3) a
verificação já roda no laboratório de recuperação (`VAL-03`, desde o `TSK-04`): um banco restaurado
com o desvio é apontado e não deve ser usado. Uma migration não serve: a role de migrations não
escreve linhas sob RLS forçada, e não deve.

**Desempenho medido** (`EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, laboratório):

| Operação | Plano | Tempo |
|---|---|---|
| Ler a tarefa no `PATCH` | Chave primária | 0,15 ms |
| `UPDATE` com versão comparada | Chave primária | 1,28 ms |
| Rebaixamento: 600 tarefas abertas de 5 projetos ativos (mais 200 `DONE`, 200 `CANCELED` e 400 de arquivados intocadas) | `tasks_by_assignee` em laço com os projetos ativos | 8,93 ms |

## 10. Regressão e isolamento (`TSK-04`)

Sem código de produção novo: o `TSK-04` prova, em conjunto, o que o `TSK-01` ao `TSK-03` prometem.

| Garantia | Prova |
|---|---|
| Projeto arquivado: tarefas só leitura | `TaskArchivedProjectIntegrationTest`: leitura funciona; criar, as seis alterações e remover participante `409`, sem efeito nem evento; rebaixamento não toca; a saída do responsável é a única escrita, forçada pela FK e auditada |
| Nada de tarefas cruza organizações | `BusinessTablesIsolationIntegrationTest`: invisíveis, inalcançáveis por `UPDATE`, colunas protegidas e `DELETE` `42501`, FK `23503` para projeto, criador e responsável de outra organização |
| Policy RLS sem custo escondido | `Index Only Scan` com a policy no `Index Cond` (0,41 ms por página) |
| Identificador na rota errada não revela nada | Suíte `ACC-05`: tarefa de outra organização ou de outro projeto `404 task.not_found`; rotas de outra organização `404 tenant.not_found` |
| Banco restaurado íntegro | `VAL-03`: tarefas idênticas, isolamento, versão e proibição de exclusão, e o invariante do VIEWER conferidos no banco restaurado |

## 11. Fora do que foi entregue

O módulo de tarefas previsto no checklist (`TSK-01` a `TSK-04`) está completo. Continuam fora, por
decisão: notificação de prazo (`GOV-13`) e escrita de tarefas pela API de integração (`GOV-34`). A
leitura pela integração foi entregue no `API-07` ([API de integração](INTEGRATION_API.md)), e o
histórico de uma tarefa é consultado na trilha de auditoria, filtrada pelo recurso (`AUD-03`,
[auditoria](AUDIT.md), seção 5).
