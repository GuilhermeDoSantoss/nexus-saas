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
> changing and assigning through the API come with `TSK-02` and `TSK-03`.

**Estado:** `TSK-01` (domínio e persistência) implementado em 2026-12-25, em revisão. `TSK-02` a
`TSK-04` planejados.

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
| `version`, `created_at`, `updated_at` | Do banco; o trigger `tasks_stamp_revision` move versão e data em toda alteração |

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

**Projetos arquivados.** Operações de negócio sobre as tarefas (criar, alterar, atribuir) serão
recusadas com `409` a partir do `TSK-02`/`TSK-03`. A desatribuição por saída da organização é a
única escrita permitida ali: ela preserva a integridade referencial e é auditada.

## 5. Ordem de locks (ADR-006, emenda de 2026-12-25)

```
usage → subscriptions → payments → projects → memberships → project_members → tasks → tenants
```

A saída de um membro trava a associação `FOR UPDATE` e só então escreve tarefas e participações;
a remoção de participante trava o projeto, depois as associações, depois escreve. Quem alterar
tarefas (`TSK-03`) seguirá `projects (FOR SHARE) → memberships (FOR SHARE) → tasks (FOR UPDATE)`.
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

## 8. Próximas entregas (planejadas)

| Microtarefa | Escopo |
|---|---|
| `TSK-02` | `POST` e `GET …/projects/{p}/tasks` (cursor, filtros, ordem determinística), `GET …/tasks/{t}` com `ETag`; matriz central; auditoria `task.created`; projeto arquivado `409` |
| `TSK-03` | `PATCH` com `If-Match` (campos por papel: MEMBER responsável só o estado), transições, atribuição e remoção do responsável, reconferência na transação, disputas |
| `TSK-04` | Arquivados, concorrência, rollback, autorização (`ACC-05`), isolamento (`ISO-04`, `ISO-05`) e laboratório de recuperação (`VAL-03`) |
