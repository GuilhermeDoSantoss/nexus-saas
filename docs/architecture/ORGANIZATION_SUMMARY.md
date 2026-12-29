# Resumo da organização (`WEB-05`, `GOV-41`)

> **English summary.** `GET /app/api/v1/organizations/{tenantId}/summary?today=YYYY-MM-DD` gives the
> dashboard its numbers: projects by status, the tasks of the active projects by status, how many of
> the open ones are overdue, and how many active members the organization has. The database counts
> them in two statements inside one read-only tenant transaction; no project or task is loaded. Every
> role may ask, each one over what it may read: OWNER and ADMIN over the whole organization, MANAGER,
> MEMBER and VIEWER over the projects they take part in, and the answer names the scope. The day is
> part of the question, because a due date has no time zone and only the reader knows what day it is.
> A new index was measured and not created.

**Estado:** integrado na `main` em 2026-12-28 (`WEB-05`, PR 105, merge `44292ab`); aceite formal ainda
não registrado.

## 1. O que o cliente ganha

Quem abre a organização vê de imediato onde o trabalho está: o que falta, o que parou, o que passou
do prazo. Cada pessoa vê os números do que pode abrir, sem que o total revele a existência de um
projeto do qual ela não participa.

## 2. Por que uma rota nova

Os contratos que existiam entregam páginas de projetos e páginas de tarefas de um projeto. Para obter
um total, a tela teria de percorrer todas as páginas de todos os projetos: uma requisição por página
por projeto, números de instantes diferentes e um custo que cresce com a organização. O responsável
aprovou uma rota agregada (`GOV-41`) com as condições que este documento comprova: respeitar tenant e
permissões, não repetir consulta por projeto (N+1), não carregar páginas para contar e não revelar
projeto que a pessoa não pode ver.

O consumo do plano (`GET …/usage`, `ENT-05`) e as atividades recentes (`GET …/audit`, `AUD-03`) não
entram no resumo: já têm rota, permissão e testes próprios, e o dashboard os lê de lá.

## 3. Contrato

| Campo | Significado |
|---|---|
| `today` (parâmetro, obrigatório) | O dia de quem lê, `AAAA-MM-DD`. Ausente ou fora do formato: `400 request.invalid_parameter`, apontando o campo |
| `scope` | `ORGANIZATION`: todos os projetos. `ASSIGNED`: só os projetos de que a pessoa participa |
| `projects.active`, `projects.archived` | Projetos do recorte, por estado |
| `tasks.todo`, `inProgress`, `blocked`, `done`, `canceled` | Tarefas dos projetos **ativos** do recorte, por estado |
| `tasks.overdue` | Tarefas abertas (`TODO`, `IN_PROGRESS`, `BLOCKED`) com prazo anterior a `today`. É parte das abertas, não uma soma a elas |
| `activeMembers` | Membros ativos da organização; `null` para quem não pode ver os colaboradores |

As demais respostas são as de toda rota de organização: `401` sem sessão, `404 tenant.not_found` sem
membership ativa (também quando `today` está errado: a membership é conferida primeiro),
`403 tenant.suspended`. A resposta nunca é guardada em cache (`no-store`). A rota existe só na API do
navegador; a API de integração não muda.

## 4. Quem vê o quê

| Papel | Projetos e tarefas | Membros |
|---|---|---|
| OWNER, ADMIN | Todos da organização | Sim |
| MANAGER, MEMBER | Só os projetos de que participa | Sim |
| VIEWER | Só os projetos de que participa | `null` |

- O recorte dos projetos é o mesmo da lista (`PRJ-02`): a decisão vem da matriz de permissões
  (`PROJECT_READ`) e o predicado SQL é literalmente o mesmo texto (`ReadableProjects`), para que um
  número nunca conte um projeto que a lista esconderia.
- `TASK_READ` é conferida à parte. Hoje quem lê o projeto lê as tarefas dele; se a matriz um dia
  separar as duas, o resumo passa a ser recusado, em vez de contar tarefas que a pessoa não pode ver.
- O número de membros segue a visão de colaboração (`MEMBER_LIST_COLLABORATORS`). A decisão e a
  contagem são do módulo `organizations` (`CountCollaboratorsUseCase`); `projects` pede o número e
  não lê a tabela de memberships.
- A rota fala da organização, mas pertence ao módulo `projects`, dono de projetos e tarefas. Em
  `organizations` ela criaria uma dependência circular, porque `projects` já depende dele.

