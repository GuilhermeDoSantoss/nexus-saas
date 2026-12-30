# Isolamento entre organizações com PostgreSQL Row-Level Security

> **Summary (EN):** The Row-Level Security baseline (`ISO-02`). Every tenant-scoped table must
> have one exact shape — `ENABLE` and `FORCE ROW LEVEL SECURITY`, a single canonical policy `FOR
> ALL TO nexus_app` with identical `USING` and `WITH CHECK`, `tenant_id uuid not null` leading the
> primary key, composite foreign keys and grants limited to `SELECT/INSERT/UPDATE/DELETE`. A
> catalog check run against the migrated schema in every build rejects any table, view or function
> that departs from it. Eighteen isolation scenarios between two organisations are proven with
> real PostgreSQL, the production transaction runner and the runtime role. Every tenant-scoped
> business table created since then has this shape, and the build enforces it
> ([isolation assurance](ISOLATION_ASSURANCE.md)).

Visões: [isolamento de A e B, de ponta a ponta](diagrams/rendered/12-tenant-isolation-row-level-security.light.svg)
· [versão simplificada](diagrams/rendered/35-shared-platform-separate-data.light.svg)
· [contexto por transação](TENANT_TRANSACTION_CONTEXT.md) (`ISO-01`, que este documento pressupõe).

## 1. O que esta entrega é, e o que não é

| Item | Situação |
|---|---|
| Forma obrigatória de toda tabela por tenant | Definida (seção 2) e exigida no build (seção 3) |
| Provas de isolamento entre duas organizações | 18 cenários, PostgreSQL 17.12 real, role de runtime (seção 4) |
| Efeito da policy no plano de execução | Medido em laboratório (seção 5) |
| Tabelas de negócio com RLS | Não existiam nesta entrega. Todas as criadas depois têm esta forma ([provas de isolamento](ISOLATION_ASSURANCE.md)) |
| Validação do tenant da rota contra a membership | **Implementada** (`ISO-06`, [resolução do tenant](TENANT_ACCESS_RESOLUTION.md)) |
| Funções de lookup antes do contexto | `ISO-03`: mecanismo, verificação e funções de produção implementados ([lookup restrito](RESTRICTED_MEMBERSHIP_LOOKUP.md)) |
| Tabelas globais (`identities`, `plans`, ...) | `ISO-04` ([classificação](GLOBAL_TABLES.md)) |
| Suíte adversarial sobre as tabelas reais | `ISO-05` |

**O RLS não autoriza ninguém.** Ele garante que uma transação aberta para a organização A não
enxergue nem altere dados de B. Quem decide se o usuário pode agir em A é a aplicação: o Tenant
Resolver (`ISO-06`) e a autorização do use case (`ACC-01`). Ter um `TenantContext` não prova
autorização ([contexto por transação](TENANT_TRANSACTION_CONTEXT.md), seção 2.3).

## 2. A forma obrigatória

Todo changeset que cria uma tabela com `tenant_id` segue este modelo, no mesmo changeset:

```sql
create table projects (
  tenant_id  uuid        not null,
  id         uuid        not null,
  name       text        not null,
  primary key (tenant_id, id),
  foreign key (tenant_id) references tenants (id)
);
-- Every index that serves tenant queries starts with tenant_id.
create index projects_by_name on projects (tenant_id, name);

alter table projects enable row level security;
alter table projects force row level security;

create policy projects_tenant_isolation on projects
  for all
  to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

grant select, insert, update, delete on projects to nexus_app;
```

Por que cada linha existe:

