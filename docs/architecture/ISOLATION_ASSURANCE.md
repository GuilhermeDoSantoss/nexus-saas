# Garantia de isolamento: inventário, cenários e planos (`ISO-04`, `ISO-05`)

> **English summary.** What every persistent object is, who may touch it, and the proof that one
> organization never reaches another's data. The inventory of the migrated database classifies each
> object (tenant-scoped, tenant root, global, lookup, migration bookkeeping); a new integration test
> pins the *effective* privileges of `nexus_app`, `nexus_lookup` and `PUBLIC` (direct, per column,
> inherited) against a written list, in both directions. A use-case-level scenario (organizations
> A, B and a suspended C; an owner of A who is a member of B, an owner of B, a removed member, a
> person with no organization) pairs every refusal with the same person's legitimate access. The
> runtime statements on the tables that exist were measured with `EXPLAIN (ANALYZE, BUFFERS)` as the
> runtime role, inside a tenant transaction, over organizations of different sizes: none examines a
> row of another organization. Invitations and service principals join when they exist.

**Estado:** em revisão (PR desta entrega). Medido em 2026-12-23 sobre a `main` em `8a4881f`,
PostgreSQL 17.12 (Testcontainers, Alpine) e o mesmo banco do `compose.yaml`.

## 1. Inventário do banco migrado (`ISO-04`)

Obtido do catálogo do PostgreSQL depois das 22 migrations (`pg_class`, `pg_attribute.attacl`,
`pg_proc`, `pg_namespace`, `pg_policies`, `pg_auth_members`). Dona de todos os objetos de dados:
`nexus_migrator`; das funções de lookup: `nexus_lookup`.

| Objeto | Módulo | Classificação | RLS | Runtime (`nexus_app`) | Lookup (`nexus_lookup`) | Policies |
|---|---|---|---|---|---|---|
| `tenants` | `organizations` | Raiz do tenant (policy pela própria chave) | `ENABLE` + `FORCE` | `SELECT`; `INSERT (id, slug, name)`; `UPDATE (name, version)` | `SELECT (id, status, name, slug)` | `tenants_tenant_isolation` (runtime), `tenants_lookup_read` |
| `memberships` | `organizations` | Tenant-scoped | `ENABLE` + `FORCE` | `SELECT`; `INSERT (tenant_id, identity_id, role)`; `UPDATE (role, status)` | `SELECT (tenant_id, identity_id, role, status)` | `memberships_tenant_isolation`, `memberships_lookup_read` |
| `identities` | `organizations` | Global | `ENABLE` + `FORCE` | só `INSERT (id, issuer, subject)` | `SELECT (id, issuer, subject, display_name)` | `identities_runtime_registration`, `identities_lookup_read`; da role de escrita (ADR-015): `identities_profile_writer_read`, `identities_profile_writer_update` |
| `provisioning_requests` | `organizations` | Global (`GOV-24`) | `ENABLE` + `FORCE` | só `INSERT` das cinco colunas | `SELECT` das cinco colunas | `provisioning_requests_runtime_registration`, `provisioning_requests_lookup_read` |
| `plans` | `entitlements` | Global, exceção nominal de leitura (`GOV-24`) | `ENABLE` + `FORCE` | `SELECT (code, active_project_limit, requires_payment)` | — | `plans_catalog_read` |
| `invitations` | `organizations` | Tenant-scoped (`ACC-03`) | `ENABLE` + `FORCE` | `SELECT` de todas as colunas **menos `token_hash`**; `INSERT (tenant_id, id, email, role, token_hash, created_at, expires_at, invited_by)`; `UPDATE (status, accepted_by)` (`ACC-04`); sem `DELETE` | `SELECT (tenant_id, id, token_hash)`, só pela função do aceite (`ACC-04`) | `invitations_tenant_isolation`, `invitations_lookup_read`; trigger `invitations_guard_transition` (só `PENDING` muda, só para estado terminal) |
| `service_principal_links` | `organizations` | Tenant-scoped (`IAM-05`, ADR-016) | `ENABLE` + `FORCE` | **nenhum** privilégio; só `EXECUTE` da função de lookup | `SELECT (tenant_id, issuer, subject, status)` | `service_principal_links_tenant_isolation` (canônica, sem efeito sem privilégio), `service_principal_links_lookup_read`; índice único parcial: um vínculo ativo por principal |
| `subscriptions` | `entitlements` | Tenant-scoped | `ENABLE` + `FORCE` | só `INSERT (tenant_id, id, plan_code)` | — | `subscriptions_tenant_isolation` |
| `usage` | `entitlements` | Tenant-scoped | `ENABLE` + `FORCE` | só `INSERT (tenant_id)` | — | `usage_tenant_isolation` |
| `audit_events` | `audit` | Tenant-scoped, append-only | `ENABLE` + `FORCE` | `INSERT` das nove colunas gravadas e `SELECT` das nove exibidas, sem `correlation_id` (`AUD-03`) | — | `audit_events_tenant_isolation`; trigger `audit_events_reject_change` |
| `databasechangelog`, `databasechangeloglock` | Liquibase | Infraestrutura de migrations | — | nada | `SELECT (id, author)` de `databasechangelog`, só pela função `lookup.missing_changesets` (`GOV-36`); `SELECT (locked)` de `databasechangeloglock`, só pela função `lookup.migration_lock_held` (`OBS-07`) | — |
| Schema `public` | — | — | — | `USAGE` | `USAGE` | — |
| Schema `lookup` | `shared` (ADR-013) | Funções restritas | — | `USAGE` | — | — |
| Schema `identity_profile` | `organizations` (ADR-015) | Função de escrita do nome de exibição | — | `USAGE` | — | — |
| `lookup.identity_of_principal`, `memberships_of_principal`, `organizations_of_principal`, `provisioning_result`, `display_names`, `service_principal_link`, `invitation_by_token_hash` | `organizations` | Lookup restrito (`SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo) | — | `EXECUTE` | dona | — |
| `lookup.missing_changesets(text[])` | `bootstrap` (`GOV-36`, [ADR-018](../adr/ADR-018-separate-migration-job.md)) | Lookup restrito (`SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo): devolve, dos identificadores `id::author` que a aplicação informa, os que não estão aplicados; permite à aplicação recusar iniciar sobre um schema atrasado sem ler o histórico | — | `EXECUTE` | dona | — |
| `lookup.migration_lock_held()` | `bootstrap` (`OBS-07`) | Lookup restrito: devolve um booleano, se o lock de migração está tomado, para a métrica `nexus_migration_lock_held`; não diz quem o tomou nem quando | — | `EXECUTE` | dona | — |
| `identity_profile.record_display_name` | `organizations` | Escrita restrita (`SECURITY DEFINER`, `VOLATILE`, `search_path` fixo, retorno `void`); dona `nexus_profile_writer`, que só lê `issuer`, `subject`, `display_name` e só altera `display_name` | — | `EXECUTE` | — | — |
| `change_organization_status`, `organization_lifecycle_status`, `organization_lifecycle_history` | `organizations` (`ORG-04`, `GOV-35`) | Ciclo de vida (`SECURITY DEFINER`, `search_path` fixo); dona `nexus_lifecycle`, com privilégios por coluna e políticas presas a `app.tenant_id`; o operador é o login da sessão (`session_user`) | — | nada | nada | — |
| `audit_events_reject_change()`, `memberships_stamp_revocation()` | `audit`, `organizations` | Funções de trigger | — | nada (`EXECUTE` só da dona) | nada | — |

