# Matriz de controle de acesso — Nexus SaaS

> **Summary (EN):** Role-based access control matrix for the five organization roles
> (OWNER, ADMIN, MANAGER, MEMBER, VIEWER), including resource-level scoping (project assignment,
> task assignee), the rules for granting and changing roles, and the invariants that must never be
> violated. Everything not explicitly allowed is denied. **The scope of each role was decided by
> the project owner on 2026-12-20 (`GOV-16`) and refined on 2026-12-22 (`GOV-25`: member listing,
> plan reading, several OWNERs, MEMBER task creation and ADMIN payments). Q6 and Q7 were decided on
> 2026-12-24 (`GOV-05`), and Q7 was completed on 2026-12-26 (`GOV-34`: read-only integration API).**

Status: **alcance dos papéis decidido em 2026-12-20 (`GOV-16`) e refinado em 2026-12-22
(`GOV-25`, decisões A a E sobre Q2 a Q5 e a leitura de plano); Q6 e Q7 decididas em 2026-12-24
(`GOV-05`), a Q7 completada em 2026-12-26 (`GOV-34`).** A matriz está implementada no `ACC-01` com
as decisões do `GOV-25`
([autorização por papel](../architecture/AUTHORIZATION.md), com a tabela exatamente como está no
código). Invariantes (seção 5) e escopo por recurso são verificados pelos casos de uso de cada
capacidade; uma permissão na matriz não significa que a funcionalidade exista. A matriz é a única
fonte para a implementação centralizada (`FR-ACC-01` no [PRD](PRD.md)) e para os testes de
autorização.

Decisão arquitetural relacionada: [ADR-005](../adr/ADR-005-contextual-rbac.md).

**Conciliação com o Blueprint v3.1 (2026-12-20).** A matriz P0 do blueprint é: OWNER — plano,
gestão de membros e todos os projetos; ADMIN — convites, membros não-owner, projetos e
auditoria; MANAGER — cria/gerencia projetos e tarefas; MEMBER — lê projetos atribuídos e atualiza
tarefas atribuídas; VIEWER — leitura dos projetos permitidos; nunca remover o último OWNER;
ações não listadas são negadas; operador sem acesso implícito.

**Decisão `GOV-16` (responsável pelo projeto, 2026-12-20).** Sempre deny-by-default:

| Papel | Alcance decidido |
|---|---|
| OWNER | Gestão da organização, de membros e de projetos; assinatura; pagamentos; consulta de auditoria |
| ADMIN | Convites; gestão de membros não-owner; gestão dos projetos da organização; consulta de auditoria. **Sem** contratação de plano, **sem** operações financeiras, **sem** promoção a OWNER |
| MANAGER | Cria projetos; administra os projetos que gerencia e as tarefas desses projetos. **Sem** administração global da organização, **sem** operações financeiras |
| MEMBER | Lê os projetos atribuídos; atualiza as tarefas atribuídas. Sem gestão administrativa |
| VIEWER | Lê os projetos autorizados. Nenhuma mutação de negócio |

Efeito sobre a proposta anterior: o ADMIN passa a seguir o blueprint ao pé da letra — atua sobre
qualquer membro que não seja OWNER, inclusive outro ADMIN (N1, N2, Q8); o MANAGER mantém a leitura
restritiva — só os projetos que gerencia, isto é, aqueles a que está atribuído (N4, Q1), o que é
mais restritivo que o texto literal do blueprint ("cria/gerencia projetos e tarefas") e fica
registrado como decisão do responsável. As permissões que o blueprint não lista (listar membros,
ler plano e consumo) e as questões Q2 a Q5 foram **decididas em 2026-12-22 (`GOV-25`)**; Q6 e Q7,
em 2026-12-24 (`GOV-05`; seção 6). Detalhe no ADR-005.

## 1. Princípios

1. **Deny-by-default.** Ação não listada como permitida é negada.
2. **O backend decide.** A interface apenas oculta o que o backend negaria.
3. **Papel + contexto.** O papel na organização define o teto; a atribuição ao projeto e a
   responsabilidade pela tarefa restringem o alcance de MANAGER, MEMBER e VIEWER.
4. **Membership ativa consultada a cada operação relevante.** Revogação vale na requisição
   seguinte, mesmo com sessão ainda válida.
5. **Sem membership ativa, o recurso não existe.** A resposta é `404`, não `403`.
6. **Dentro da organização, falta de permissão é `403`;** recurso de projeto não visível ao
   usuário é `404`.

## 2. Papéis

