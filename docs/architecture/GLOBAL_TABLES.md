# Classificação das tabelas sem `tenant_id` (`ISO-04`)

> **Summary (EN):** Every relation of the application schema is either tenant-scoped (canonical
> policy on `tenant_id`) or declared global with its exact runtime access. This document lists
> every table of the data model that has no `tenant_id`, what each may expose, the access each
> role gets, and what is still undecided. Only `identities` exists today. `plans` and
> `provisioning_requests` are classified here as contracts and are created by their own
> capabilities, not in advance. `tenants` is the tenant root and needs a named rule of its own.

## 1. Por que classificar antes de criar

Uma tabela sem `tenant_id` não recebe a policy canônica de `TENANT_ROW_LEVEL_SECURITY.md`. Se a
runtime puder ler uma tabela assim, lê **de todos os clientes**. Por isso a regra do build é:
nenhuma relação fica sem classificação, e nenhuma classificação é genérica.

| Mecanismo | O que impede | Onde |
|---|---|---|
| `UNDECLARED_GLOBAL_TABLE` | Tabela sem `tenant_id` e sem declaração | `TenantIsolationCatalog` |
| `GlobalTableDeclaration` | Tabela global sem finalidade escrita, grants exatos da runtime e policies exatas | Suporte de teste, revisado como código |
| `GlobalTableCatalog` (7 regras, nos dois sentidos) | Privilégio ou policy fora da declaração; declaração sem o privilégio correspondente; tabela declarada ausente; RLS sem `ENABLE`/`FORCE`; dono diferente da role de migrations | `GlobalTableCatalogIntegrationTest` |
| Relações fora dos schemas verificados | Tabela ou view criada em outro schema, que escaparia de todas as verificações. A exceção é **o conjunto exato** de schemas de fixture criados pelos testes, nunca um padrão de nome | `TenantIsolationCatalogIntegrationTest` |
| `RELATION_IN_LOOKUP_SCHEMA` | Tabela no schema `lookup`, que só guarda funções | `RestrictedLookupCatalog` |
| `RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING` | Runtime lendo o histórico do Liquibase (`databasechangelog`, `databasechangeloglock`), as duas únicas tabelas aceitas pelo nome | `TenantIsolationCatalog` |

## 2. Matriz

Legenda: A = `nexus_app` (runtime), L = `nexus_lookup`, R = `nexus_migrator` (dona).

| Tabela | Estado | Classe | Finalidade e por que não tem `tenant_id` | Dono do dado | Dados | A pode | A não pode | L | Policies | Critério de aceite |
|---|---|---|---|---|---|---|---|---|---|---|
| `identities` | **Implementada** (`IAM-04`, em `main`) | Global | Uma pessoa participa de várias organizações; a identidade existe antes de qualquer tenant | `organizations` | `id`, `issuer`, `subject`, `created_at`. Sem e-mail e sem nome | `INSERT (id, issuer, subject)` | `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE`, `REFERENCES`, `TRIGGER` | `SELECT (id, issuer, subject)`, só por `lookup.identity_of_principal` | `identities_runtime_registration` (`FOR INSERT TO nexus_app WITH CHECK (true)`); `identities_lookup_read` (`FOR SELECT TO nexus_lookup USING (true)`) | Declaração em `GlobalTableDeclaration.APPLICATION`; 10 testes de tabela e 10 de registro ([identidade global](GLOBAL_IDENTITY.md)) |
| `plans` | **Planejada** (`ENT-01`) | Global, catálogo público | Catálogo único FREE e PRO controlado pelo backend; não pertence a nenhum cliente | `entitlements` | `code`, `project_limit`, `price_cents`, `currency`, `period_days`. Nenhum dado de cliente | `SELECT` (proposta) | Qualquer escrita: o catálogo só muda por migration | Nenhum | Proposta: `FOR SELECT TO nexus_app USING (true)`, **exceção a decidir** (`GOV-24`) | Declaração com finalidade; teste de que a runtime não escreve; dado sem PII nem dado de tenant |
| `provisioning_requests` | **Planejada** (`ORG-02`) | Global, ligada à identidade | A chave de idempotência do provisionamento existe antes de existir o tenant | `organizations` | `identity_id`, `idempotency_key`, `payload_hash`, `tenant_id`, `created_at`. Revela qual identidade criou qual organização | `INSERT` | `SELECT` amplo, `UPDATE`, `DELETE`. **O modelo relacional prevê `SELECT` da runtime: contraria a regra das tabelas globais** | Depende de `GOV-24` | Depende de `GOV-24` | Uma identidade nunca lê a requisição de outra; prova em PostgreSQL real com duas identidades |
| `tenants` | **Planejada** (`ORG-01`) | **Raiz do tenant** (não é global) | A organização é o próprio tenant: a chave do tenant é `id`, não `tenant_id` | `organizations` | `id`, `slug`, `name`, `status`, `created_at`, `version` | Conforme a matriz de acesso, dentro do tenant | Ler ou alterar outra organização | `SELECT (id, status)`, só pela função de memberships ([lookup restrito](RESTRICTED_MEMBERSHIP_LOOKUP.md)) | Canônica sobre `id`: `id = current_setting('app.tenant_id', true)::uuid` | Regra **nominal** no verificador para esta única tabela; os 18 cenários de isolamento aplicados a ela |