Roles: `nexus_app` e `nexus_migrator` com login; `nexus_lookup`, `nexus_profile_writer`,
`nexus_lifecycle` e `nexus_platform_operator` sem login; nenhuma com `SUPERUSER`, `BYPASSRLS`,
`CREATEROLE` ou `CREATEDB`. Filiações: `nexus_migrator` pode assumir `nexus_lookup`,
`nexus_profile_writer` e `nexus_lifecycle` (`SET`, sem `INHERIT`, sem `ADMIN`), para criar as
funções e entregá-las; o login individual de cada operador da plataforma pertence a
`nexus_platform_operator`, único com `EXECUTE` nas funções de ciclo de vida (`GOV-35`,
`LifecycleAccessCatalogIntegrationTest`). `PUBLIC` não tem nenhum
privilégio em objeto da aplicação, nem `CONNECT` no banco.

**Como o build exige isso.** As regras por objeto continuam nos verificadores de catálogo
(`TenantIsolationCatalog`, 21 regras; `GlobalTableCatalog`, 7; `RestrictedLookupCatalog`, 16). O
novo `EffectivePrivilegeInventoryIntegrationTest` pergunta ao PostgreSQL o privilégio **efetivo**
(`has_table_privilege`, `has_column_privilege`, `has_function_privilege`, `has_schema_privilege`)
de `nexus_app`, `nexus_lookup` e `PUBLIC` em cada tabela, coluna, função e schema da aplicação, e
compara com a lista escrita, nos dois sentidos. Um privilégio ganho por qualquer caminho (grant a
`PUBLIC`, filiação de role, grant esquecido em migration) reprova o build mesmo que escape de uma
declaração. Mutação verificada: `GRANT SELECT (idempotency_key) ON provisioning_requests TO
nexus_app` acrescentado a uma migration reprovou 2 dos 3 testes; arquivo restaurado.