| Papel | Resumo | Alcance |
|---|---|---|
| OWNER | Dono da organização | Tudo na organização: configurações, membros, projetos, assinatura, pagamentos e auditoria |
| ADMIN | Operação administrativa | Membros não-owner (inclui outros ADMIN), convites, todos os projetos, auditoria; sem contratação de plano, sem operações financeiras, sem promoção a OWNER |
| MANAGER | Gestão de projetos | Cria projetos; gerencia os projetos em que está atribuído e as tarefas desses projetos; sem administração da organização, sem operações financeiras |
| MEMBER | Execução | Lê projetos em que está atribuído; atualiza tarefas atribuídas a si; sem gestão administrativa |
| VIEWER | Acompanhamento | Lê projetos em que está atribuído; nenhuma mutação de negócio |

## 3. Matriz papel × ação

Legenda: ✅ permitido · ❌ negado · 🔸 permitido com restrição (ver nota).

A matriz vale para organização `ACTIVE`. Com a organização `SUSPENDED`, toda célula é negada,
para qualquer papel, na resolução do contexto de tenant (invariante I9).

### 3.1 Organização, plano e pagamentos

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Ler os dados básicos da organização (identificador, nome, slug, status: a mesma projeção da listagem de organizações da pessoa, UC-ORG-02; acrescentada no `ORG-03`, aprovada em 2026-12-23) | ✅ | ✅ | ✅ | ✅ | ✅ |
| Atualizar configurações da organização | ✅ | ❌ | ❌ | ❌ | ❌ |
| Ler plano vigente, limite e consumo (informação operacional, sem dado financeiro; `GOV-25` B) | ✅ | ✅ | ✅ | ✅ | ✅ |
| Contratar PRO / criar pagamento | ✅ | ❌ | ❌ | ❌ | ❌ |
| Consultar pagamento / histórico de pagamentos (`GOV-25` E) | ✅ | ❌ | ❌ | ❌ | ❌ |
| Ler auditoria (sem os eventos de pagamento, que são gravados e não aparecem para nenhum papel) | ✅ | ✅ | ❌ | ❌ | ❌ |

### 3.2 Membros e convites

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Listar membros com papel e status (`GOV-25` A) | ✅ | ✅ | ✅ | ❌ | ❌ |
| Listar colaboradores: identificador público e nome de exibição, sem e-mail, emissor, sujeito ou dado administrativo (`GOV-25` A) | ✅ | ✅ | ✅ | ✅ | ❌ |
| Listar convites: endereço, papel, estado, validade e quem convidou, nunca o token (`GOV-29`) | ✅ | ✅ | ❌ | ❌ | ❌ |
| Criar convite | ✅ qualquer papel, inclusive OWNER (`GOV-25` C) | 🔸 N1 | ❌ | ❌ | ❌ |
| Revogar convite | ✅ qualquer convite | 🔸 N1 | ❌ | ❌ | ❌ |
| Alterar papel de membro | 🔸 N3 | 🔸 N2 | ❌ | ❌ | ❌ |
| Remover membro | 🔸 N3 | 🔸 N2 | ❌ | ❌ | ❌ |

- **N1** — ADMIN cria e revoga convites de qualquer papel, exceto OWNER (ADMIN, MANAGER, MEMBER
  ou VIEWER). Na lista, vê também os convites de OWNER, sem poder revogá-los (`GOV-29`).
- **N2** — ADMIN atua sobre qualquer alvo cujo papel atual não seja OWNER — inclusive outro
  ADMIN — e pode atribuir ADMIN, MANAGER, MEMBER ou VIEWER. ADMIN nunca atua sobre um OWNER e
  nunca concede OWNER (`GOV-16`).
- **N3** — OWNER atua sobre qualquer membro e qualquer papel, desde que a operação não deixe a
  organização com zero OWNERs.

### 3.3 Projetos

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Criar projeto | ✅ | ✅ | ✅ | ❌ | ❌ |
| Listar / ler projetos | ✅ todos | ✅ todos | 🔸 N4 | 🔸 N4 | 🔸 N4 |
| Atualizar projeto | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Arquivar projeto | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atribuir / remover membros do projeto | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Ler histórico do projeto (**ainda não implementado**, `PRJ-06`) | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |

- **N4** — Somente projetos em que o usuário está atribuído. Quem cria um projeto, qualquer que seja
  o papel, é atribuído automaticamente a ele.
- **Histórico do projeto** — a permissão está na matriz do código, mas nenhuma rota a usa: a leitura
  (`FR-PRJ-09`) ainda não foi implementada e está registrada como microtarefa `PRJ-06` no
  [checklist](../PROJECT_CHECKLIST.md).

