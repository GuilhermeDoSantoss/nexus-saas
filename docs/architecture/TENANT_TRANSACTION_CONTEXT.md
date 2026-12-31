# Contexto de tenant por transação

> **Summary (EN):** How a unit of work is bound to one tenant. The tenant travels as an explicit
> value (`TenantContext`) from the HTTP edge to the use case; the transaction port
> (`TenantTransactionRunner`) opens the transaction and runs
> `select set_config('app.tenant_id', ?, true)` as its first statement, on the same connection
> used by every later statement. The setting is transaction-local, so it disappears on commit or
> rollback and cannot leak through the connection pool. Row-Level Security is the authority; the
> in-memory binding is only a guard that fails fast. A transaction never changes tenant: a nested
> call with another tenant fails and dooms the whole transaction. Work that returns normally is
> either committed or reported as failed, never silently rolled back.

Status: **implementado em `ISO-01`** (porta, adapter, guarda, regras de arquitetura e testes com
PostgreSQL real). A forma obrigatória das policies de RLS e as provas de isolamento entre
organizações estão em [`TENANT_ROW_LEVEL_SECURITY.md`](TENANT_ROW_LEVEL_SECURITY.md) (`ISO-02`); as
tabelas de negócio vieram depois, com seus módulos; a resolução do
tenant a partir da rota e da membership está em [`TENANT_ACCESS_RESOLUTION.md`](TENANT_ACCESS_RESOLUTION.md)
(`ISO-06`). Decisões de origem:
[ADR-002](../adr/ADR-002-shared-database-row-level-security.md) e
[ADR-006](../adr/ADR-006-transactions-and-quota-enforcement.md).

<p align="center">
  <a href="diagrams/rendered/34-tenant-transaction-context.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/34-tenant-transaction-context.dark.svg">
      <img src="diagrams/rendered/34-tenant-transaction-context.light.svg" width="680" alt="Contexto de tenant por transação. Um use case chama a porta TenantTransactionRunner. Dentro do adapter JdbcTenantTransactionRunner, implementado, a sequência é: recusar contexto ausente ou troca de tenant, vincular o tenant com set_config local à transação, executar o trabalho e confirmar. Uma violação ou um commit recusado levam a rollback. As policies de RLS que leem o parâmetro têm forma canônica exigida por verificação de catálogo.">
    </picture>
  </a>
</p>

Fonte e variantes da imagem: [índice dos diagramas](diagrams/README.md), visão 34.

## 1. O problema

Todas as organizações dividem o mesmo banco e as mesmas tabelas. O que separa uma da outra é
uma policy de Row-Level Security que compara `tenant_id` com um parâmetro da sessão do banco,
`app.tenant_id`. O risco está em **como esse parâmetro é definido**:

- se ficar definido na conexão e ela voltar ao pool, a próxima requisição herda o tenant errado;
- se for definido em uma conexão e a consulta rodar em outra, a consulta roda sem tenant;
- se puder ser trocado no meio de uma transação, um bug mistura dados de duas organizações;
- se vier direto do cliente, qualquer usuário escolhe o tenant que quer ler.

## 2. As nove perguntas do desenho

### 2.1 Como o tenant é representado

- **`TenantId`** (`shared.domain.tenant`): value object sobre um UUID versão 4, o formato que o
  blueprint define para o identificador da organização. Nenhuma camada trafega `UUID` ou
  `String` soltos. `TenantId.parse` aceita só a forma canônica de 36 caracteres; valor ausente,
  malformado ou de outra versão é rejeitado com `tenant.invalid_identifier`, sem repetir o texto
  recebido.
- **`IdentityId`** (`shared.domain.tenant`): identificador interno de quem age. Nunca é lido de
  entrada do cliente, então um valor inválido é erro de programação, não erro publicado.
- **`TenantContext`** (`shared.application.dto`): o par imutável (tenant, identidade) que
  acompanha o `Input` de cada use case. A identidade falta só no trabalho da própria plataforma (seção 4), e
  então quem precisa saber quem age falha em vez de registrar alguém. O papel viaja ao lado, em
  `TenantAccess` (`ISO-06`, `ACC-01`).