| Elemento | O que impede |
|---|---|
| `enable row level security` | Sem ele as policies são ignoradas e toda linha é visível |
| `force row level security` | Sem ele a dona da tabela fica isenta das policies |
| `to nexus_app` | Policy para `PUBLIC` vale para qualquer role do cluster |
| `using` | Define o que se lê, altera e remove: linhas de outro tenant simplesmente não existem |
| `with check` explícito | Define o que se grava: impede inserir para outro tenant e mover uma linha para outro tenant. O PostgreSQL reaproveitaria o `USING`, mas a forma explícita é exigida para não depender dessa regra implícita |
| `nullif(current_setting('app.tenant_id', true), '')` | Sem contexto o parâmetro é `NULL` (sessão nova) ou `''` (depois de uma transação); os dois viram `NULL`, a comparação nunca é verdadeira, e nada é visível nem gravável. Valor malformado falha o cast e o comando |
| `tenant_id uuid not null` à frente da chave | Linha sem tenant não pertence a ninguém; chave composta permite FKs compostas |
| FK composta `(tenant_id, parent_id)` | A verificação de FK roda com os direitos da dona e **ignora o RLS**: uma FK só em `id` deixaria um filho de A apontar para um pai de B |
| Só `select, insert, update, delete` | `TRUNCATE` **não passa pelo RLS** e apagaria todos os tenants; `TRIGGER`, `REFERENCES` e `MAINTAIN` não fazem parte do trabalho da aplicação |
| Índices começando por `tenant_id` | O predicado da policy vira condição de índice (seção 5) |

Também valem para o schema da aplicação:

- **Views** acessíveis à runtime precisam de `with (security_invoker = true)`. Sem isso a view roda
  com os privilégios da dona e ignora o RLS de quem consulta.
- **Materialized views e foreign tables** não aceitam RLS e não podem ser lidas pela runtime.
- **Funções `SECURITY DEFINER`** não podem ser executáveis pela runtime em `public`; as de lookup
  ficam no schema `lookup` e têm verificação própria ([lookup restrito](RESTRICTED_MEMBERSHIP_LOOKUP.md)).
- **Tabelas sem `tenant_id`** precisam ser declaradas globais, com justificativa (`ISO-04`).

## 3. Como o build exige a forma

`TenantIsolationCatalogIntegrationTest` sobe a aplicação (o que aplica todos os changesets com a
role de migrations) e lê o catálogo do schema `public` com `TenantIsolationCatalog`. Qualquer
desvio é uma falha de build, mesmo que nenhum teste funcional perceba:

| Regra (`TenantIsolationCatalog.Rule`) | Desvio que reprova |
|---|---|
| `RLS_NOT_ENABLED`, `RLS_NOT_FORCED` | Falta `ENABLE` ou `FORCE` |
| `OWNER_NOT_MIGRATION_ROLE` | Dona diferente de `nexus_migrator` |
| `TENANT_ID_NULLABLE`, `TENANT_ID_NOT_UUID` | Coluna do tenant anulável ou de outro tipo |
| `PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID` | Chave primária que não começa por `tenant_id` |
| `MISSING_TENANT_POLICY` | Nenhuma policy para a runtime |
| `NON_CANONICAL_TENANT_POLICY` | Policy permissiva que alcança a runtime e não é exatamente a canônica, para todo comando, com `USING` e `WITH CHECK` |
| `POLICY_FOR_UNEXPECTED_ROLE` | Policy para outra role, exceto a leitura do `nexus_lookup` declarada em `ApprovedLookupAccess` (`ISO-03`) e as das donas das funções de operador, em `ApprovedOperatorAccess` (`ORG-04`, `PAY-06`) |
| `RUNTIME_PRIVILEGE_NOT_ALLOWED` | `TRUNCATE`, `TRIGGER`, `REFERENCES` ou `MAINTAIN` para a runtime |
| `PRIVILEGE_GRANTED_TO_PUBLIC`, `PRIVILEGE_FOR_UNEXPECTED_ROLE` | Privilégio para `PUBLIC` ou para outra role (exceto os privilégios por coluna que essas duas declarações aprovam) |
| `FOREIGN_KEY_WITHOUT_TENANT_ID` | FK para tabela por tenant que não pareia `tenant_id` |
| `UNDECLARED_GLOBAL_TABLE` | Tabela sem `tenant_id` não declarada global |
| `RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING` | Runtime com acesso às tabelas do Liquibase |
| `VIEW_WITHOUT_SECURITY_INVOKER` | View legível pela runtime sem `security_invoker` |
| `UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME` | Materialized view ou foreign table legível pela runtime |
| `SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME` | Função `SECURITY DEFINER` executável pela runtime |