### 3.4 Tarefas

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Listar / ler tarefas | ✅ | ✅ | 🔸 N4 | 🔸 N4 | 🔸 N4 |
| Criar tarefa | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atualizar tarefa (qualquer campo) | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atribuir / reatribuir responsável | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atualizar tarefa atribuída a si | ✅ | ✅ | 🔸 N4 | 🔸 N5 | ❌ |
| Ser responsável por tarefa | 🔸 N6 | 🔸 N6 | 🔸 N6 | 🔸 N6 | ❌ |

- **N5** — MEMBER altera somente tarefas das quais é o responsável, e apenas o estado. **Decidido em
  2026-12-25 (`GOV-05`):** o progresso é o próprio estado; MEMBER não edita título, descrição,
  prazo nem responsável, não reatribui e não move a tarefa de projeto. Antes da decisão, o texto
  admitia também "campos de descrição/progresso".
- **N6** — Responsável por tarefa precisa participar do projeto, qualquer que seja o papel, e o
  papel precisa poder ter tarefas: VIEWER nunca é responsável. **Decidido em 2026-12-25
  (`TSK-03`):** VIEWER não recebe novas atribuições; quem é rebaixado a VIEWER perde, na mesma
  transação e com auditoria, as tarefas `TODO`, `IN_PROGRESS` e `BLOCKED` de projetos ativos; as
  `DONE` e `CANCELED` guardam o histórico; reabrir uma tarefa revalida o responsável; uma promoção
  posterior não restaura atribuições; tarefas de projetos arquivados não mudam. Permissão
  `TASK_HOLD_ASSIGNMENT`, perguntada sobre o papel do responsável, não de quem chama.

### 3.5 API de integração (service principal)

O service principal não possui papel de organização. O acesso é a interseção de:

1. vínculo explícito do service principal com o tenant;
2. scopes concedidos ao client;
3. operações expostas em `/api/v1`.

No P0 a API é **somente leitura** (`GOV-34`, 2026-12-26; `FR-IAM-08`, `FR-IAM-09`): `projects:read`
lista e lê projetos, `tasks:read` lista e lê tarefas, em toda a organização vinculada. Qualquer outra
rota ou método é negado; membros, convites, plano, pagamentos e auditoria não estão nela. Escrita
exige nova decisão. Rotas, controles e provas: [API de integração](../architecture/INTEGRATION_API.md).

## 4. Regras de concessão de papéis

| Quem concede | Pode conceder (convite ou alteração) | Pode atuar sobre alvos com papel |
|---|---|---|
| OWNER | OWNER, ADMIN, MANAGER, MEMBER, VIEWER | Qualquer |
| ADMIN | ADMIN, MANAGER, MEMBER, VIEWER (nunca OWNER) | ADMIN, MANAGER, MEMBER, VIEWER (nunca OWNER) |
| MANAGER, MEMBER, VIEWER | Nenhum | Nenhum |

Ninguém altera o próprio papel para um nível superior. Um OWNER pode rebaixar a si mesmo ou sair
da organização somente se restar outro OWNER.

## 5. Invariantes

| # | Invariante | Proteção prevista | Requisito |
|---|---|---|---|
| I1 | A organização sempre tem ao menos um OWNER | Verificação transacional com lock sobre as memberships OWNER da organização; teste de concorrência | FR-ACC-10 |
| I2 | Ninguém concede papel acima do que a matriz lhe permite | Verificação central antes de qualquer alteração; testes de todas as combinações | FR-ACC-11 |
| I3 | ADMIN nunca atua sobre OWNER e nunca concede OWNER | Verificação do papel atual do alvo e do papel desejado, não apenas de um deles | FR-ACC-08 |
| I4 | Convite expirado, revogado ou já usado não gera membership | Estado e validade verificados na mesma transação do aceite; unicidade no banco | FR-ACC-05, FR-ACC-06 |
| I5 | Convite só é aceito pelo destinatário pretendido e só gera membership no tenant do convite | Comparação da identidade autenticada com o destinatário; tenant obtido do convite, nunca da requisição | FR-ACC-05 |
| I6 | Membership revogada perde acesso na requisição seguinte | Membership ativa consultada no PostgreSQL a cada operação; cache nunca é autoridade | FR-ISO-08 |
| I7 | Responsável por tarefa e membro de projeto têm membership ativa na mesma organização; responsável por tarefa aberta de projeto ativo nunca é VIEWER (N6) | Chaves estrangeiras compostas por tenant (participação), validação no caso de uso com a associação travada (papel) e desatribuição no rebaixamento | FR-PRJ-06, FR-TSK-03 |
| I8 | Somente OWNER inicia contratação e vê pagamentos | Verificação central; teste por papel | FR-PAY-01, FR-PAY-11 |
| I9 | Organização suspensa não aceita operações de negócio — leituras e mutações — de nenhum papel; os dados são preservados | Status verificado na resolução do contexto de tenant; `403` com `code` específico (`GOV-15`) | FR-ORG-05 |
| I10 | Operador da plataforma não tem acesso implícito a dados de tenant | Não existe papel de plataforma; acesso só por membership; teste de que nenhuma rota ignora a resolução de contexto | FR-ISO-01 |

