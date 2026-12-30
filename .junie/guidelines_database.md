# Diretrizes de banco de dados

Regras de modelagem, migrations, Row-Level Security, transações e concorrência no PostgreSQL 17.

## Quando consultar

Antes de escrever migration, SQL, repositório, policy, índice, lock ou qualquer código que abra
transação. Ler junto com `guidelines_security.md`.

## 1. Princípios

- PostgreSQL é a fonte de verdade de autorização, membership, quota e confirmação financeira.
- Invariante que o banco consegue garantir é garantida no banco (constraint, FK, unique, check),
  além da validação no domínio.
- Um módulo só toca as próprias tabelas.
- IDs: `uuid` v4 gerado pela aplicação. Timestamps: `timestamptz` em UTC.

## 2. Roles

| Role | Login | Uso | Privilégios |
|---|---|---|---|
| `nexus_migrator` | sim | Liquibase | Dona dos objetos; DDL |
| `nexus_app` | sim | Runtime da aplicação | `SELECT/INSERT/UPDATE/DELETE` mínimos por tabela; `EXECUTE` nas funções de lookup; **sem** `BYPASSRLS`, **sem** `SUPERUSER`, **não** dona de tabela |
| `nexus_lookup` | não | Dona das funções `SECURITY DEFINER` de lookup restrito | `SELECT` por coluna, apenas nas colunas que cada função lê, mais policy `FOR SELECT`; sem `BYPASSRLS`; sem `CREATE` permanente em qualquer schema |
| `nexus_profile_writer`, `nexus_lifecycle`, `nexus_payment_operations` | não | Donas das funções `SECURITY DEFINER` que gravam: nome de exibição, ciclo de vida das organizações, tratamento de pagamentos | Só as colunas que as funções usam; o `WITH CHECK` da policy limita também o **valor** gravado (`nexus_payment_operations` só grava pagamento `CANCELED` e período `SUSPENDED`) |
| `nexus_platform_operator`, `nexus_payment_operator` | não | Grupos dos operadores, cada pessoa com o próprio login | Só `EXECUTE` nas funções do seu grupo; nenhuma tabela |

- Os nomes acima são a convenção proposta; o que importa é a separação.
- As roles são criadas pela **infraestrutura** (script de inicialização em
  `infra/postgres/init/`), não pelo Liquibase: `nexus_migrator` não tem `CREATEROLE`. O primeiro
  changeset apenas endurece os privilégios do schema e tem como precondição a existência das
  roles; se faltarem, a migration falha em vez de improvisar.
- `REVOKE ALL ... FROM PUBLIC` no schema e nas funções; conceder explicitamente.
- `audit_events`: `nexus_app` recebe apenas `INSERT` e `SELECT` (append-only).
- Teste obrigatório consulta `pg_roles` e falha se a role de runtime tiver `rolbypassrls` ou
  `rolsuper`, ou se for dona de tabela protegida.

## 3. Migrations (Liquibase)

- Forward-only. **Changeset aplicado é imutável**: correção = novo changeset.
- Changeset novo acrescenta a sua linha em `backend/src/test/resources/db/released-changesets.lock`
  (a falha de `MigrationUpgradeIntegrationTest` a imprime). Linha existente nunca muda: diferença
  nela significa changeset aplicado editado, movido ou reordenado, e a edição é desfeita.
- Migration que altera dados existentes: o mesmo teste a aplica sobre um banco com linhas e compara
  os valores. Mudança intencional de valor é declarada no teste, com o motivo.
- Um changeset = uma mudança lógica, com `id` descritivo e `author`; arquivo por capacidade
  (`db/changelog/organizations/...`), incluído por um changelog mestre em ordem explícita.
- SQL formatado (changelog SQL) para DDL com RLS, policies, funções e grants — o DDL revisado é
  o DDL executado.
- Toda tabela tenant-scoped nasce, **no mesmo changeset**, com `tenant_id`, RLS habilitado e
  forçado, policies e grants. Não existe janela em que a tabela exista sem proteção.
- Migration que altera uma tabela que já existe começa com `set local lock_timeout = '5s';`. O DDL
  precisa da tabela só para si, e enquanto espera por uma transação longa toda consulta nova entra na
  fila atrás dele. Com o limite, a migration falha sem mudar nada e pode ser repetida.