Java puro: nenhum desses tipos conhece Spring, JDBC ou HTTP.

### 2.2 Como o contexto é validado

Em quatro pontos, cada um com uma pergunta diferente:

| Ponto | Pergunta | Falha |
|---|---|---|
| Construção de `TenantId` | O valor é um UUID v4 canônico? | `400`, `tenant.invalid_identifier` |
| Abertura da transação | Há contexto? Já existe transação ativa? Ela é do mesmo tenant? | `TenantTransactionViolationException`; transação condenada |
| Primeiro comando no banco | O banco gravou exatamente o tenant pedido? | Violação; rollback |
| Antes do commit | O PostgreSQL já abortou a transação? | `UnexpectedRollbackException`; rollback |

O terceiro ponto usa o valor que o próprio `set_config` devolve; o quarto lê o estado que o
driver já conhece. Nenhum dos dois custa uma ida extra ao banco.

### 2.3 Onde acontece a autorização

**Não acontece aqui.** O runner não decide se alguém pode agir em um tenant; ele garante que o
trabalho já autorizado enxergue só aquele tenant. A ordem completa é:

1. **Autenticação** na borda HTTP (Spring Security).
2. **Resolução do tenant** (`ISO-06`, módulo `access`): o tenant da rota é confrontado com a
   membership ativa do principal e com o estado da organização. Só esse passo cria um
   `TenantContext`. Um identificador enviado pelo cliente é, até aí, apenas um pedido.
3. **Autorização da ação** no use case (matriz de papéis e regra do recurso), antes de abrir a
   transação.
4. **Transação com tenant** (este documento).
5. **RLS** no banco, que vale mesmo se os passos anteriores tiverem um defeito.

Ter um `TenantContext` em mãos **não prova autorização**. Uma regra de arquitetura impede que
classes fora do módulo `access` o construam, por chamada direta ou por referência a construtor;
os testes são a única outra origem. A regra não enxerga construção por reflexão (por exemplo,
um framework desserializando um corpo de requisição no tipo): isso continua item de revisão. A
entrada HTTP do `ISO-06` entrega aos controllers só `TenantAccess`, resolvido no servidor, e não
aceita `TenantContext` como parâmetro; um corpo de requisição que contenha um `TenantContext`
continua sendo um defeito a barrar na revisão.

### 2.4 Como a transação é coordenada

O use case chama a porta `TenantTransactionRunner` (`shared.application.port`), que não conhece
framework. O adapter `JdbcTenantTransactionRunner` (`shared.adapter.outbound.persistence`) usa
`TransactionTemplate` sobre o gerenciador de transações da aplicação: abre a transação, define o
tenant, executa o trabalho e confirma ou desfaz. `@Transactional` não é usado, e uma regra de
arquitetura impede que qualquer outra classe demarque transações.

Operações da porta:

| Operação | Uso | Comportamento no banco |
|---|---|---|
| `execute(context, work)` | Leitura e escrita, com resultado | Transação comum |
| `run(context, work)` | Leitura e escrita, sem resultado | O mesmo que `execute` |
| `read(context, work)` | Somente leitura | `BEGIN READ ONLY`: o banco rejeita escritas (`25006`) |

O nível de isolamento é o padrão do PostgreSQL (`READ COMMITTED`); invariantes que precisam de
mais do que isso usam locks explícitos (ADR-006).

### 2.5 Como garantir a mesma conexão JDBC

- O `set_config` e o SQL de negócio usam o mesmo `DataSource`, dentro da mesma transação do
  Spring. O gerenciador de transações prende **uma** conexão à transação, e todo `JdbcClient`
  criado sobre aquele `DataSource` a recebe.