A expressão é comparada na forma em que o PostgreSQL 17 a armazena,
`(tenant_id = (NULLIF(current_setting('app.tenant_id'::text, true), ''::text))::uuid)`, e não no
texto do changeset: a formatação do SQL não altera o resultado.

**Por que confiar na verificação:** o mesmo teste cria, num schema de fixtures, uma relação
quebrada por regra e exige que cada uma seja acusada **exatamente** pela sua regra, e que as
relações conformes não sejam acusadas. Desligar a regra de `FORCE` no verificador, de propósito,
fez esse teste falhar.

Outro teste impede que relações fiquem fora do alcance da verificação: fora de `public`, só os
schemas de fixtures que os próprios testes criaram, nome por nome, podem ter tabelas ou views.

## 4. O que está provado

`TenantRowLevelSecurityIntegrationTest`: duas organizações sintéticas, A e B, cada uma com pais e
filhos; o `JdbcTenantTransactionRunner` de produção; pool Hikari da role `nexus_app`; tabelas na
forma da seção 2, conferidas pelo próprio verificador. O pool tem **uma** conexão: toda
transação de um teste reutiliza a mesma sessão física do PostgreSQL.

| Cenário | Resultado esperado e verificado | Teste |
|---|---|---|
| A e B leem os próprios registros | A vê exatamente seus dois pais e seu filho; B, seu pai e seu filho | `eachOrganisationSeesExactlyItsOwnRows` |
| A não lê B, nem B lê A | Os registros do outro não aparecem, mesmo procurados pelo `id` | o mesmo, e `statementsWithoutTenantFilterAreStillRestrictedByTheDatabase` |
| A insere registro de B | Erro 42501 (`WITH CHECK`); A grava normalmente para si; B inalterado | `aRowCanBeWrittenForTheOwnOrganisationOnlyAndNeverForAnother` |
| A altera ou exclui registros de B | **0 linhas afetadas, sem erro**; B inalterado | `updatesAndDeletesAimedAtAnotherOrganisationAffectNoRow` |
| A transforma registro próprio em registro de B | Erro 42501; o registro continua de A | `anOwnRowCannotBeMovedToAnotherOrganisation` |
| Sem contexto, leitura | 0 linhas, com as duas organizações comprovadamente populadas | `withoutTenantContextNothingIsVisible` |
| Sem contexto, gravação | Erro 42501 | `withoutTenantContextNothingCanBeWritten` |
| Tenant malformado | Erro 22P02: falha o comando, não vira "sem tenant" | `aMalformedTenantValueFailsTheStatement` |
| Rollback | Mesma sessão física; nenhum tenant restante; nada do que foi desfeito persiste | `aRollbackLeavesNoTenantAndNoRowsBehind` |
| Uma sessão serve A, B e A | Mesmo `pg_backend_pid`; cada um vê só o seu | `oneSessionServingAThenBThenAShowsEachOnlyItsOwnRows` |
| Concorrência | Duas organizações, pool de duas conexões, barreira dentro das transações, 25 rodadas: nenhuma leitura com linha alheia; cada uma termina com exatamente 25 linhas | `concurrentOrganisationsKeepTheirRowsApart` |
| Exceção numa operação | Chave duplicada aborta a transação; a seguinte, de B, na mesma sessão, vê só B | `aFailedOperationDoesNotWeakenTheNextOne` |
| Consultas sem filtro de tenant | Contagens e buscas por `id` limitadas pelo banco | `statementsWithoutTenantFilterAreStillRestrictedByTheDatabase` |
| Role de runtime | `current_user = nexus_app`; desligar RLS, tirar `FORCE`, remover policy, `TRUNCATE` e `SET ROLE nexus_migrator`: todos 42501 | `theRuntimeRoleCannotSwitchOffOrBypassTheProtection` |
| Policies e privilégios depois das migrations | Schema migrado e fixtures sem nenhuma violação | `theMigratedApplicationSchemaConformsToTheTenantIsolationBaseline`, `fixturesFollowTheBaseline` |
| FK composta | Filho de A apontando para pai de B: erro 23503 | `aChildCannotReferenceAParentOfAnotherOrganisation` |
| Troca de tenant na mesma transação | Recusada pelo runner, transação condenada | `ISO-01`: `aNestedCallOfAnotherTenantFailsAndDoomsTheWholeTransaction` |