- Mudança incompatível em deploys separados (expandir → migrar → contrair); nunca renomear
  ou remover coluna em uso no mesmo release.
- Estratégia de recuperação documentada no PR: o que fazer se o changeset falhar no meio
  (DDL transacional do PostgreSQL ajuda; `CREATE INDEX CONCURRENTLY` não é transacional e
  precisa de changeset próprio com `runInTransaction:false`).
- Liquibase roda com a credencial de migrations, no job de migrations, antes de a aplicação
  iniciar (`GOV-36`, [ADR-018](../docs/adr/ADR-018-separate-migration-job.md)); a aplicação em
  runtime usa `nexus_app`, nunca executa migrations e não recebe a credencial de migrations.
- Liquibase 5.x é distribuído sob Functional Source License: registrar em `STACK.md`; não
  redistribuir o Liquibase como produto concorrente.

## 4. Modelo tenant-scoped

```sql
create table projects (
  tenant_id   uuid        not null,
  id          uuid        not null,
  name        text        not null check (char_length(name) between 1 and 120),
  status      text        not null check (status in ('ACTIVE', 'ARCHIVED')),
  version     bigint      not null default 0,
  created_at  timestamptz not null,
  updated_at  timestamptz not null,
  primary key (tenant_id, id),
  foreign key (tenant_id) references tenants (id)
);

create table tasks (
  tenant_id   uuid not null,
  id          uuid not null,
  project_id  uuid not null,
  -- ...
  primary key (tenant_id, id),
  -- Composite FK: a task can only reference a project of the SAME tenant.
  foreign key (tenant_id, project_id) references projects (tenant_id, id)
);
```

- Chave primária e **foreign keys compostas com `tenant_id`**: referência cruzada entre tenants
  torna-se impossível por construção, mesmo com bug na aplicação.
- Unicidade de negócio é tenant-scoped: `unique (tenant_id, <coluna>)`. Unicidade global só
  onde o negócio exige (slug da organização, `(issuer, subject)` da identidade).
- Nomes definidos pelo Blueprint v3.1: a tabela da organização é `tenants`; `memberships` tem
  `primary key (tenant_id, identity_id)`, e quem referencia uma membership usa esse par.
- `check` para enums e limites; `not null` por padrão.

## 5. Row-Level Security

```sql
alter table projects enable row level security;
alter table projects force row level security;

create policy projects_tenant_isolation on projects
  for all
  to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
```

- Forma completa, motivo de cada linha e provas: [`TENANT_ROW_LEVEL_SECURITY.md`](../docs/architecture/TENANT_ROW_LEVEL_SECURITY.md).
  `TenantIsolationCatalogIntegrationTest` reprova no build qualquer tabela, view ou função do
  schema da aplicação fora da forma canônica.
- `ENABLE` **e** `FORCE` em toda tabela tenant-scoped.
- `USING` (o que se lê/altera/remove) **e** `WITH CHECK` (o que se grava).
- Forma obrigatória da expressão: `nullif(current_setting('app.tenant_id', true), '')::uuid`.
  - sem contexto → `NULL` → nenhuma linha visível e nenhum `INSERT` aceito;
  - depois de uma transação que usou `set_config(..., true)`, a sessão fica com string vazia,
    não `NULL` — por isso o `nullif`;
  - contexto malformado → erro de cast → a operação falha.
  Nos três casos o resultado é negação (fail-closed).
- Policy sempre com `TO <role>` explícito. Não criar policy permissiva adicional "temporária".
- Runtime recebe só `select, insert, update, delete`. **`TRUNCATE` ignora o RLS** e apagaria todos
  os tenants; `TRIGGER`, `REFERENCES` e `MAINTAIN` também não são concedidos.
- View legível pela runtime exige `with (security_invoker = true)`: sem isso ela roda com os
  privilégios da dona e ignora o RLS. Materialized view e foreign table não aceitam RLS e nunca
  são legíveis pela runtime.
- Foreign key entre tabelas por tenant pareia `tenant_id`: a verificação de FK ignora o RLS.
- Tabelas globais (ex.: `plans`, `identities`) precisam de justificativa escrita e de grants
  mínimos; dado pessoal em tabela global exige política de acesso própria.