- O adapter recebe o `DataSource` e constrói o próprio cliente de comandos a partir dele. Na
  inicialização, recusa um gerenciador de transações que não seja o daquele `DataSource`
  (`IllegalStateException`). Uma configuração em que o tenant é definido em um pool e a transação
  roda em outro não chega a subir.
- Código que obtivesse conexão por fora (outro pool, `DataSource.getConnection()` direto)
  rodaria sem tenant e o RLS não devolveria nenhuma linha. A regra de arquitetura que restringe
  JDBC aos adapters de persistência reduz essa superfície.
- Os testes comparam o identificador do processo do banco (`pg_backend_pid()`) e o identificador
  da transação (`pg_current_xact_id()`) vistos pelo trabalho externo e pelo aninhado, e usam um
  pool de **uma** conexão: qualquer tentativa de usar uma segunda conexão falha por timeout.

### 2.6 Como impedir vazamento entre tenants

| Risco | Barreira |
|---|---|
| Conexão devolvida ao pool com tenant definido | O parâmetro é local à transação (`set_config(..., true)`): some no `COMMIT` e no `ROLLBACK` |
| Consulta sem tenant | Policy compara com `NULLIF(current_setting('app.tenant_id', true), '')::uuid`: sem contexto o resultado é `NULL`, nenhuma linha é visível e nenhuma pode ser gravada |
| Troca de tenant na mesma transação | A segunda chamada falha e condena a transação inteira (seção 3) |
| Repositório chamado fora da transação, ou para outro tenant | A guarda `TenantTransactionGuard` recusa antes do SQL; o banco negaria de qualquer forma |
| Contexto herdado por outra thread | Nada é herdado: a marca vive no registro de recursos da transação, e uma thread nova não tem transação |
| Concatenação de SQL com o tenant | O valor é sempre parâmetro (`?`) |
| Outra classe redefinindo o parâmetro | Um teste lê as classes compiladas e só aceita o nome do parâmetro e a função `set_config` no runner |
| Marca em memória e banco divergirem | O banco decide o que a consulta vê. Como o repositório também envia o tenant explícito no comando, uma divergência resulta em zero linhas ou em rejeição por `WITH CHECK`, nunca em dados de outro tenant |

### 2.7 Como manter o domínio sem infraestrutura

`TenantId` e `IdentityId` são records sem dependência. As portas usam só `java.util.function`.
Spring, JDBC e a API do driver ficam no adapter. As regras de ArchUnit que já protegiam `domain`
e `application` cobrem essas classes.

### 2.8 Como o contexto é limpo

Não há nada a limpar manualmente no banco: o parâmetro pertence à transação. A marca em memória
é removida em `finally`, antes de a transação terminar. Depois de uma transação com tenant, a
mesma conexão responde `''` (texto vazio) para `current_setting('app.tenant_id', true)`; em uma
conexão que nunca teve tenant a resposta é `NULL`. Por isso a policy usa `NULLIF(..., '')`: os
dois casos viram `NULL`.

### 2.9 Por que continua seguro em rollback

O rollback desfaz o `set_config` junto com todo o resto. Os casos exercitados com o pool de uma
conexão, em que a requisição seguinte usa exatamente a conexão que acabou de falhar:

| Falha | O que o chamador recebe | Estado depois |
|---|---|---|
| Exceção lançada pelo trabalho | A própria exceção | Nada persistido; conexão sem tenant |
| Comando SQL falha e a exceção se propaga | `DataAccessException` | Idem |
| Comando SQL falha e o trabalho **engole** a exceção | `UnexpectedRollbackException` | Idem |
| Falha no próprio commit (constraint adiada) | `DuplicateKeyException` | Idem |
| Conexão perdida antes do `COMMIT` | A falha que interrompeu o trabalho (`503` na borda) | Nada persistido: o PostgreSQL desfaz a transação de uma conexão que cai |
| Conexão perdida, ou muda, durante o `COMMIT` | `TransactionOutcomeUnknownException` (`500 platform.outcome_unknown` na borda) | **Não se sabe**: a gravação pode existir (`R-19`) |
| Conexão perdida no fim de uma leitura | `DataAccessResourceFailureException` (`503`) | Não havia o que gravar |