Tabelas de negócio com `tenant_id` (`memberships`, `invitations`, `subscriptions`, `usage`,
`projects`, `project_members`, `tasks`, `payments`, `payment_events`, `audit_events`) seguem a
forma canônica e não entram nesta matriz.

## 3. Pontos abertos

### 3.1 Acesso da runtime a `provisioning_requests` e `plans` (`GOV-24`)

A guideline de banco proíbe `SELECT` amplo e `USING (true)` para a runtime numa tabela global,
porque o que ela lê ali é de todos os clientes. Duas tabelas planejadas não cabem nessa regra como
estão descritas:

| Tabela | Problema | Alternativas | Recomendação |
|---|---|---|---|
| `provisioning_requests` | Para repetir uma requisição idempotente, a runtime precisa encontrar a requisição anterior **da própria identidade**. Com `SELECT` amplo, um defeito ou uma injeção de SQL lê as requisições de todas as identidades, com o `tenant_id` que cada uma criou | **(a)** Mesmo padrão de `identities`: runtime só com `INSERT`; a resposta vem de uma função `lookup.provisioning_request_of_principal(issuer, subject, idempotency_key)` com a receita do ADR-013. **(b)** Contexto de identidade por transação (`app.identity_id`) e policy `USING (identity_id = current_setting('app.identity_id', true)::uuid)`: um segundo contexto transacional, com a mesma disciplina do `ISO-01`. **(c)** `SELECT` com filtro só na aplicação: descartada, é exatamente o que a regra proíbe | **(a)**: reutiliza um mecanismo aprovado, provado e verificado no build, sem criar um segundo contexto |
| `plans` | O catálogo é o mesmo para todos e não tem dado de cliente: `USING (true)` não revela nada que não seja público | **(a)** Exceção declarada: `SELECT` com `USING (true)`, justificada na finalidade da declaração e limitada a tabelas sem dado de cliente. **(b)** Catálogo fora do banco, em configuração: perde as FKs de `subscriptions` e `payments` para `plans` | **(a)**, com a guideline ajustada para dizer quando a exceção vale |

Até a decisão, nenhuma das duas tabelas é criada. Cada uma entra com a capacidade dona (`ENT-01` e
`ORG-02`), com a declaração e os testes na mesma entrega.

### 3.2 `tenants` no verificador

O verificador do `ISO-02` exige `tenant_id`. Sem ajuste, `tenants` seria reportada como global não
declarada. A correção, no `ORG-01`, é uma regra **nominal** e única: `tenants` é a raiz, sua policy
é a canônica aplicada a `id`, e nenhuma outra tabela pode usar a mesma exceção. Uma lista genérica
de "tabelas especiais" esconderia a próxima tabela sem classificação.

## 4. Como uma tabela sem `tenant_id` entra no schema

1. Escrever a finalidade e por que a tabela não pode ter `tenant_id`. Se puder ter, ela é
   tenant-scoped.
2. Declarar em `GlobalTableDeclaration.APPLICATION`, no mesmo PR, os grants exatos da runtime
   (inclusive por coluna) e as policies exatas.
3. `ENABLE` e `FORCE ROW LEVEL SECURITY`; dono `nexus_migrator`; nada para `PUBLIC`.
4. Leitura por outra role só pela receita do ADR-013 e declarada em `ApprovedLookupAccess`.
5. Testes em PostgreSQL real: o que a runtime pode, o que não pode e, se houver leitura, que uma
   identidade não alcança dados de outra.

O build reprova qualquer passo esquecido: a declaração sem a tabela, a tabela sem a declaração, o
privilégio a mais e o privilégio a menos.

## 5. Referências

- [ADR-002](../adr/ADR-002-shared-database-row-level-security.md) — tabelas globais
- [ADR-013](../adr/ADR-013-lookup-function-ownership.md) — funções de lookup
- [Identidade global](GLOBAL_IDENTITY.md)
- [Linha de base de RLS](TENANT_ROW_LEVEL_SECURITY.md)
- [Modelo relacional](data/relational-model.md), seção 3.1
- [Guideline de banco](../../.junie/guidelines_database.md), seção "Tabelas globais"