### Contexto de tenant

```sql
select set_config('app.tenant_id', $1, true);  -- third arg true = transaction-local
```

- Primeiro comando de toda transação tenant-scoped, **parametrizado**, na mesma conexão.
- Nunca `SET app.tenant_id = '...'` por concatenação, nunca escopo de sessão
  (`set_config(..., false)`), nunca `connectionInitSql` do pool.
- A única implementação é a da porta `TenantTransactionRunner`
  (`JdbcTenantTransactionRunner`). Repositórios tenant-scoped recebem o `TenantId` como
  parâmetro, chamam `TenantTransactionGuard.requireActive(tenantId)` antes do SQL e ainda
  filtram por `tenant_id` na consulta; o RLS é a terceira barreira, não a única.
- O adapter confere o valor devolvido por `set_config` e, antes do `COMMIT`, o estado da
  transação no driver: PostgreSQL responde `COMMIT` com rollback quando a transação foi abortada
  por um comando que falhou, e o pgjdbc não sinaliza. Sem essa conferência, um `catch` que engole
  a falha de um comando faria a chamada retornar com sucesso sem nada persistido.
- Comportamento do PostgreSQL 17 verificado por teste: em sessão nova o parâmetro é `NULL`;
  depois de qualquer transação que o definiu, é string vazia; fora de transação o valor não
  alcança o comando seguinte.

### Tabelas globais

Tabela sem `tenant_id` não recebe a policy canônica. Ela só é aceita com uma
`GlobalTableDeclaration` (finalidade, grants e policies exatos da runtime), exigida nos dois
sentidos por `GlobalTableCatalog`: privilégio ou policy fora da declaração, ou declaração sem o
privilégio correspondente, reprovam o build. `ENABLE` e `FORCE ROW LEVEL SECURITY` valem também
para elas. Nunca `SELECT` amplo ou `USING (true)` para a runtime: o que ela lê numa tabela global,
lê de todos os clientes. Exemplo: `identities`, só inserção para a runtime ([identidade
global](../docs/architecture/GLOBAL_IDENTITY.md)).

Única exceção aprovada ([ADR-014](../docs/adr/ADR-014-runtime-access-to-planned-global-tables.md)):
`plans`, o catálogo de produto sem dado de cliente, com `SELECT` das colunas do catálogo para
`nexus_app` e policy `USING (true)` só para `SELECT`. A exceção é **nominal**: vale para essa
tabela e nenhuma outra. Uma tabela global cujo resultado a runtime precise ler, como
`provisioning_requests`, é lida por função de lookup restrita (ADR-013), nunca por `SELECT`.

### Lookups antes do contexto

Três consultas precisam ocorrer antes de existir tenant: memberships de uma identidade, convite
pelo hash do token, cobrança pela referência do provedor. O modelo de propriedade e de privilégios
é o do [ADR-013](../docs/adr/ADR-013-lookup-function-ownership.md), **aceito como direção** em
`GOV-23` (alternativa A2). O mecanismo foi implementado e validado no `ISO-03`
([lookup restrito](../docs/architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md)); cada função real é
criada no changeset que cria a última tabela que ela lê. Para cada consulta:

```sql
create function lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select m.tenant_id, m.role, t.status
    from public.identities i
    join public.memberships m on m.identity_id = i.id
    join public.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
     and m.status = 'ACTIVE'
   order by m.tenant_id
$$;

revoke all on function lookup.memberships_of_principal(text, text) from public;
grant execute on function lookup.memberships_of_principal(text, text) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.memberships_of_principal(text, text) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
```

- **Schema dedicado.** As funções ficam no schema `lookup`, de propriedade de `nexus_migrator` e
  criado pelo script de provisionamento. `nexus_app` recebe apenas `USAGE` nesse schema e
  `EXECUTE` em cada função.
- **A ordem dos comandos é obrigatória.** `EXECUTE` é concedido **antes** da transferência: depois
  dela, `nexus_migrator` deixa de poder alterar os privilégios da função. `alter function ... owner
  to nexus_lookup` exige que `nexus_lookup` tenha `CREATE` no schema da função; por isso o
  `CREATE` é concedido e revogado na mesma transação do changeset, só no schema `lookup`, nunca
  em `public`.