**Garantias conferidas:** a runtime não lê identidades, registros de idempotência nem a trilha de
auditoria; `plans` só tem a leitura nominal aprovada; `tenants` mantém a regra nominal (policy pelo
próprio `id`); nenhum privilégio para `PUBLIC`; funções de lookup executáveis só pela runtime e pela
dona.

**Nome de exibição (`GOV-27`):** classificado acima; o inventário efetivo passou a cobrir a role
`nexus_profile_writer` e o schema `identity_profile`. **Convites (`ACC-03`):** classificados acima;
o inventário efetivo lista 18 privilégios novos da runtime, e `token_hash` aparece só com `INSERT`.
**Vínculos de service principal (`IAM-05`):** classificados acima; o inventário efetivo lista só
`EXECUTE` da função para a runtime e quatro colunas para o lookup. **Pendente no `ISO-04`:**
objetos que ainda não existem, classificados quando forem criados pelas entregas donas: `projects`
e `tasks`.

## 2. Cenários de isolamento (`ISO-05`)

Cenário por casos de uso reais (`MultiOrganizationIsolationScenarioIntegrationTest`): Ana é OWNER
de A (que provisionou) e MEMBER de B; Bruno é OWNER de B; Carla foi removida de A pela Ana, pelo
caso de uso de administração de membros; Davi não tem organização; C, de Ana, está suspensa. Cada
recusa tem um controle positivo da mesma pessoa em outra organização.

| # | Garantia | Prova |
|---|---|---|
| 1 | A não lê dados de B | Cenário: `theOwnerOfAAdministersAAndIsOnlyAMemberInB`, `peopleWithoutAMembershipCannotEvenConfirmThatAnOrganizationExists`; SQL: `BusinessTablesIsolationIntegrationTest.aCannotReadBByIdentifier` |
| 2 | A não altera dados de B | Cenário: papel, remoção e nome em B recusados para a OWNER de A; SQL: `aCannotChangeOrRemoveBsRows`, `aChangesNoneOfBsMembershipsWithTheRoleAndStatusPrivilege` |
| 3 | A não exclui dados de B | SQL: `aCannotChangeOrRemoveBsRows` (sem `DELETE` em nenhuma tabela; policy) |
| 4 | A não associa recursos a B | SQL: `aCannotAttachAnythingToB` (seis tabelas, `42501`) |
| 5 | OWNER de A sem privilégio administrativo em B | Cenário: `theOwnerOfAAdministersAAndIsOnlyAMemberInB` (lista, papel, remoção e nome recusados em B; os mesmos aceitos em A) |
| 6 | Membership revogada não autoriza | Cenário: `aRevokedMembershipAuthorizesNothing` (Carla resolvia A antes da remoção) |
| 7 | Organização suspensa segue `GOV-15` | Cenário: `aSuspendedOrganizationCannotBeOpenedWhileTheOthersWork`; listagem com status |
| 8 | Sem contexto, nada | SQL: `withoutAContextNothingIsVisibleOrWritable` |
| 9 | Reutilização de conexão | SQL: pool de uma conexão em toda a `BusinessTablesIsolationIntegrationTest` |
| 10 | Rollback não contamina | SQL: `aRolledBackTransactionDoesNotContaminateTheNext` |
| 11 | A → B → A | SQL: `switchingOrganizationsOnTheSameConnectionLeavesNothingBehind`; HTTP: `oneSessionMovesBetweenOrganizationsByRouteOnly` |
| 12 | Operações concorrentes isoladas | Cenário: `concurrentReadsOfDifferentOrganizationsNeverCross` (80 leituras em 8 threads); `OrganizationWorkspaceIntegrationTest.concurrentReadsOfDifferentOrganizationsNeverCross` |
| 13 | Duas abas independentes | HTTP: `twoTabsOfTheSameSessionReadDifferentOrganizationsAtTheSameTime` |
| 14 | Auditoria isolada | Cenário: `entitlementsAndAuditStayWithTheirOrganization`; SQL: inserção em B recusada |
| 15 | Idempotência não revela dado alheio | Cenário: `anIdempotencyKeyIsScopedToThePersonWhoSentIt`; SQL: `anIdentityReachesOnlyWhatItsMembershipsGrant` |
| 16 | Assinatura e consumo não cruzam | Cenário: uma assinatura e um contador por organização; SQL: inserção e alteração em B recusadas |
| 17 | Configuração não atravessa tenants | Cenário: nome de B recusado para a OWNER de A; SQL: `aRenamesNoneOfBsOrganizationWithTheSettingsPrivilege`; ORG-03: `anOrganizationSuspendedDuringTheRenameIsNotRenamed` |
| 18 | Convites isolados | SQL: `InvitationsTableIntegrationTest` (A não lê, não anexa, não revoga nem exclui convites de B; sem contexto, nada; o hash não é legível); caso de uso: `InvitationIntegrationTest.anInvitationOfAnotherOrganizationIsNotFound`; HTTP: `aForeignUnknownOrMalformedInvitationIsNotFound` |
| 19 | Service principals isolados | Banco: `ServicePrincipalLinkIntegrationTest` (o vínculo responde só pela própria organização, emissor e sujeito; revogação vale na consulta seguinte; um vínculo ativo por principal; runtime sem privilégio na tabela, `42501`); HTTP: `IntegrationAccessHttpIntegrationTest` (vinculado a A não alcança B; claim de tenant ignorada, inclusive "rota B, claim A"; suspensa `403`) |

