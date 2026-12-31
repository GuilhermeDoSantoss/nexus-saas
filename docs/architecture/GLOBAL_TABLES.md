# Classificação das tabelas sem `tenant_id` (`ISO-04`)

> **Summary (EN):** Every relation of the application schema is either tenant-scoped (canonical
> policy on `tenant_id`) or declared global with its exact runtime access. This document lists
> every table of the data model that has no `tenant_id`, what each may expose, the access each
> role gets and the decisions behind it. All of them exist: `identities`, `plans`, `provisioning_requests` and `platform_operators` (`IAM-04`, `ENT-01`, `ORG-02`, `ORG-04`). `tenants` is the tenant root and has a named rule of its own.

## 1. Por que classificar antes de criar

Uma tabela sem `tenant_id` não recebe a policy canônica de `TENANT_ROW_LEVEL_SECURITY.md`. Se a
runtime puder ler uma tabela assim, lê **de todos os clientes**. Por isso a regra do build é:
nenhuma relação fica sem classificação, e nenhuma classificação é genérica.

| Mecanismo | O que impede | Onde |
|---|---|---|
| `UNDECLARED_GLOBAL_TABLE` | Tabela sem `tenant_id` e sem declaração | `TenantIsolationCatalog` |
| `GlobalTableDeclaration` | Tabela global sem finalidade escrita, grants exatos da runtime e policies exatas | Suporte de teste, revisado como código |
| `GlobalTableCatalog` (nos dois sentidos) | Privilégio ou policy fora da declaração; declaração sem o privilégio correspondente; tabela declarada ausente; RLS sem `ENABLE`/`FORCE`; dono diferente da role de migrations | `GlobalTableCatalogIntegrationTest` |
| Relações fora dos schemas verificados | Tabela ou view criada em outro schema, que escaparia de todas as verificações. A exceção é **o conjunto exato** de schemas de fixture criados pelos testes, nunca um padrão de nome | `TenantIsolationCatalogIntegrationTest` |
| `RELATION_IN_LOOKUP_SCHEMA` | Tabela no schema `lookup`, que só guarda funções | `RestrictedLookupCatalog` |
| `RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING` | Runtime lendo o histórico do Liquibase (`databasechangelog`, `databasechangeloglock`), as duas únicas tabelas aceitas pelo nome | `TenantIsolationCatalog` |

## 2. Matriz

Legenda: A = `nexus_app` (runtime), L = `nexus_lookup`, R = `nexus_migrator` (dona).

| Tabela | Estado | Classe | Finalidade e por que não tem `tenant_id` | Dono do dado | Dados | A pode | A não pode | L | Policies | Critério de aceite |
|---|---|---|---|---|---|---|---|---|---|---|
| `identities` | **Implementada** (`IAM-04`, em `main`) | Global | Uma pessoa participa de várias organizações; a identidade existe antes de qualquer tenant | `organizations` | `id`, `issuer`, `subject`, `created_at` e, desde o `GOV-27`, `display_name`. Sem e-mail | `INSERT (id, issuer, subject)`. O nome é gravado só por `identity_profile.record_display_name` ([ADR-015](../adr/ADR-015-display-name-writer.md)) | `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE`, `REFERENCES`, `TRIGGER` | `SELECT (id, issuer, subject, display_name)`, só pelas funções de lookup | `identities_runtime_registration` (`FOR INSERT TO nexus_app WITH CHECK (true)`); `identities_lookup_read` (`FOR SELECT TO nexus_lookup USING (true)`); as duas de `nexus_profile_writer`, dona da função que grava o nome | Declaração em `GlobalTableDeclaration.APPLICATION`; 10 testes de tabela e 10 de registro ([identidade global](GLOBAL_IDENTITY.md)) |
| `plans` | **Implementada** (`ENT-01`, em `main`) | Global, catálogo público | Catálogo único FREE e PRO controlado pelo backend; não pertence a nenhum cliente | `entitlements` | `code`, `active_project_limit`, `requires_payment` e, desde o `PAY-01`, `price_cents`, `currency` e `period_days`: o preço público do plano. Nenhum dado de cliente | `SELECT` dessas seis colunas | Qualquer escrita: o catálogo só muda por migration | Nenhum | `plans_catalog_read` (`FOR SELECT TO nexus_app USING (true)`): exceção **nominal** do ADR-014 | Declaração com finalidade; regra `GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL` reprova outra tabela global com leitura; conformidade do catálogo ([planos](ENTITLEMENTS.md)) |
| `provisioning_requests` | **Implementada** (`ORG-02`, em `main`) | Global, ligada à identidade | A chave de idempotência do provisionamento existe antes de existir o tenant | `organizations` | `identity_id`, `operation`, `idempotency_key`, `payload_hash` (SHA-256, sem nome nem slug), `organization_id`, `created_at`. Revela qual identidade criou qual organização | `INSERT` das cinco colunas, só com `organization_id` igual ao tenant da transação | `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE` | `SELECT` das cinco colunas, só por `lookup.provisioning_result` | `provisioning_requests_runtime_registration` (`FOR INSERT TO nexus_app WITH CHECK (organization_id = tenant da transação)`) e a leitura do papel de lookup | Declaração; regras do verificador de funções restritas; privacidade provada em PostgreSQL real ([provisionamento](ORGANIZATION_PROVISIONING.md)) |
| `tenants` | **Implementada** (`ORG-01`, em `main`) | **Raiz do tenant** (não é global) | A organização é o próprio tenant: a chave do tenant é `id`, não `tenant_id` | `organizations` | `id`, `slug`, `name`, `status`, `version`, `created_at` e, desde o `ORG-04`, `suspended_at` e `suspension_reason` | `SELECT` da própria organização; `INSERT (id, slug, name)` da organização do contexto; `UPDATE (name, version)` da própria (`ORG-03`) | Ler ou alterar outra organização; `UPDATE` de outra coluna, `DELETE`, `TRUNCATE`; escolher `status`, `version` ou `created_at` ao inserir | `SELECT (id, status, name, slug)`, só pelas funções de memberships e de organizações da pessoa, com a policy `tenants_lookup_read` (`FOR SELECT TO nexus_lookup USING (true)`) (`ORG-06`, [memberships](MEMBERSHIPS.md)) | `tenants_tenant_isolation`: canônica sobre `id`, `FOR ALL TO nexus_app`, `USING` e `WITH CHECK`; `tenants_lifecycle`: a mesma condição para `nexus_lifecycle`, dona das funções de suspensão (`ORG-04`) | Regra **nominal** no verificador (`TenantRootDeclaration`), 5 testes do verificador e 11 de isolamento como `nexus_app` ([organização](ORGANIZATION.md)) |