- **`search_path = pg_catalog, pg_temp` e nomes qualificados por schema.** A forma
  `pg_catalog, public` é sequestrável: quando `pg_temp` não é listado, o PostgreSQL o consulta
  primeiro para relações, e uma tabela temporária com o mesmo nome substitui a real.
- **Leitura de `nexus_lookup`:** `SELECT` por coluna e policy `FOR SELECT TO nexus_lookup` em cada
  tabela lida. Só o grant não basta: com `FORCE` e sem policy aplicável a role não enxerga linha
  alguma.
- **Alterar o corpo** é `DROP` + criar + conceder + transferir, no mesmo changeset. `CREATE OR
  REPLACE` como `nexus_migrator` falha com `must be owner`, e esse é o comportamento desejado.
- Função de propósito único, com parâmetros de busca exatos, `STRICT`, retornando apenas as
  colunas necessárias. Sem SQL dinâmico, sem sobrecarga sem argumento, sem padrão de busca.
- O banco não sabe quem chama: a restrição à identidade autenticada é da aplicação, que só passa
  `issuer` e `subject` extraídos do token já validado.
- Proibido criar repositório, função ou view genérica com acesso cross-tenant. Proibido conceder
  `BYPASSRLS`, `SUPERUSER` ou `TEMPORARY` à role de runtime para contornar o modelo.
- **Função em produção:** `lookup.identity_of_principal` (`IAM-04`), changeset
  `identity/global-identities.sql`. Siga-a como exemplo da receita.
- **`STABLE` não garante somente leitura.** Impede comandos de escrita no corpo, mas a função
  ainda pode chamar uma função volátil que grava, ou `set_config`. A garantia vem dos privilégios da
  dona (só `SELECT` por coluna, nenhum `EXECUTE` em funções das migrations); o corpo é item de
  revisão.
- **Toda função e toda leitura do `nexus_lookup` entram em `ApprovedLookupAccess.APPLICATION` no
  mesmo commit** (assinatura e resultado da função; colunas de cada tabela). Sem isso o build
  reprova: `RestrictedLookupCatalog` e `TenantIsolationCatalog` não aceitam nada que não esteja
  declarado, e não existe exceção por nome de schema.
- **Em SQL formatado do Liquibase, nenhuma linha de comentário pode começar com `-- changeset`,
  `-- rollback`, `-- precondition` e afins:** o parser lê a linha como diretiva e o changelog
  quebra. Reescreva a frase.
- O modelo acima é obrigatório. As provas que o sustentam estão em
  `RestrictedLookupCatalogIntegrationTest`, `RestrictedLookupPrivilegesIntegrationTest` e
  `RestrictedMembershipLookupIntegrationTest`; os experimentos originais são reproduzíveis com
  [`run-all.sh`](../docs/security/investigations/lookup-function-ownership/README.md).

## 6. Transações

- Curtas e com escopo de um use case. Nenhuma chamada HTTP, fila ou I/O lento dentro.
- Isolamento padrão `READ COMMITTED`; elevar só com justificativa e teste.
- Fluxo com provedor externo: `TX1` (persistir intenção) → HTTP → `TX2` (persistir resultado).
  O estado entre `TX1` e `TX2` precisa ser recuperável por reconciliação.
- Erro dentro da transação = rollback completo; teste prova que nada parcial persiste.

## 7. Concorrência

### Quota de projetos (lock pessimista)

```sql
set local lock_timeout = '5s';
select active_projects, now() as now
  from public.usage
 where tenant_id = :tenantId
   for update;
```

Implementado no `ENT-02` (`JdbcProjectQuotaRepository`), na transação da criação de projeto:

1. Lock na linha de `usage` do tenant (espera limitada; `55P03` vira erro transitório).
2. Ler os períodos de `subscriptions` com o limite de `plans` e decidir o plano vigente no domínio,
   pelo horário da transação. O limite nunca é coluna de `usage` nem constante de código.
3. Recusar no limite (`409 entitlements.quota_exceeded`) ou incrementar o consumo.
4. Travar a membership de quem cria com `FOR SHARE` e reconferir o papel (`PRJ-01`).
5. Inserir o projeto e a atribuição de quem cria.
6. Registrar auditoria.
7. Commit.