O terceiro caso merece destaque. O PostgreSQL aborta a transação no primeiro comando que falha
e responde ao `COMMIT` seguinte com um rollback; o driver JDBC não reporta isso. Sem tratamento,
o trabalho retornaria normalmente e o chamador receberia "sucesso" sem nada gravado. O runner
consulta o estado da transação no driver antes de confirmar e transforma esse caso em falha.
O comportamento foi observado primeiro como teste vermelho e só então corrigido.

Os três últimos se distinguem por um ponto só: se o `COMMIT` chegou a ser pedido. O runner marca esse
ponto, em vez de deduzi-lo da exceção, porque depois de perder a conexão o Spring entrega a falha do
rollback, igual nos dois casos. Pedido o `COMMIT`, só a recusa do próprio banco prova que nada foi
gravado: constraint (classe 23), conflito entre transações (classe 40, menos `40003`), transação já
abortada (`25P02`) e cancelamento (`57014`). Todo o resto é dúvida, inclusive um `Error` do Java no meio
da confirmação.

## 3. Transações aninhadas

| Situação | Comportamento |
|---|---|
| Não há transação ativa | Abre uma nova, define o tenant, executa |
| Há transação do **mesmo** tenant | Participa da mesma transação e da mesma conexão |
| Há transação de **outro** tenant | Falha com `TenantTransactionViolationException`; o trabalho aninhado não executa; a transação externa fica condenada |
| Há transação que não foi aberta pelo runner | Falha: o runner não adota uma transação sem tenant, e a condena |
| Escrita pedida dentro de transação somente leitura | Falha: uma leitura não vira escrita em silêncio |
| Leitura pedida dentro de transação de escrita | Participa; a transação continua de escrita |
| Trabalho aninhado lança exceção | A transação inteira é desfeita |

"Condenada" significa: mesmo que o trabalho externo capture a exceção e retorne normalmente, o
commit é recusado com `UnexpectedRollbackException`. Não há sucesso parcial. Quando a exceção
não é capturada, o chamador recebe a exceção original.

Não existe "nova transação independente" (`REQUIRES_NEW`). Ela exigiria uma segunda conexão
enquanto a primeira espera, o que esgota o pool sob carga, e quebraria a regra de que a
auditoria e o consumo são gravados junto com a mudança de negócio.

## 4. Fronteira para operações assíncronas

O contexto é um valor explícito, não um estado da thread. Trabalho assíncrono (consumidor de
fila, rotina agendada, `CompletableFuture`) **não herda nada**: recebe o `TenantId` no próprio
payload e abre a própria transação pela mesma porta. Um teste inicia uma thread de dentro de uma
transação e confirma que ela não enxerga nem a transação nem o tenant. Consequências:

- uma mensagem sem tenant não consegue ler dado de tenant;
- o payload de um evento precisa carregar o tenant desde a origem (`Transactional Outbox`, P1);
- uma rotina sem usuário pede o contexto por `SystemTenantAccess`, implementado em `access` (`PAY-06`). Ele
  vem sem identidade, papel ou permissão, e o ator na auditoria é `SYSTEM`. A organização tem de vir de dado
  da própria plataforma: nada ali confere quem pede. Por isso só as rotinas citadas pelo nome podem usá-lo (a
  reconciliação de pagamentos e o registro do fim do PRO), e cada uma só pode ser chamada pelo próprio
  agendador;
- o provisionamento de uma organização nova (`ORG-02`) precisa de uma transação para um tenant
  que ainda não tem membership. O ponto de emissão desse contexto também fica no módulo `access`:
  `TenantProvisioning`, que não recebe identificador e só abre a transação de uma organização
  recém-gerada ([provisionamento](ORGANIZATION_PROVISIONING.md), seção 2).

Chamadas HTTP externas ficam fora da transação: o use case confirma, chama o provedor e abre
outra transação para gravar o resultado (ADR-006, ADR-007).

