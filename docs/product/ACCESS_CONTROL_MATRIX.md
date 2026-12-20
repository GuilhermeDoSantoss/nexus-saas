# Matriz de controle de acesso — Nexus SaaS

> **Summary (EN):** Proposed role-based access control matrix for the five organization roles
> (OWNER, ADMIN, MANAGER, MEMBER, VIEWER), including resource-level scoping (project assignment,
> task assignee), the rules for granting and changing roles, and the invariants that must never be
> violated. Everything not explicitly allowed is denied. **This matrix is a proposal pending
> approval.**

Status: **proposta pendente de aprovação.** Nenhuma regra abaixo está implementada. Depois de
aprovada, a matriz passa a ser a única fonte para a implementação centralizada
(`FR-ACC-01` no [PRD](PRD.md)) e para os testes de autorização.

Decisão arquitetural relacionada: [ADR-005](../adr/ADR-005-contextual-rbac.md).

**Conciliação com o Blueprint v3.1 (2026-12-20).** A matriz P0 do blueprint é: OWNER — plano,
gestão de membros e todos os projetos; ADMIN — convites, membros não-owner, projetos e
auditoria; MANAGER — cria/gerencia projetos e tarefas; MEMBER — lê projetos atribuídos e atualiza
tarefas atribuídas; VIEWER — leitura dos projetos permitidos; nunca remover o último OWNER;
ações não listadas são negadas; operador sem acesso implícito. Esta proposta é **mais restritiva
que o blueprint em dois pontos** — ADMIN não atua sobre outro ADMIN (N2) e MANAGER gerencia
apenas projetos atribuídos (N4) — e acrescenta permissões de leitura que o blueprint não lista
(listar membros, ler plano e consumo). Os dois primeiros dependem da decisão `GOV-16`; os demais
são extensões pendentes de aprovação (`GOV-05`). Detalhe no ADR-005.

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
| OWNER | Dono da organização | Tudo na organização, incluindo plano e pagamentos |
| ADMIN | Operação administrativa | Membros não-owner/não-admin, convites, todos os projetos, auditoria |
| MANAGER | Gestão de projetos | Cria projetos; gerencia projetos e tarefas em que está atribuído |
| MEMBER | Execução | Lê projetos em que está atribuído; atualiza tarefas atribuídas a si |
| VIEWER | Acompanhamento | Lê projetos em que está atribuído |

## 3. Matriz papel × ação

Legenda: ✅ permitido · ❌ negado · 🔸 permitido com restrição (ver nota).

### 3.1 Organização, plano e pagamentos

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Atualizar configurações da organização | ✅ | ❌ | ❌ | ❌ | ❌ |
| Ler plano vigente, limite e consumo | ✅ | ✅ | ✅ | ✅ | ✅ |
| Contratar PRO / criar pagamento | ✅ | ❌ | ❌ | ❌ | ❌ |
| Consultar pagamento / histórico de pagamentos | ✅ | ❌ | ❌ | ❌ | ❌ |
| Ler auditoria | ✅ | ✅ | ❌ | ❌ | ❌ |

### 3.2 Membros e convites

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Listar membros | ✅ | ✅ | ✅ | ✅ | ❌ |
| Criar convite | ✅ qualquer papel | 🔸 N1 | ❌ | ❌ | ❌ |
| Revogar convite | ✅ qualquer convite | 🔸 N1 | ❌ | ❌ | ❌ |
| Alterar papel de membro | 🔸 N3 | 🔸 N2 | ❌ | ❌ | ❌ |
| Remover membro | 🔸 N3 | 🔸 N2 | ❌ | ❌ | ❌ |

- **N1** — ADMIN só cria e revoga convites cujo papel seja MANAGER, MEMBER ou VIEWER.
- **N2** — ADMIN só atua sobre alvos cujo papel atual seja MANAGER, MEMBER ou VIEWER, e só pode
  atribuir MANAGER, MEMBER ou VIEWER. ADMIN não atua sobre OWNER nem sobre outro ADMIN.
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
| Ler histórico do projeto | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |

- **N4** — Somente projetos em que o usuário está atribuído. O MANAGER que cria um projeto é
  atribuído automaticamente a ele.

### 3.4 Tarefas

| Ação | OWNER | ADMIN | MANAGER | MEMBER | VIEWER |
|---|:-:|:-:|:-:|:-:|:-:|
| Listar / ler tarefas | ✅ | ✅ | 🔸 N4 | 🔸 N4 | 🔸 N4 |
| Criar tarefa | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atualizar tarefa (qualquer campo) | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atribuir / reatribuir responsável | ✅ | ✅ | 🔸 N4 | ❌ | ❌ |
| Atualizar tarefa atribuída a si | ✅ | ✅ | 🔸 N4 | 🔸 N5 | ❌ |

- **N5** — MEMBER altera somente tarefas das quais é o responsável, e apenas o estado e os campos
  de descrição/progresso. Não reatribui, não altera título nem move a tarefa de projeto.

### 3.5 API de integração (service principal)