**Ordem global de locks (ADR-006):**
`usage` → `subscriptions` → `payments` → `projects` → `memberships` → `invitations` →
`project_members` → `tasks` → `tenants` (linha da própria organização: alteração de configurações,
aceite de convite, suspensão) → `payment_notifications` (cobranças anunciadas pelo provedor) →
`payment_checks` (fila da reconciliação; quem trabalha nela a pega em transação própria e com
`SKIP LOCKED`). Emenda aprovada em 2026-12-25: `memberships` antes de
`project_members` e `tasks`; correção de registro em 2026-12-26: `invitations` logo depois de
`memberships`, e a exceção de tarefas antes de participações na remoção (ADR-006, seção 3).
A criação de projeto trava `usage` e depois a membership de quem cria (`FOR SHARE`); projeto e
atribuição são linhas novas, pelas quais nenhuma outra transação espera. A alteração de projeto trava
a linha do projeto e depois a membership de quem altera (`FOR SHARE`). O arquivamento (`PRJ-04`)
trava `usage` (`LockProjectQuotaUseCase`), depois o projeto, depois a membership de quem arquiva, e
devolve a vaga no fim (`ReleaseProjectSlotUseCase`). Os participantes (`PRJ-05`) travam o projeto e
depois as associações de quem chama e do alvo (`FOR SHARE`, por identidade); a saída da organização
apaga as atribuições segurando a associação `FOR UPDATE`, e por isso todo escritor de
`project_members` trava antes a associação do alvo. A confirmação de um pagamento (`PAY-04`) trava
`usage` e depois o pagamento (`FOR UPDATE`), e insere o período em `subscriptions` sem esperar por
ninguém, porque todo fluxo que decide pelo plano da organização trava antes `usage`. O registro do fim de um
período (`PAY-06`) escreve só na linha do período que já acabou: a rotina, sem travar mais nada; a contratação,
depois de `usage` e de `payments` (exceção registrada no ADR-006, seção 3). Uma migration que trave
essas tabelas segue a ordem de escrita da contratação: `payments` antes de `subscriptions`. Quem mudar atribuições de
projeto trava antes a linha do projeto; a aplicação não trava linhas de `project_members` (não tem
`UPDATE` nelas).
Todo fluxo que precise de mais de um lock (criar, arquivar, importar, ativar assinatura) os
adquire nessa ordem para não gerar deadlock. Um lock novo exige atualizar esta linha e o ADR.

### Último OWNER (lock pessimista em `memberships`, `ACC-02`)

```sql
select tenant_id, identity_id, role, status
  from public.memberships
 where tenant_id = :tenantId
   and (identity_id in (:actor, :target) or (role = 'OWNER' and status = 'ACTIVE'))
 order by identity_id
   for update;
```

1. `set local lock_timeout` na mesma transação (espera limitada; `55P03` vira erro transitório).
2. Uma única instrução trava OWNERs ativos, ator e alvo **em ordem de identidade**: nunca travar
   essas linhas em instruções separadas, que podem adquirir em ordens diferentes.
3. Reler o ator da linha travada e decidir com os fatos travados; só então escrever e auditar.

Esse lock vem depois de `usage` e `projects` e antes de `invitations`, `project_members`, `tasks` e
`tenants`, como na ordem global; não a altera. Toda escrita nova em
`memberships` que possa remover um OWNER passa por esse lock
([administração de membros](../docs/architecture/MEMBER_ADMINISTRATION.md)).

### Lost update (lock otimista)

```sql
update projects
   set name = :name, version = version + 1, updated_at = :now
 where id = :id
   and version = :expectedVersion;
```

Zero linhas afetadas → recarregar: inexistente → `404`; versão diferente → `412`.

### Unicidade e idempotência

- Corrida de "criar se não existe" é resolvida por constraint única +
  `insert ... on conflict do nothing` + releitura; nunca por `select` seguido de `insert`.
- Tabela de idempotência: chave + escopo únicos, hash do payload, estado e resultado.
  Mesma chave e payload → resultado original; payload diferente → `409`.
- Convite de uso único: `update ... set status = 'ACCEPTED' where token_hash = :h and
  status = 'PENDING' and expires_at > :now` e conferir linhas afetadas.