## 6. Pontos que exigem decisão

Todas foram decididas: Q1 e Q8 em **2026-12-20 (`GOV-16`)**, Q2 a Q5 em **2026-12-22 (`GOV-25`)**, Q6
e Q7 em **2026-12-24 (`GOV-05`)**, a Q7 completada em **2026-12-26 (`GOV-34`)**. Ficam na tabela como
registro da decisão e da alternativa descartada.

| # | Questão | Proposta adotada neste documento | Alternativa |
|---|---|---|---|
| Q1 | MANAGER vê e gerencia todos os projetos ou só os atribuídos? (`GOV-16`) | **Decidido:** só os que gerencia — os projetos a que está atribuído; quem cria é atribuído automaticamente (N4) | Descartada: todos os projetos e tarefas (leitura literal do Blueprint v3.1) |
| Q2 | Quem lista membros? (`GOV-25` A) | **Decidido:** OWNER, ADMIN e MANAGER listam com papel e status; MEMBER só na visão de colaboração (identificador público e nome de exibição); VIEWER não lista. Listar não concede administrar | Descartada: VIEWER com leitura da lista |
| Q3 | MEMBER pode criar tarefas nos projetos em que está? (`GOV-25` D) | **Decidido:** não; atualiza o progresso das próprias tarefas, nos projetos a que está atribuído | Descartada: criar tarefas atribuídas a si |
| Q4 | Pode existir mais de um OWNER? (`GOV-25` C) | **Decidido:** sim; só um OWNER convida ou promove a OWNER; ADMIN nunca. A organização nunca fica sem OWNER ativo, inclusive sob concorrência (I1, `ACC-02`); o primeiro OWNER nasce no provisionamento | Descartada: OWNER único com transferência de propriedade |
| Q5 | ADMIN pode ler o histórico de pagamentos? (`GOV-25` E) | **Decidido:** não; tudo o que é financeiro é do OWNER | Descartada: somente leitura |
| Q6 | Quando um membro é removido, o que ocorre com suas atribuições? (`GOV-05`) | **Decidido:** ao sair de um projeto, as tarefas dele ficam sem responsável na mesma transação, com auditoria e histórico preservado. Ao sair da organização vale o mesmo em todos os projetos, e as atribuições de projeto são removidas (`PRJ-05`, `TSK-01`; [participantes](../architecture/PROJECT_PARTICIPANTS.md)) | Descartada: bloquear a remoção enquanto houver tarefas abertas |
| Q7 | Scopes da API de integração (`GOV-05`, `GOV-34`) | **Decidido:** só leitura, `projects:read` e `tasks:read` (seção 3.5); novos scopes adiados, sempre negados por padrão | Fora do P0: escrita de projetos e tarefas, que exige nova decisão |
| Q8 | ADMIN atua sobre outro ADMIN? (`GOV-16`) | **Decidido:** sim — o ADMIN gerencia qualquer membro não-owner, como diz o Blueprint v3.1; nunca atua sobre OWNER nem concede OWNER (N1, N2) | Descartada: ADMIN restrito a MANAGER, MEMBER e VIEWER |

## 7. Cobertura de testes exigida

- Uma verificação por célula da matriz (papel × ação), positiva ou negativa.
- Testes de escalada: ADMIN tentando conceder OWNER; ADMIN atuando sobre OWNER; qualquer papel
  tentando elevar o próprio papel; MEMBER alterando tarefa alheia ou reatribuindo; VIEWER recebendo
  tarefa por atribuição ou por reabertura (N6).
- Casos positivos do ADMIN, para fixar o limite exato: ADMIN convida e promove a ADMIN; ADMIN
  altera o papel de outro ADMIN e o remove.
- Organização `SUSPENDED`: leitura e mutação de cada papel recebem `403` com o `code` específico.
- Testes de acesso horizontal (IDOR/BOLA): recurso de outro tenant e de projeto não atribuído.
- Testes de concorrência: remoção simultânea dos dois últimos OWNERs; aceite simultâneo de convite.
- Teste de revogação: sessão válida de membro removido recebendo `404`.
