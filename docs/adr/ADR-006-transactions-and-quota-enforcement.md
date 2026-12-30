# ADR-006 — Transações, concorrência e quota atômica

- **Status:** Proposto
- **Data:** 2026-12-20
- **Capacidades afetadas:** Tenant Provisioning; Plans, Subscriptions & Quotas; Project e Task
  Management; Payment Processing
- **Prioridade:** P0

## Contexto

O produto tem invariantes que não toleram condição de corrida: a organização não pode ser
criada pela metade; o número de projetos ativos não pode ultrapassar o limite do plano mesmo com
requisições simultâneas; uma atualização não pode sobrescrever outra em silêncio; uma mesma
requisição repetida não pode produzir dois efeitos. Ao mesmo tempo, a camada de aplicação não
pode depender de Spring.

## Decisão

### 1. Fronteira transacional explícita por porta

Use cases recebem a porta `TenantTransactionRunner` (`shared.application`) e delimitam a
transação de forma explícita. A implementação (adapter) usa `TransactionTemplate`, define o
contexto do tenant como primeiro comando (ADR-002) e aplica `lock_timeout` e
`statement_timeout`. Não se usa `@Transactional` na aplicação nem no domínio.

**Emenda de 2026-12-26 (`R-17`), aceita pelo responsável na mesma data:** o `statement_timeout` (8 s,
medido) é padrão de sessão do pool de runtime, e não `set local` aplicado pelo executor. Assim vale
também para as instruções fora do executor (lookups, provisionamento, resolução de identidade), não
deixa resíduo em conexão reutilizada e não custa ida e volta extra. O `lock_timeout` (5 s) continua
local, nos adapters com contenção esperada, abaixo do `statement_timeout`. Valores e medição no
[STACK](../architecture/STACK.md), seção 7.8.

Isolamento padrão `READ COMMITTED`, com locks de linha explícitos onde há invariante.

### 2. Quota de projetos com lock pessimista

A linha de `usage` do tenant funciona como **mutex de quota**. Criação de projeto:

1. Autorizar (ADR-005).
2. `SELECT ... FROM usage WHERE tenant_id = ? FOR UPDATE`.
3. Determinar o plano vigente e o limite efetivo (assinatura válida no instante atual).
4. Rejeitar se `active_projects >= limite`.
5. Inserir o projeto.
6. Incrementar `active_projects`.
7. Registrar auditoria.
8. Confirmar.

Arquivar um projeto percorre o mesmo caminho e decrementa o contador. Ativar ou interromper uma
assinatura também adquire o lock de `usage` antes de alterar `subscriptions`. Vencer não altera a assinatura: o
plano muda por cálculo, e só a anotação de que o fim já está na auditoria é gravada, sem o lock (seção 3).

Constraint de apoio: `CHECK (active_projects >= 0)`. O limite não é uma constraint estática
porque depende do plano vigente no tempo.

### 3. Ordem global de aquisição de locks

```
usage → subscriptions → payments → projects → memberships → invitations → project_members → tasks → tenants → payment_notifications → payment_checks
```

**`payment_notifications`** (`PAY-05`, 2026-12-30) entrou logo antes de `payment_checks`: receber uma notificação anota a
cobrança e antecipa a consulta na mesma transação, e a rotina trava só a fila.

**Correção de registro em 2026-12-26** (revisão independente do backend). A ordem acima já era a
seguida pelo código, mas `invitations` não estava escrita: a criação e a revogação de convites
(`ACC-03`), o aceite (`ACC-04`) e a revogação de convites pendentes por perda de autoridade
(`GOV-33`) travam as memberships primeiro e só então as linhas de convite; o aceite trava por fim a
linha da organização (`tenants`). Nenhum fluxo trava convites antes de memberships, nem convites e
participações na ordem inversa. **Exceção registrada:** a remoção de um participante (`PRJ-05`) e a
saída da organização (`ACC-02`) escrevem `tasks` antes de `project_members`, porque
`tasks_assignee_fkey` recusa apagar uma participação para a qual uma tarefa ainda aponta. Não forma
ciclo: as duas já seguram a linha que serializa todo escritor dessas linhas (a membership do alvo
`FOR UPDATE`, e o projeto `FOR UPDATE` na remoção de participante), e nenhum outro fluxo trava
`tasks` e depois espera `project_members`.