- Fila em tabela (`payment_checks`, `PAY-06`; outbox, P1): `for update skip locked`, e a próxima
  tentativa gravada **antes** de executar o trabalho, para que uma queda só o adie.

## 8. Consultas e índices

- `JdbcClient` com parâmetros nomeados; colunas explícitas.
- Sem N+1: carregar agregações com `join` ou segunda query em lote (`= any(:ids)`).
- Paginação por cursor `(created_at, id)` com comparação de tupla e índice compatível
  (`(tenant_id, created_at desc, id desc)`). Offset apenas com justificativa.
- Todo índice tem justificativa no changeset (qual consulta atende). Índices começam por
  `tenant_id` nas tabelas tenant-scoped. FK sem índice na coluna filha é finding.
- `EXPLAIN (ANALYZE, BUFFERS)` para consulta de listagem, relatório ou qualquer query apontada
  como lenta; anexar o plano como evidência quando houver alegação de performance.
- Sem `select *`, sem função aplicada sobre coluna indexada no `where`.

## 9. Auditoria e dados sensíveis

- `audit_events` é append-only: sem `UPDATE`/`DELETE` para `nexus_app`; RLS como nas demais.
- Nunca persistir senha, token em claro, cookie, secret, CVV ou número completo de cartão.
  Token de convite: armazenar apenas o hash.
- Minimizar dado pessoal; metadados de auditoria contêm apenas o necessário.

## 10. Testes de banco

- Sempre PostgreSQL real (Testcontainers, mesma versão major de produção). **H2 não é evidência
  para nada.**
- Testes conectam com a role de runtime, não com a dona das tabelas — senão o RLS não é
  exercitado.
- Lista adversarial obrigatória de RLS: `guidelines_testing.md`.

## 11. Documentação de migrations e SQL

Uma migration é lida anos depois, por quem não participou da decisão, e não pode ser editada
depois de aplicada. O comentário é escrito junto com o DDL, em inglês técnico (regra geral em
`guidelines_java.md`, seção 8).

- **Changeset**: a linha `--comment:` resume o propósito. Acima de cada instrução relevante, um
  comentário `--` explica o motivo, a invariante protegida e o que acontece se a instrução for
  removida de um changeset futuro equivalente.
- **Policy de RLS**: o comentário diz qual predicado isola o tenant, por que existem `USING` e
  `WITH CHECK`, e qual é o comportamento com contexto ausente (nenhuma linha, nunca erro que
  revele existência).
- **Função `SECURITY DEFINER`**: dono, `search_path` fixado, quem recebe `EXECUTE`, qual é o
  conjunto máximo de linhas que a função pode revelar e por que ela não aceita um identificador
  arbitrário de tenant.
- **Constraint, FK composta e índice**: qual invariante de negócio a constraint materializa e
  qual consulta o índice atende.
- **Grants**: privilégio mínimo e o motivo de cada privilégio concedido.
- **Consulta em adapter**: comentário acima do SQL quando houver lock (`FOR UPDATE`, ordem de
  aquisição), janela de concorrência tratada, `ON CONFLICT`, CTE ou paginação por cursor.
- **Controle transacional**: o adapter que abre a transação documenta a ordem obrigatória
  (`set_config` antes de qualquer consulta de negócio), a propagação e o comportamento em
  rollback.
- `COMMENT ON` em tabelas e colunas é opcional; quando usado, não substitui o comentário do
  changeset, porque o catálogo não explica a decisão.

## 12. Checklist rápido

- [ ] Tabela nova tem `tenant_id`, PK/FK compostas, RLS `ENABLE`+`FORCE`, policy com `USING` e
      `WITH CHECK`, grants mínimos — tudo no mesmo changeset?
- [ ] Nenhum changeset já aplicado foi editado?
- [ ] Changeset, policies, funções, grants e consultas com lock comentados conforme a seção 11?
- [ ] Toda query parametrizada?
- [ ] Ordem de locks respeitada (`usage` antes de `projects`)?
- [ ] Update com verificação de versão e contagem de linhas?
- [ ] Nenhuma chamada externa dentro da transação?
- [ ] Índice justificado; FK indexada?
- [ ] Teste roda como `nexus_app` em PostgreSQL real?