Tabelas de negócio com `tenant_id` (`memberships`, `invitations`, `subscriptions`, `usage`,
`projects`, `project_members`, `tasks`, `payments`, `payment_status_changes`, `payment_divergences`,
`payment_checks`, `payment_treatments`, `payment_notifications`, `payment_contradictions`,
`service_principal_links`, `organization_status_changes`, `audit_events`) seguem a forma canônica e não entram
nesta matriz. `platform_operators` (`GOV-35`) também é global: a aplicação não tem nenhum privilégio nela, e só a
leem as donas das funções de operador, `nexus_lifecycle` e, desde o `PAY-06`, `nexus_payment_operations`.

## 3. Decisões e pontos abertos

### 3.1 Acesso da runtime a `provisioning_requests` e `plans` (`GOV-24`, decidida)

**Decidida em 2026-12-21:** alternativa A para as duas tabelas
([ADR-014](../adr/ADR-014-runtime-access-to-planned-global-tables.md)). As duas tabelas foram
criadas depois, com as capacidades donas (`ORG-02` e `ENT-01`), que provaram os critérios do ADR.

| Tabela | Acesso aprovado da runtime | Proibido | Leitura antes do contexto |
|---|---|---|---|
| `provisioning_requests` (`ORG-02`) | Só `INSERT`, com policy `FOR INSERT TO nexus_app` | `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE`; qualquer leitura direta | Função de lookup restrita (receita do ADR-013), por identidade autenticada, operação e chave, devolvendo só a impressão digital do comando e a organização |
| `plans` (`ENT-01`) | Só `SELECT` das colunas do catálogo, com policy `FOR SELECT TO nexus_app USING (true)`: exceção **nominal**, declarada pelo nome da tabela | Qualquer escrita; dado de cliente, pessoal ou financeiro privado no catálogo | Não se aplica |

A exceção de `plans` não vale para nenhuma outra tabela global: o verificador a aceita só para a
tabela declarada.

### 3.2 `tenants` no verificador (implementado no `ORG-01`)

O verificador do `ISO-02` exige `tenant_id`. Sem ajuste, `tenants` seria reportada como global não
declarada. A correção é uma regra **nominal** e única (`TenantRootDeclaration.APPLICATION`):
`tenants` é a raiz, sua policy é a canônica aplicada a `id`, sua chave é exatamente `(id uuid)` e
os grants da runtime são exatamente os declarados. Outra tabela com a mesma forma continua
reportada como global não declarada, e declarar `tenants` também como global é uma violação. Uma
lista genérica de "tabelas especiais" esconderia a próxima tabela sem classificação. As regras e
os testes estão em [organização](ORGANIZATION.md), seção 4.2.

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