O service principal não possui papel de organização. O acesso é a interseção de:

1. vínculo explícito do service principal com o tenant;
2. scopes concedidos ao client;
3. operações expostas em `/api/v1`.

O conjunto de scopes e seu mapeamento para as ações acima **ainda não está definido** e deve ser
decidido antes da primeira integração (`FR-IAM-08`, `FR-IAM-09`). Proposta inicial: scopes de
leitura e escrita por recurso (`projects:read`, `projects:write`, `tasks:read`, `tasks:write`),
sem acesso a membros, plano, pagamentos ou auditoria.

## 4. Regras de concessão de papéis

| Quem concede | Pode conceder (convite ou alteração) | Pode atuar sobre alvos com papel |
|---|---|---|
| OWNER | OWNER, ADMIN, MANAGER, MEMBER, VIEWER | Qualquer |
| ADMIN | MANAGER, MEMBER, VIEWER | MANAGER, MEMBER, VIEWER |
| MANAGER, MEMBER, VIEWER | Nenhum | Nenhum |

Ninguém altera o próprio papel para um nível superior. Um OWNER pode rebaixar a si mesmo ou sair
da organização somente se restar outro OWNER.

## 5. Invariantes

| # | Invariante | Proteção prevista | Requisito |
|---|---|---|---|
| I1 | A organização sempre tem ao menos um OWNER | Verificação transacional com lock sobre as memberships OWNER da organização; teste de concorrência | FR-ACC-10 |
| I2 | Ninguém concede papel acima do que a matriz lhe permite | Verificação central antes de qualquer alteração; testes de todas as combinações | FR-ACC-11 |
| I3 | ADMIN nunca atua sobre OWNER ou ADMIN | Verificação do papel atual do alvo, não apenas do papel desejado | FR-ACC-08 |
| I4 | Convite expirado, revogado ou já usado não gera membership | Estado e validade verificados na mesma transação do aceite; unicidade no banco | FR-ACC-05, FR-ACC-06 |
| I5 | Convite só é aceito pelo destinatário pretendido e só gera membership no tenant do convite | Comparação da identidade autenticada com o destinatário; tenant obtido do convite, nunca da requisição | FR-ACC-05 |
| I6 | Membership revogada perde acesso na requisição seguinte | Membership ativa consultada no PostgreSQL a cada operação; cache nunca é autoridade | FR-ISO-08 |
| I7 | Responsável por tarefa e membro de projeto têm membership ativa na mesma organização | Chaves estrangeiras compostas por tenant e validação no caso de uso | FR-PRJ-06, FR-TSK-03 |
| I8 | Somente OWNER inicia contratação e vê pagamentos | Verificação central; teste por papel | FR-PAY-01, FR-PAY-11 |
| I9 | Organização suspensa não aceita mutações | Status verificado na resolução do contexto de tenant | FR-ORG-05 |
| I10 | Operador da plataforma não tem acesso implícito a dados de tenant | Não existe papel de plataforma; acesso só por membership; teste de que nenhuma rota ignora a resolução de contexto | FR-ISO-01 |

## 6. Pontos que exigem decisão

| # | Questão | Proposta adotada neste documento | Alternativa |
|---|---|---|---|
| Q1 | MANAGER vê e gerencia todos os projetos ou só os atribuídos? (`GOV-16`) | Só os atribuídos (leitura do briefing; mais restritiva) | Todos os projetos e tarefas (leitura literal do Blueprint v3.1) |
| Q2 | VIEWER pode listar membros da organização? | Não | Sim, somente leitura |
| Q3 | MEMBER pode criar tarefas nos projetos em que está? | Não | Sim, atribuídas a si |
| Q4 | Pode existir mais de um OWNER? | Sim; OWNER pode convidar/promover outro OWNER | OWNER único com transferência de propriedade |
| Q5 | ADMIN pode ler o histórico de pagamentos? | Não | Somente leitura |
| Q6 | Quando um membro é removido da organização, o que ocorre com suas atribuições? | Atribuições de projeto são removidas; tarefas ficam sem responsável e o fato é auditado | Bloquear a remoção enquanto houver tarefas abertas |
| Q7 | Scopes da API de integração | Leitura/escrita de projetos e tarefas | Conjunto mais amplo, definido por caso de integração |
| Q8 | ADMIN atua sobre outro ADMIN? (`GOV-16`) | Não (N2) | Sim: o Blueprint v3.1 diz "membros não-owner" |

## 7. Cobertura de testes exigida

- Uma verificação por célula da matriz (papel × ação), positiva ou negativa.
- Testes de escalada: ADMIN tentando conceder ADMIN/OWNER; ADMIN atuando sobre OWNER/ADMIN;
  MEMBER alterando tarefa alheia ou reatribuindo.
- Testes de acesso horizontal (IDOR/BOLA): recurso de outro tenant e de projeto não atribuído.
- Testes de concorrência: remoção simultânea dos dois últimos OWNERs; aceite simultâneo de convite.
- Teste de revogação: sessão válida de membro removido recebendo `404`.