**Emenda aprovada em 2026-12-25** (antes: `… → projects → project_members → tasks → memberships →
tenants`). `memberships` passou para antes de `project_members` e `tasks`. Motivo: a saída de um
membro (`ACC-02`) trava a associação `FOR UPDATE` e, na mesma transação, remove atribuições e
desatribui tarefas; quem atribui participantes (`PRJ-05`) e quem altera tarefas (`TSK`) trava as
associações antes de escrever. Com a ordem antiga, um escritor de tarefa que travasse a tarefa e
depois esperasse a associação formaria ciclo com a saída. A ordem relativa das demais operações não
mudou (`usage` antes de `projects`, `tenants` por último), e todos os fluxos existentes já seguiam a
nova ordem: criação (`usage` → `memberships`), arquivamento (`usage` → `projects` → `memberships`),
alteração de projeto (`projects` → `memberships`), participantes (`projects` → `memberships` →
`project_members`), administração de membros (`memberships` → `tenants`).

Todo use case que precise de mais de um lock os adquire nessa ordem. A tabela é mantida em
`.junie/guidelines_database.md` e revisada a cada lock novo. `tenants` entrou no fim em 2026-12-23
com a alteração de configurações da organização (`ORG-03`), que trava as memberships do chamador
(revalidação, `ACC-02`) e depois a linha da própria organização pelo `UPDATE` com versão. A criação
de projeto (`PRJ-01`, `ENT-02`, 2026-12-24) segue a ordem: trava `usage` com `FOR UPDATE` e depois a
membership de quem cria com `FOR SHARE`, para reconferir o papel; projeto e atribuição são linhas
novas. O `lock_timeout` de 5 s é aplicado localmente pela reserva de quota, como na administração de
membros; o `statement_timeout` veio depois, como padrão de sessão do pool de runtime (emenda da
seção 1) ([criação de projetos](../architecture/PROJECTS.md)). A alteração de projeto
(`PRJ-03`, 2026-12-25) trava a linha do projeto (`FOR UPDATE`, `lock_timeout` de 5 s) e depois a
membership de quem altera (`FOR SHARE`), `projects` antes de `memberships`, na ordem acima; todo
fluxo futuro que mude atribuições de projeto (`PRJ-05`) deve travar antes a linha do projeto
([consulta e alteração de projetos](../architecture/PROJECT_ACCESS.md)). O arquivamento (`PRJ-04`,
2026-12-25) trava `usage` antes do projeto mesmo sem saber ainda se devolverá uma vaga: travar o
contador depois do projeto inverteria a ordem desta seção. Trava `usage`, depois o projeto
(`FOR UPDATE`), depois a membership de quem arquiva (`FOR SHARE`), e devolve a vaga com o piso na
própria instrução; nenhum lock novo ([arquivamento de projetos](../architecture/PROJECT_ARCHIVING.md)).
A administração de participantes (`PRJ-05`, 2026-12-25) trava o projeto (`FOR UPDATE`) e depois as
associações de quem chama e do alvo juntas (`FOR SHARE`, em ordem de identidade), na ordem acima. A
saída de um membro da organização (`ACC-02`) apaga as atribuições dele segurando a associação
`FOR UPDATE`, sem travar projetos: é a única escrita em `project_members` depois de `memberships`, e
não forma ciclo porque todo outro escritor dessas linhas trava antes a associação do alvo
([participantes de projetos](../architecture/PROJECT_PARTICIPANTS.md)). A confirmação de um pagamento
(`PAY-04`, 2026-12-29) trava `usage` e depois o pagamento (`FOR UPDATE`), e insere o período em
`subscriptions`. A linha nova é escrita depois da trava do pagamento, fora da ordem acima, e não
forma ciclo: todo fluxo que decide pelo plano da organização trava antes `usage`, e quem trava uma linha de
`subscriptions` (a devolução e o registro do fim do período, abaixo) também a trava antes ou não trava mais nada
([pagamentos](../architecture/PAYMENTS.md), seção 3). A fila da reconciliação (`payment_checks`, `PAY-06`,
2026-12-29) vem por último: a linha nasce no mesmo comando que cria o pagamento, e depois disso só é
travada em transações próprias, que não tomam nenhum outro lock, ou por último, quando um operador informa qual é a
cobrança de um pagamento. A rotina que a encontra travada segue adiante (`SKIP LOCKED`) em vez de esperar. O tratamento
de pagamentos por um operador (`PAY-06`, 2026-12-29) segue a mesma ordem dentro das funções do banco: registrar uma
devolução ou contestação trava `usage`, o período e o pagamento; os outros atos travam só o pagamento. A linha do
operador em `platform_operators` é travada antes de tudo, e nenhum outro fluxo a trava junto com estas tabelas
([pagamentos](../architecture/PAYMENTS.md), seção 4.6). O registro do fim de um período PRO na auditoria (`PAY-06`,
2026-12-30) trava só a linha do período. A rotina não toma `usage` porque nada decide pelo plano, e não deve fazer a
criação de um projeto esperar. A compra faz o mesmo registro depois de gravar o pagamento, e portanto trava `subscriptions`
depois de `payments`, com a mesma justificativa da confirmação: `usage` já está com ela, e a rotina, a única que chega à
linha sem `usage`, não espera por mais nada enquanto a segura
([planos e limites](../architecture/ENTITLEMENTS.md), seção 3.3).