## 5. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| `ThreadLocal` como fonte do tenant, lido pelos repositórios | Estado global implícito; some ou vaza em troca de thread; o banco não saberia de nada. Aqui a thread guarda só uma marca de conferência, no mesmo registro em que o Spring guarda a conexão da transação |
| Parâmetro de sessão (`set_config(..., false)`) com limpeza ao devolver a conexão | Depende de a limpeza nunca falhar; um erro deixa o tenant na conexão do pool. Um teste de controle mostra o valor sobrevivendo ao commit |
| `connectionInitSql` ou um `DataSource` por tenant | O pool não sabe qual tenant a requisição usa; um pool por tenant não escala em conexões |
| `@Transactional` com um aspecto que define o tenant | Leva Spring para a camada de aplicação e esconde a ordem dos passos; a porta explícita deixa a fronteira visível no use case |
| Filtro por `tenant_id` em cada consulta, sem RLS | Uma consulta esquecida vaza dados; o RLS falha fechado |
| Reexecutar `set_config` em cada chamada aninhada | Permitiria trocar de tenant no meio da transação |
| Reler `current_setting` do banco em cada chamada aninhada | Uma ida ao banco a mais em todo fluxo que compõe use cases (auditoria, consumo). Só detectaria um `set_config` feito por fora do runner, que o teste das classes compiladas já impede, e a divergência falha fechada de qualquer forma (seção 2.6) |
| Comando de verificação (`select 1`) antes de cada commit | Detectaria a transação abortada, mas com uma ida ao banco por transação de escrita. O estado lido do driver dá a mesma resposta sem custo |
| Savepoint automático do driver (`autosave`) | Esconderia a falha do comando e mudaria a semântica de todas as transações; custo por comando |

## 6. Trade-offs aceitos

- **Um comando a mais por transação** (`set_config`). O custo isolado não foi medido; as leituras
  completas sob carga, que já o incluem, estão em [performance](../testing/PERFORMANCE.md).
- **Falha em um trabalho aninhado condena a transação inteira.** Não há sucesso parcial. É a
  semântica desejada para auditoria e consumo, e a mais simples de raciocinar.
- **O adapter depende da API do driver PostgreSQL** (`org.postgresql.core`) para ler o estado da
  transação. O driver passou do escopo de execução para o de compilação. É uma API interna do
  driver: uma mudança nela quebra a compilação, não o comportamento em silêncio.
- **Exceções do Spring atravessam a porta.** `UnexpectedRollbackException` e as exceções de
  acesso a dados chegam ao use case sem que ele as referencie; a borda HTTP as trata como erro
  interno ou dependência indisponível. `TransactionOutcomeUnknownException` é da aplicação, e tem
  resposta própria.
- **Timeouts fora desta classe.** O `statement_timeout` (8 s) é padrão de sessão de toda conexão do
  pool de runtime, e o `lock_timeout` (5 s) é aplicado localmente pelos adapters com contenção
  esperada. Esta classe não aplica nenhum dos dois: o primeiro já vem com a conexão e o segundo só
  faz sentido onde há lock disputado ([STACK](STACK.md), seção 7.8).
- **Sem transação global.** Não há porta para uma transação sem tenant. O registro de identidade, no
  login, não abre transação: cada comando confirma sozinho, e a unicidade é do banco
  ([identidade global](GLOBAL_IDENTITY.md), seção 5).
- **Não testado com pooler externo.** O parâmetro local à transação é compatível, em princípio,
  com pooling em modo transação (PgBouncer), mas isso não foi exercitado.

## 7. O que quebra se alguém mudar

Cada linha foi verificada alterando o código de propósito e contando quantos dos 41 testes de
integração do adapter falham. O código foi restaurado e conferido byte a byte depois de cada
rodada.