Duas respostas são diferentes de propósito. Um comando dirigido a linhas de outro tenant afeta
zero linhas e não gera erro, porque de dentro de A essas linhas não existem. Um comando que
gravaria uma linha fora do tenant corrente falha com 42501.

**Os testes não passam por bloquear tudo.** Cada cenário negativo vem acompanhado de leituras
positivas exatas das duas organizações. Verificado por mutação: com a policy trocada por
`USING (true) WITH CHECK (true)`, 13 dos 15 cenários falharam; com a FK só em `id`, o cenário da
FK falhou.

## 5. Plano de execução (laboratório)

`TenantPolicyQueryPlanIntegrationTest`: 50 organizações × 400 linhas (20.000), estatísticas
coletadas, consultas como `nexus_app` dentro de uma transação de tenant, PostgreSQL 17.12 em
container. Os números são de uma execução, não metas nem medições de produção.

| Consulta (sem filtro de tenant no SQL) | Plano observado |
|---|---|
| `select count(*) from item` | `Bitmap Index Scan` com `Index Cond: (tenant_id = (NULLIF(current_setting(...))))::uuid)`; 400 linhas lidas de 20.000; 10 buffers; execução 0,13 ms |
| `select id from item where parent_id = ?` | `Index Scan using item_parent` com `tenant_id` e `parent_id` na condição; 40 linhas; 8 buffers; execução 0,04 ms |

O teste exige o uso de índice com o predicado do tenant: uma função volátil na policy ou um
índice sem `tenant_id` na frente fariam toda consulta varrer todos os tenants, e o teste falharia.

Não medido: o custo do `set_config` por transação isolado do resto, e o comportamento com volume
e concorrência de produção. Essas medições ficam com a suíte adversarial e de performance
(`ISO-05`, `VAL-02`).

## 6. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Banco por organização | Custo operacional linear no número de clientes: provisionamento, migrations, backup e conexões por banco. Inviável para um SaaS com plano gratuito ([ADR-002](../adr/ADR-002-shared-database-row-level-security.md)) |
| Schema por organização | Mesmo problema de migrations e de catálogo crescendo com os clientes; o pool não sabe o schema de cada requisição |
| Só filtro `where tenant_id = ?` na aplicação | Uma consulta esquecida vaza dados; o filtro continua obrigatório nos repositórios, mas o RLS é a barreira que não depende de quem escreveu a consulta |
| Policy por comando (`for select`, `for insert`, ...) | Mais pontos para divergir; a forma `for all` com `USING` e `WITH CHECK` iguais cobre os quatro comandos e é a única aceita pela verificação |
| Uma função ou procedure que aplica o RLS a uma tabela | SQL dinâmico no caminho de segurança, executado pela role de migrations; a verificação de catálogo dá a mesma garantia sem código privilegiado |
| Event trigger que recusa tabela sem RLS | Exige superusuário para ser criado; a role de migrations não o é, por desenho |

## 7. Trade-offs aceitos