### 4. Concorrência otimista em projetos e tarefas

Coluna `version` inteira; resposta com `ETag`; mutação exige `If-Match`. A persistência executa
`UPDATE ... WHERE tenant_id = ? AND id = ? AND version = ?`. Zero linhas afetadas com o recurso
existente → `412 Precondition Failed`. `If-Match` ausente em mutação → `428 Precondition
Required` (**decidido em 2026-12-24**, `API-04`; formas aceitas e respostas em
[precondições](../api/CONDITIONAL_REQUESTS.md)). Na implementação, o `If-Match` segue a RFC 9110: uma
lista é verdadeira quando qualquer tag corresponde, a precondição é avaliada depois das verificações
normais do caso de uso, e a escrita fica presa à versão lida. Quando o corpo varia por chamador, a
tag nomeia também essa variação (`"3.owner"`).

**Carimbos de alteração lidos no momento da alteração (correção de 2026-12-26).** Os triggers que
gravam `updated_at` de tarefas e projetos, `archived_at` de projetos e `revoked_at` de memberships
usavam `now()`, o início da transação. Uma transação que começa, espera um lock na ordem acima e só
então altera uma linha criada por uma transação mais nova carimbava a alteração antes da criação, e
as constraints `*_updated_after_created` e `memberships_revoked_after_created` recusavam a alteração
inteira. O caso real: um membro que sai enquanto uma tarefa é criada para ele não conseguia sair, e a
tarefa ficava atribuída a quem saía. Os quatro triggers passaram a usar `clock_timestamp()`, lido
quando a linha muda, depois de todo lock esperado; é o mesmo princípio da decisão D1 para o relógio
do plano. Prova determinística em `RevisionStampClockIntegrationTest`.

### 5. Idempotência persistida

Tabela com unicidade `(escopo, idempotency_key)` e hash canônico do payload:

| Situação | Resposta |
|---|---|
| Chave nova | Executa e grava o resultado na mesma transação do efeito |
| Mesma chave, mesmo hash | Devolve o resultado original |
| Mesma chave, hash diferente | `409 Conflict` |
| Duas requisições simultâneas com a mesma chave | A constraint única serializa: uma executa, a outra aguarda e devolve o resultado original |