## 5. Decisões

| Decisão | Motivo |
|---|---|
| `today` vem de quem pergunta, e é obrigatório | O prazo é um dia sem hora nem fuso (`GOV-13`). Perto da meia-noite, o dia do servidor não é o da pessoa, e a tela de tarefas já marca "atrasada" pelo dia dela: um padrão do servidor faria o total e a lista discordarem. O valor só move o limite de uma contagem sobre tarefas que a pessoa já pode ler, então um dia falso não revela nada |
| Só tarefas de projetos ativos | O projeto arquivado é somente leitura (`FR-PRJ-07`). Uma tarefa atrasada nele nunca poderia ser resolvida e ficaria para sempre no aviso |
| Arquivados e canceladas também são contados | Sem eles, a tela não distingue uma organização que nunca teve projeto de outra que encerrou os seus, e a orientação de primeiro acesso apareceria para quem já usa o produto |
| `null`, e não zero, para quem não vê os membros | Zero seria uma afirmação falsa |
| Uma instrução para projetos e tarefas | Uma instrução é um único instante do banco: um projeto arquivado naquele momento ou entra com as tarefas ou não entra. O número de membros vem de outra instrução, na mesma transação de leitura, e pode ser de um instante depois; nada na tela combina os dois |
| "Pendentes" não é um campo | É a soma das três situações abertas (`TODO`, `IN_PROGRESS`, `BLOCKED`), que a tela mostra com as parcelas |

## 6. Custo medido

Laboratório local, PostgreSQL 17.12 do Compose, role de runtime com RLS, 120 organizações, cerca de
1.053.500 tarefas na tabela, cache quente, três execuções de cada caso. Números de laboratório, não de
produção.

| Caso | Tarefas contadas | Tempo de execução | Blocos lidos |
|---|---|---|---|
| Organização grande (500 projetos, 50 ativos), todos os projetos | 25.000 | 16,6 a 17,6 ms | 24.425 |
| Organização grande, só os projetos da pessoa (12, 1 ativo) | 500 | 0,5 a 0,6 ms | 529 |
| Organização pequena (10 projetos, 5 ativos), todos os projetos | 4.000 | 3,1 a 4,1 ms | 3.966 |
| Organização pequena, só o projeto da pessoa | 800 | 0,9 a 1,7 ms | 799 |

**Índices avaliados e não criados.**

| Candidato | Resultado |
|---|---|
| `tasks (tenant_id, status)`, que o modelo relacional propunha | Não foi usado em três dos quatro casos; no quarto, 27 a 29 ms contra 31 a 37 ms (medido com 220.500 tarefas) |
| `tasks (tenant_id, project_id, status, due_date)` | Usado: 8,5 ms contra 17 ms no maior caso, sem diferença que alguém perceba nos demais. Custa mais um índice em toda criação e mudança de tarefa |

Os índices que já existem (`tasks_listing`, `projects_listing`, `project_members_by_identity`) bastam.
Rever se uma organização real passar de algumas dezenas de milhares de tarefas em projetos ativos. O
teste `RuntimeQueryPlansIntegrationTest` limita as linhas examinadas às da própria organização, nos dois
alcances: a organização inteira e só os projetos de quem lê.

## 7. Provas

| O que | Onde |
|---|---|
| Recorte por papel, uma transação de leitura, recusa se a matriz separar as permissões | `DefaultGetOrganizationSummaryUseCaseTest` |
| Números por papel, outra organização nunca contada (inclusive para quem pertence às duas), limite do prazo, arquivamento, perda de participação, membros ativos, recusa fora da transação da organização | `OrganizationSummaryIntegrationTest`, com PostgreSQL real |
| Documento exato, `no-store`, `today` obrigatório e estrito, nada revelado a quem é de fora | `OrganizationSummaryHttpIntegrationTest` |
| Os 12 tipos de chamador | `AuthorizationBoundaryHttpIntegrationTest` ([evidência](../security/AUTHORIZATION_EVIDENCE.md)) |
| Organização suspensa recusada | `OrganizationSuspensionHttpIntegrationTest` |
| Resposta igual ao contrato publicado | `OpenApiResponseConformanceIntegrationTest`, `OpenApiContractIntegrationTest` |

## 8. Fora desta entrega

Histórico ou tendência dos números, tarefas "minhas" no resumo, filtros por período e a mesma leitura
na API de integração. Nenhum foi pedido.