| Mudança | Consequência | Testes que falham |
|---|---|---|
| Trocar `true` por `false` no `set_config` | O tenant sobrevive ao commit e vaza pelo pool | 9, entre eles `commitPersistsTheWorkAndLeavesNoTenantOnTheConnection` |
| Não executar o `set_config` | Transação sem tenant | 22 (nenhuma linha visível, escrita rejeitada) |
| Permitir participar de transação de outro tenant | Dados de duas organizações na mesma unidade de trabalho | 2: `aNestedCallOfAnotherTenantFailsAndDoomsTheWholeTransaction` e `aPropagatedTenantSwitchSurfacesAsTheViolationItself` |
| Não remover a marca em memória | A thread carrega o tenant de uma transação encerrada | 28 |
| A guarda ignorar o tenant | Repositório servindo outro tenant dentro da transação | 1: `theGuardRejectsAnotherTenantAndDoomsTheTransaction` |
| Remover a verificação antes do commit | Sucesso reportado sem nada persistido | 4, entre eles `aSwallowedStatementFailureCannotTurnIntoASilentCommit` |
| Ignorar a conexão que não expõe o driver | A verificação antes do commit é pulada em silêncio | 1: `aConnectionThatHidesTheDriverFailsTheTransactionInsteadOfSkippingTheCheck` |
| A violação não condenar a transação | Violação capturada vira commit | 4 |
| `read` deixar de ser somente leitura | Leitura que grava | 2 |

Mudanças protegidas por regra de arquitetura (cada uma com violação deliberada nos fixtures):

| Mudança | Regra |
|---|---|
| Demarcar transação fora do adapter do `shared` | `transactionsAreDemarcatedOnlyByTheSharedPersistenceAdapter` |
| Construir `TenantContext` fora do módulo `access` | `tenantContextIsCreatedOnlyByTheAccessModule` |
| Pedir um contexto sem pessoa fora da rotina citada pelo nome | `contextWithoutAPersonIsOnlyForRoutines` |
| Chamar a rotina de outro lugar que não o seu adapter: o agendador, ou o endpoint que prova quem enviou a notificação | `routinesAreStartedOnlyFromTheirOwnAdapter` |
| Nomear `app.tenant_id` ou `set_config` em outra classe | `TenantSettingOwnershipTest` |

Oferecer `REQUIRES_NEW` ou enfraquecer qualquer uma dessas regras exige ADR.

## 8. Onde está no código

| Responsabilidade | Local |
|---|---|
| `TenantId`, `IdentityId`, erro de identificador inválido | `shared/domain/tenant` |
| `TenantContext` | `shared/application/dto` |
| `TenantTransactionRunner`, `TenantTransactionGuard`, exceção de violação | `shared/application/port` |
| Adapter Spring JDBC e marca presa à transação | `shared/adapter/outbound/persistence/JdbcTenantTransactionRunner` |
| Regras de arquitetura | `architecture/ArchitectureRules`, `architecture/TenantSettingOwnershipTest` |

Testes de integração (PostgreSQL real, role de runtime, tabela de teste com `ENABLE` e `FORCE`
row level security):

| Classe | O que prova |
|---|---|
| `JdbcTenantTransactionRunnerIntegrationTest` | Visibilidade por tenant, commit, rollback, falhas, sequência A → B → A, somente leitura, ausência de contexto; pool de uma conexão |
| `TenantTransactionNestingIntegrationTest` | Chamadas aninhadas, troca de tenant, guarda, transação aberta por fora |
| `TenantTransactionConcurrencyIntegrationTest` | 480 transações de 3 tenants em 12 threads sobre 4 conexões; fronteira entre threads |
| `TenantSettingPostgresBehaviourIntegrationTest` | Comportamento do `set_config` no PostgreSQL 17 em que o desenho se apoia |
| `TenantTransactionWiringIntegrationTest` | Um único runner na aplicação, ligado ao pool de runtime |

O procedimento de investigação para uma suspeita de vazamento está em
[`operations/runbooks/tenant-context-leak-investigation.md`](../operations/runbooks/tenant-context-leak-investigation.md).