Escopo: identidade (provisionamento de organização) ou tenant (pagamentos).

### 6. Chamadas externas fora de transação

Nenhuma transação de banco permanece aberta durante chamada HTTP. Fluxos com provedor externo
são divididos em transações separadas, com estado intermediário persistido (ADR-007).

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| `@Transactional` nos use cases | Menos código | Acopla a aplicação ao Spring; esconde a fronteira em fluxos de várias transações | Viola a independência da camada |
| Decorator transacional aplicado na configuração | Use case sem conhecer transação | Não expressa fluxos com mais de uma transação (pagamentos); dois mecanismos conviveriam | Preferido um mecanismo único e explícito |
| `UPDATE usage SET active_projects = active_projects + 1 WHERE active_projects < :limite` (condicional, sem `SELECT FOR UPDATE`) | Uma instrução; atômica | O limite depende da assinatura vigente, lida fora do lock; corrida com ativação ou expiração | Lock explícito torna a leitura do plano consistente |
| Isolamento `SERIALIZABLE` com retry | Sem locks manuais | Retries em toda a aplicação; falhas de serialização difíceis de testar | Complexidade desproporcional |
| `pg_advisory_xact_lock` por tenant | Não exige linha | Lock invisível no schema; colisão de hash; fácil de esquecer | A linha de `usage` já existe e é auto-documentada |
| Contar projetos com `COUNT(*)` a cada criação | Sem contador para divergir | Não serializa por si só; custo cresce com o volume | Contador sob lock + verificação de consistência |
| Verificar quota em cache | Rápido | Cache não é autoridade | Proibido pelos requisitos |

## Consequências

- Positivas: invariantes verificáveis por teste de concorrência determinístico; fronteira
  transacional visível no código do use case.
- Negativas: criações de projeto do mesmo tenant são serializadas (aceitável: a contenção é por
  tenant e a transação é curta); o contador pode divergir da contagem real se algum caminho de
  escrita ignorar o lock.
- Mitigações: verificação de consistência `usage.active_projects = COUNT(projects ACTIVE)` nos
  testes de integração e como consulta de runbook; `lock_timeout` para que um tenant com
  contenção não prenda conexões do pool.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Remover o `FOR UPDATE` de `usage` | Requisições simultâneas ultrapassam o limite | Teste: 5 vagas, 20 criações simultâneas, exatamente 5 sucessos e 15 rejeições, contador final consistente |
| Adquirir lock em `projects` antes de `usage` | Deadlock entre criação e arquivamento | Teste de concorrência cruzando criação e arquivamento; revisão da ordem de locks |
| Trocar `WHERE version = ?` por leitura seguida de escrita | Lost update | Teste com duas atualizações concorrentes e ETag desatualizado |
| Gravar o registro de idempotência em transação separada do efeito | Efeito duplicado após falha entre as duas | Teste de falha injetada entre as duas gravações |
| Abrir chamada HTTP dentro da transação | Conexões presas durante timeout do provedor; esgotamento do pool | Regra de review; teste arquitetural que impede gateways HTTP de serem invocados por repositórios |

O teste de concorrência de quota é um **critério de aceite**. *Atualização:* atendido no `ENT-03`, aceito
em 2026-12-25 (`ProjectQuotaConcurrencyIntegrationTest`).

## Itens não verificados

- ~~Valores de `lock_timeout` e `statement_timeout`~~: medidos em 2026-12-26 (`R-17`); `lock_timeout`
  5 s e `statement_timeout` 8 s ([STACK](../architecture/STACK.md), seção 7.8).
- ~~Uso de `428` para `If-Match` ausente~~: decidido pelo responsável em 2026-12-24 e implementado no
  `API-04` (`428 request.precondition_required`, também para `*`; `400
  request.invalid_precondition` para valor fora da sintaxe ou lista).