- **Um comando a mais por transação** (`set_config`), custo isolado não medido.
- **Policies não escondem a existência de constraints.** Uma chave duplicada de outro tenant em
  coluna com unicidade global seria detectável. Por isso a unicidade de negócio é por tenant
  (`unique (tenant_id, ...)`); unicidade global só onde o negócio exige (slug da organização).
- **Rigidez:** as únicas exceções aceitas são a leitura do `nexus_lookup` (`ISO-03`), declarada em
  `ApprovedLookupAccess` com policy `FOR SELECT` só para ela, e o acesso das donas das funções de
  operador, `nexus_lifecycle` e `nexus_payment_operations` (`ORG-04`, `PAY-06`), declarado em
  `ApprovedOperatorAccess`; as duas, objeto por objeto e coluna por coluna. Qualquer outra policy ou
  privilégio diferente exige mudar a verificação com testes
  próprios. É intencional: exceções ao isolamento passam por revisão.
- **Economia do banco compartilhado é hipótese, não resultado.** Um único PostgreSQL com RLS tende
  a reduzir o custo marginal de uma organização nova e simplifica o provisionamento (nenhum banco
  ou schema por cliente). Isso **não** significa custo constante por cliente: o custo real depende
  do volume de dados, da carga e da concorrência de cada organização, da observabilidade e da
  operação. Nada disso foi medido; a hipótese é acompanhada em
  [hipóteses e métricas](../product/HYPOTHESES_AND_METRICS.md) (custo por tenant).
- **Fixtures fora de `public`:** criar o schema de fixtures exige o superusuário do container de
  teste, porque a role de migrations não tem `CREATE` no banco. O superusuário só cria o schema e o
  entrega à role de migrations; as tabelas são criadas por ela.

## 8. O que quebra se alguém mudar

| Mudança | Consequência | O que falha |
|---|---|---|
| Tirar `FORCE` de uma tabela | A dona deixa de ser filtrada | Verificação de catálogo |
| Criar policy permissiva extra (`using (true)`) | Todos os tenants visíveis | Verificação de catálogo; 13 cenários (mutação) |
| Escrever a policy sem `nullif` | Depois da primeira transação, toda consulta sem contexto falha com erro em vez de devolver zero linhas | Verificação de catálogo |
| FK só em `id` | Associação entre tenants | Verificação de catálogo; cenário da FK |
| `grant truncate` à runtime | Apagar todos os tenants de uma vez | Verificação de catálogo |
| View sem `security_invoker` | Leitura de todos os tenants pela view | Verificação de catálogo |
| Índice sem `tenant_id` na frente | Varredura de todos os tenants | Teste de plano |
| Conceder `BYPASSRLS`, superusuário ou propriedade à runtime | RLS sem efeito | `DatabaseFoundationIntegrationTest`; cenário de role |

## 9. Como os próximos módulos aplicam

1. Copiar o modelo da seção 2 no changeset que cria a tabela, com chave e FKs compostas.
2. Repositório recebe `TenantId`, chama `TenantTransactionGuard.requireActive(tenantId)` e ainda
   filtra por `tenant_id`; o RLS é a terceira barreira, não a única.
3. Rodar `./gradlew :backend:integrationTest`: a verificação de catálogo aponta qualquer desvio.
4. Acrescentar a tabela à suíte adversarial de `ISO-05`.
5. Tabela sem `tenant_id`: declarar em `GlobalTableDeclaration.APPLICATION`, com a
   justificativa e as policies próprias exigidas pelo `ISO-04`.
6. A única exceção é a raiz do tenant, `tenants` (`ORG-01`): a mesma policy canônica aplicada a
   `id`, aceita pelo verificador só por declaração nominal (`TenantRootDeclaration.APPLICATION`),
   com os grants exatos da runtime. Nenhuma outra tabela pode usar essa forma
   ([organização](ORGANIZATION.md), seção 4).