Mutação verificada: MEMBER com permissão de listar membros na matriz reprovou o cenário; arquivo
restaurado.

## 3. Planos de execução (`ISO-05`)

`RuntimeQueryPlansIntegrationTest`: `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` como `nexus_app`, em
transação ligada à organização medida (política de RLS incluída), desfeita no fim; o lookup de
idempotência como `nexus_lookup`, a role que executa o corpo da função. Dataset: 1.000
organizações; uma com 2.000 membros (50 removidos), uma com 3, 298 com 20 (7.963 memberships); 1.000
registros de idempotência; 4.492 convites (3.000 na organização grande, 5 em cada média, 2 na
pequena); estatísticas coletadas.

As asserções não citam nós nem índices: limitam as linhas **examinadas** (produzidas mais removidas
por filtro) na tabela. Uma consulta de uma organização nunca examina linha de outra.

| Consulta (código real) | Plano medido | Examinadas / devolvidas | Buffers | Execução |
|---|---|---|---|---|
| Ler a organização (`ORG-03`) | Index Scan `tenants_pkey` | 1 / 1 | 5 hit | 0,088 ms |
| Renomear com versão (`ORG-03`) | ModifyTable ← Index Scan `tenants_pkey` | 1 / 1 | 55 hit | 0,534 ms |
| Colaboradores, organização grande (`ACC-02`) | Limit ← Index Scan `memberships_pkey` | 51 / 51 | 52 hit | 0,101 ms |
| Colaboradores, organização pequena | Sort ← Bitmap Heap Scan ← Bitmap Index Scan `memberships_pkey` | 3 / 3 | 6 hit | 0,089 ms |
| Histórico de removidos, organização grande | Sort ← Bitmap Heap Scan (status filtrado) | 2.000 / 50 | 45 hit | 0,343 ms |
| Catálogo de planos por código (`ENT-01`) | Index Scan `plans_pkey` | 1 / 1 | 2 hit | 0,054 ms |
| Lookup de idempotência (`ORG-02`), como `nexus_lookup` | Index Scan `provisioning_requests_pkey` | 1 / 1 | 3 hit | 0,085 ms |
| Convites, primeira página, organização grande (`ACC-03`) | Limit ← Index Scan `invitations_listing` | 51 / 51 | 4 hit | 0,127 ms |
| Convites, página depois do cursor | Limit ← Index Scan `invitations_listing` | 51 / 51 | 6 hit | 0,148 ms |
| Convites, organização pequena | Sort ← Bitmap Heap Scan ← Bitmap Index Scan `invitations_listing` | 2 / 2 | 9 hit | 0,153 ms |
| Liberar o endereço de um convite vencido | ModifyTable ← Index Scan `invitations_one_pending_per_email` | 1 / 0 | 94 hit | 1,422 ms |
| Aceite: convite pelo hash do token (`ACC-04`), como `nexus_lookup` | Index Scan `invitations_token_hash_key` | 1 / 1 | 3 hit | 0,071 ms |

Já medidos por testes anteriores, com o mesmo critério: lista de membros e lock da administração
(`MemberAdministrationQueryPlanIntegrationTest`), organizações da pessoa
(`OrganizationsOfPrincipalQueryPlanIntegrationTest`), memberships da identidade
(`RestrictedMembershipLookupQueryPlanIntegrationTest`), predicado da policy em índice
(`TenantPolicyQueryPlanIntegrationTest`).

**Leitura dos resultados.** O predicado de RLS (`tenant_id = current_setting(...)`) entra como
condição de índice nas chaves que começam por `tenant_id`; nenhuma consulta examina linhas de
outra organização. O histórico de removidos examina todas as memberships da organização (2.000) para
devolver 50: custo limitado à própria organização, medido em 0,34 ms; um índice por status só se
justificaria com organizações muito maiores, e não foi criado. Assinatura, consumo e auditoria não
têm leitura de runtime hoje (só inserção), por isso não há plano a medir.

**Limites:** laboratório em contêiner, cache quente, sem concorrência de carga; tempos não são SLA
nem previsão de produção. Projetos e tarefas entram quando existirem. O lookup do vínculo de
service principal é uma busca pela chave primária `(tenant_id, issuer, subject)`.
