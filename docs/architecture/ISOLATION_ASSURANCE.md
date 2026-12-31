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
> row of another organization. The payment tables joined on 2026-12-29 (`PAY-02`, `PAY-06`), and with
> them every table of the migrated schema is classified here. Since `PAY-06` three restricted
> functions list rows of several organizations: identifiers of payments that are due and of
> organizations whose paid period ended, for the application, and payments that wait for a person,
> which only the functions of a registered operator can execute.

**Estado:** consolidação na `main` desde 2026-12-23; tabelas de pagamento e atualização do inventário desde
2026-12-29 (`PAY-02`, PR 110; `PAY-06`); contradições do provedor desde 2026-12-31. Planos medidos de novo em 2026-12-29, PostgreSQL 17.12 (Testcontainers, Alpine), a
mesma versão do `compose.yaml`.

## 1. Inventário do banco migrado (`ISO-04`)

As vinte e duas tabelas da aplicação. Obtido do catálogo do PostgreSQL (`pg_class`, `pg_attribute.attacl`,
`pg_proc`, `pg_namespace`, `pg_policies`, `pg_auth_members`). Dona de todos os objetos de dados:
`nexus_migrator`; das funções de lookup: `nexus_lookup`.

| Objeto | Módulo | Classificação | RLS | Runtime (`nexus_app`) | Lookup (`nexus_lookup`) | Policies |
|---|---|---|---|---|---|---|
| `tenants` | `organizations` | Raiz do tenant (policy pela própria chave) | `ENABLE` + `FORCE` | `SELECT`; `INSERT (id, slug, name)`; `UPDATE (name, version)` | `SELECT (id, status, name, slug)` | `tenants_tenant_isolation` (runtime), `tenants_lookup_read`, `tenants_lifecycle` (dona das funções de suspensão, presa a `app.tenant_id`) |
| `memberships` | `organizations` | Tenant-scoped | `ENABLE` + `FORCE` | `SELECT`; `INSERT (tenant_id, identity_id, role)`; `UPDATE (role, status)` | `SELECT (tenant_id, identity_id, role, status)` | `memberships_tenant_isolation`, `memberships_lookup_read` |
| `identities` | `organizations` | Global | `ENABLE` + `FORCE` | só `INSERT (id, issuer, subject)` | `SELECT (id, issuer, subject, display_name)` | `identities_runtime_registration`, `identities_lookup_read`; da role de escrita (ADR-015): `identities_profile_writer_read`, `identities_profile_writer_update` |
| `provisioning_requests` | `organizations` | Global (`GOV-24`) | `ENABLE` + `FORCE` | só `INSERT` das cinco colunas | `SELECT` das cinco colunas | `provisioning_requests_runtime_registration`, `provisioning_requests_lookup_read` |
| `plans` | `entitlements` | Global, exceção nominal de leitura (`GOV-24`) | `ENABLE` + `FORCE` | `SELECT (code, active_project_limit, requires_payment, price_cents, currency, period_days)` | — | `plans_catalog_read` |
| `invitations` | `organizations` | Tenant-scoped (`ACC-03`) | `ENABLE` + `FORCE` | `SELECT` de todas as colunas **menos `token_hash`**; `INSERT (tenant_id, id, email, role, token_hash, created_at, expires_at, invited_by)`; `UPDATE (status, accepted_by)` (`ACC-04`); sem `DELETE` | `SELECT (tenant_id, id, token_hash)`, só pela função do aceite (`ACC-04`) | `invitations_tenant_isolation`, `invitations_lookup_read`; trigger `invitations_guard_transition` (só `PENDING` muda, só para estado terminal) |
| `service_principal_links` | `organizations` | Tenant-scoped (`IAM-05`, ADR-016) | `ENABLE` + `FORCE` | **nenhum** privilégio; só `EXECUTE` da função de lookup | `SELECT (tenant_id, issuer, subject, status)` | `service_principal_links_tenant_isolation` (canônica, sem efeito sem privilégio), `service_principal_links_lookup_read`; índice único parcial: um vínculo ativo por principal |
| `subscriptions` | `entitlements` | Tenant-scoped | `ENABLE` + `FORCE` | `SELECT (tenant_id, id, plan_code, status, starts_at, ends_at, expiration_recorded_at)`; `INSERT (tenant_id, id, plan_code, starts_at, ends_at, payment_id)`; `UPDATE (expiration_recorded_at)` (`PAY-06`) | `SELECT (tenant_id, status, ends_at, expiration_recorded_at)`, só para saber onde acabou um período sem registro | `subscriptions_tenant_isolation`, `subscriptions_lookup_read`; as de `nexus_payment_operations`, na linha das funções do operador |
| `usage` | `entitlements` | Tenant-scoped | `ENABLE` + `FORCE` | `SELECT (tenant_id, active_projects)`; `INSERT (tenant_id)`; `UPDATE (active_projects, updated_at)` | — | `usage_tenant_isolation` |
| `projects` | `projects` | Tenant-scoped (`PRJ-01`) | `ENABLE` + `FORCE` | `SELECT` das colunas da representação; `INSERT (tenant_id, id, name, description, created_by)`; `UPDATE (name, description, status)`; sem `DELETE` | — | `projects_tenant_isolation`; triggers `projects_stamp_revision`, `projects_stamp_archive` |
| `project_members` | `projects` | Tenant-scoped (`PRJ-05`) | `ENABLE` + `FORCE` | `SELECT`; `INSERT (tenant_id, project_id, identity_id)`; `DELETE`: a única tabela de que a aplicação apaga | — | `project_members_tenant_isolation` |
| `tasks` | `projects` | Tenant-scoped (`TSK-01`) | `ENABLE` + `FORCE` | `SELECT` das colunas da representação; `INSERT` sem estado, versão nem datas; `UPDATE (title, description, status, assignee_identity_id, due_date)`; sem `DELETE` | — | `tasks_tenant_isolation`; trigger `tasks_stamp_revision` |
| `payments` | `payments` | Tenant-scoped (`PAY-02`) | `ENABLE` + `FORCE` | `SELECT`; `INSERT` sem estado, referência, Copia e Cola, confirmação, versão nem datas; `UPDATE (status, provider_reference, pix_code, expires_at, confirmed_at)`; sem `DELETE` | `SELECT (tenant_id, id, status, created_at, expires_at)`, só pelas funções de pagamentos sem desfecho e a tratar (`PAY-06`); `(provider, provider_reference)`, só pelas duas que acham o pagamento de uma notificação (`PAY-05`) | `payments_tenant_isolation`, `payments_lookup_read`, `payments_operations`; triggers `payments_guard_change`, `payments_record_creation`, `payments_schedule_first_check`, `payments_record_status_change`, `payments_reject_delete`, `payments_reject_truncate` |
| `payment_status_changes` | `payments` | Tenant-scoped, append-only (`PAY-02`) | `ENABLE` + `FORCE` | só `INSERT`, e só pelo trigger de `payments` | — | `payment_status_changes_tenant_isolation`, `payment_status_changes_operations`; triggers que recusam escrita direta, alteração, remoção e `TRUNCATE` |
| `payment_divergences` | `payments` | Tenant-scoped, append-only (`PAY-02`) | `ENABLE` + `FORCE` | `INSERT`; `SELECT` do que o Proprietário vê, sem `provider_reference` (`PAY-10`) | `SELECT (tenant_id, id, payment_id, reason, detected_at)`, sem valor nem cobrança (`PAY-06`) | `payment_divergences_tenant_isolation`, `payment_divergences_operations_read`, `payment_divergences_lookup_read`; triggers que recusam alteração, remoção e `TRUNCATE` |
| `payment_checks` | `payments` | Tenant-scoped (`PAY-06`) | `ENABLE` + `FORCE` | `SELECT`; `INSERT (tenant_id, payment_id)`; `UPDATE (checked_at, next_check_at)`; lê a cobrança que um operador informou e não a escreve; sem `DELETE` | `SELECT (tenant_id, payment_id, next_check_at)`, só pela função que lista o que está vencido | `payment_checks_tenant_isolation`, `payment_checks_lookup_read`, `payment_checks_operations` |
| `payment_treatments` | `payments` | Tenant-scoped, append-only (`PAY-06`) | `ENABLE` + `FORCE` | `SELECT (tenant_id, payment_id, kind, divergence_id, contradiction_id, outcome, treated_at)` (`PAY-10`), sem o operador nem o chamado; nenhuma escrita: quem escreve é `nexus_payment_operations` | `SELECT (tenant_id, payment_id, kind, divergence_id, contradiction_id)`, só para saber o que falta tratar | `payment_treatments_tenant_isolation`, `payment_treatments_operations`, `payment_treatments_lookup_read`; triggers que recusam alteração, remoção e `TRUNCATE` |
| `payment_contradictions` | `payments` | Tenant-scoped, append-only (`PAY-06`, 2026-12-31) | `ENABLE` + `FORCE` | `INSERT (tenant_id, id, payment_id, answer)`; `SELECT (tenant_id, id, payment_id)`, para não registrar a mesma duas vezes: não lê o que o provedor respondeu nem quando | `SELECT (tenant_id, id, payment_id, detected_at)`, sem a resposta | `payment_contradictions_tenant_isolation`, `payment_contradictions_operations_read`, `payment_contradictions_lookup_read`; triggers que recusam alteração, remoção e `TRUNCATE` |
| `payment_notifications` | `payments` | Tenant-scoped (`PAY-05`) | `ENABLE` + `FORCE` | `SELECT`; `INSERT (tenant_id, payment_id, provider_reference)`; `UPDATE (received_at, answered_at)`; sem `DELETE` | — | `payment_notifications_tenant_isolation` |
| `organization_status_changes` | `organizations` | Tenant-scoped, append-only (`ORG-04`) | `ENABLE` + `FORCE` | nada; escrita e lida por `nexus_lifecycle` | — | `organization_status_changes_tenant_isolation`, `organization_status_changes_lifecycle`; triggers de recusa |
| `platform_operators` | `organizations` | Global (`GOV-35`) | `ENABLE` + `FORCE` | nada; lida por `nexus_lifecycle` e `nexus_payment_operations` | — | `platform_operators_lifecycle_read`, `platform_operators_lifecycle_lock`, `platform_operators_payment_operations_read`, `platform_operators_payment_operations_lock` |
| `audit_events` | `audit` | Tenant-scoped, append-only | `ENABLE` + `FORCE` | `INSERT` das nove colunas gravadas e `SELECT` das dez exibidas, sem `correlation_id` (`AUD-03`; `actor_kind` desde o `ORG-04`) | — | `audit_events_tenant_isolation`; só de inserção, para as donas das funções de operador: `audit_events_lifecycle_insert`, `audit_events_payment_operations_insert`; triggers `audit_events_reject_update_delete`, `audit_events_reject_truncate` |
| `databasechangelog`, `databasechangeloglock` | Liquibase | Infraestrutura de migrations | — | nada | `SELECT (id, author)` de `databasechangelog`, só pela função `lookup.missing_changesets` (`GOV-36`); `SELECT (locked)` de `databasechangeloglock`, só pela função `lookup.migration_lock_held` (`OBS-07`) | — |
| Schema `public` | — | — | — | `USAGE` | `USAGE` | — |
| Schema `lookup` | `shared` (ADR-013) | Funções restritas | — | `USAGE` | — | — |
| Schema `identity_profile` | `organizations` (ADR-015) | Função de escrita do nome de exibição | — | `USAGE` | — | — |
| `lookup.identity_of_principal`, `memberships_of_principal`, `organizations_of_principal`, `provisioning_result`, `display_names`, `service_principal_link`, `invitation_by_token_hash` | `organizations` | Lookup restrito (`SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo) | — | `EXECUTE` | dona | — |
| `lookup.missing_changesets(text[])` | `bootstrap` (`GOV-36`, [ADR-018](../adr/ADR-018-separate-migration-job.md)) | Lookup restrito (`SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo): devolve, dos identificadores `id::author` que a aplicação informa, os que não estão aplicados; permite à aplicação recusar iniciar sobre um schema atrasado sem ler o histórico | — | `EXECUTE` | dona | — |
| `lookup.migration_lock_held()` | `bootstrap` (`OBS-07`) | Lookup restrito: devolve um booleano, se o lock de migração está tomado, para a métrica `nexus_migration_lock_held`; não diz quem o tomou nem quando | — | `EXECUTE` | dona | — |
| `lookup.payments_to_check(integer)` | `payments` (`PAY-06`, emenda ao [ADR-013](../adr/ADR-013-lookup-function-ownership.md)) | Lookup restrito que **lista** linhas de várias organizações, um dos dois da aplicação: os identificadores dos pagamentos com a consulta vencida, no máximo 100, sem nenhum dado do pagamento | — | `EXECUTE` | dona | — |
| `lookup.expirations_to_record(integer)` | `entitlements` (`PAY-06`, mesma emenda) | O outro que lista: as organizações com um período PRO que acabou e não está na auditoria, no máximo 100, sem dizer qual período nem quando | — | `EXECUTE` | dona | — |
| `lookup.overdue_payments()` | `payments` (`PAY-06`) | Lookup restrito: uma contagem para a plataforma, para a métrica `nexus_payments_overdue`; não diz de quem | — | `EXECUTE` | dona | — |
| `lookup.untreated_divergences()` | `payments` (`PAY-06`) | Lookup restrito: uma contagem para a plataforma, para a métrica `nexus_payments_divergences_untreated`; não diz de quem | — | `EXECUTE` | dona | — |
| `lookup.untreated_contradictions()`, `lookup.open_payments()` | `payments` (`PAY-06`, 2026-12-31) | Lookup restrito: duas contagens para a plataforma, para as métricas `nexus_payments_contradictions_untreated` e `nexus_payments_open`; não dizem de quem | — | `EXECUTE` | dona | — |
| `lookup.payment_of_charge(text, text)`, `lookup.payment_by_identifier(text, uuid)` | `payments` (`PAY-05`, prevista no ADR-013) | Lookup restrito: de quem é o pagamento de uma cobrança exata, ou o de um identificador nosso exato. Devolvem a organização e o pagamento, no máximo uma linha, sem estado nem valor | — | `EXECUTE` | dona | — |
| `lookup.payments_to_treat(integer)` | `payments` (`PAY-06`, mesma emenda) | Lookup restrito que lista o que espera uma pessoa, no máximo 100 linhas, com o motivo e sem valor nem cobrança. **Só `nexus_payment_operations` executa** | — | nada | dona | — |
| `identity_profile.record_display_name` | `organizations` | Escrita restrita (`SECURITY DEFINER`, `VOLATILE`, `search_path` fixo, retorno `void`); dona `nexus_profile_writer`, que só lê `issuer`, `subject`, `display_name` e só altera `display_name` | — | `EXECUTE` | — | — |
| `change_organization_status`, `organization_lifecycle_status`, `organization_lifecycle_history` | `organizations` (`ORG-04`, `GOV-35`) | Ciclo de vida (`SECURITY DEFINER`, `search_path` fixo); dona `nexus_lifecycle`, com privilégios por coluna e políticas presas a `app.tenant_id`; o operador é o login da sessão (`session_user`) | — | nada | nada | — |
| `treat_payment_divergence`, `dismiss_payment_contradiction`, `record_payment_reversal`, `locate_payment_charge`, `close_uncharged_payment`, `payments_to_treat`, `payment_to_treat`, `payment_treatment_history` e duas auxiliares | `payments` (`PAY-06`, `GOV-39`) | Tratamento de pagamentos (`SECURITY DEFINER`, `search_path` fixo); dona `nexus_payment_operations`, com privilégios por coluna e políticas presas a `app.tenant_id` que só aceitam gravar um pagamento `CANCELED` e um período `SUSPENDED`; operador é o login da sessão | — | nada | nada | — |
| Funções de trigger: `audit_events_reject_change()`, `memberships_stamp_revocation()`, as de projetos e tarefas, `payments_guard_change()`, `payments_record_status_change()`, `payments_protect_records()`, `payments_schedule_first_check()` | cada módulo dono | Funções de trigger, nenhuma `SECURITY DEFINER` | — | nada (`EXECUTE` só da dona) | nada | — |

Roles: `nexus_app` e `nexus_migrator` com login; `nexus_lookup`, `nexus_profile_writer`,
`nexus_lifecycle`, `nexus_platform_operator`, `nexus_payment_operations` e `nexus_payment_operator` sem
login; nenhuma com `SUPERUSER`, `BYPASSRLS`, `CREATEROLE` ou `CREATEDB`. Filiações: `nexus_migrator` pode
assumir as quatro donas de função (`nexus_lookup`, `nexus_profile_writer`, `nexus_lifecycle` e
`nexus_payment_operations`; `SET`, sem `INHERIT`, sem `ADMIN`), para criar as funções e entregá-las. O login
individual de cada operador pertence ao grupo do que ele faz: `nexus_platform_operator`, único com `EXECUTE`
nas funções de ciclo de vida (`GOV-35`), ou `nexus_payment_operator`, único com `EXECUTE` nas de tratamento de
pagamentos (`PAY-06`). São grupos separados de propósito: quem suspende uma organização não registra uma
devolução, a menos que alguém lhe dê os dois papéis (`OperatorAccessCatalogIntegrationTest`). `PUBLIC` não tem
nenhum privilégio em objeto da aplicação, nem `CONNECT` no banco.

**Como o build exige isso.** As regras por objeto continuam nos verificadores de catálogo
(`TenantIsolationCatalog`, `GlobalTableCatalog` e `RestrictedLookupCatalog`). O
`EffectivePrivilegeInventoryIntegrationTest` pergunta ao PostgreSQL o privilégio **efetivo**
(`has_table_privilege`, `has_column_privilege`, `has_function_privilege`, `has_schema_privilege`)
de `nexus_app`, `nexus_lookup` e `PUBLIC` em cada tabela, coluna, função e schema da aplicação, e
compara com a lista escrita, nos dois sentidos. Um privilégio ganho por qualquer caminho (grant a
`PUBLIC`, filiação de role, grant esquecido em migration) reprova o build mesmo que escape de uma
declaração. Mutação verificada: `GRANT SELECT (idempotency_key) ON provisioning_requests TO
nexus_app` acrescentado a uma migration reprovou 2 dos 3 testes; arquivo restaurado.

**Garantias conferidas:** a runtime não lê identidades nem registros de idempotência; da trilha de
auditoria lê só a da própria organização, sem o `correlation_id` (`AUD-03`), e não altera nem apaga
nada; `plans` só tem a leitura nominal aprovada; `tenants` mantém a regra nominal (policy pelo
próprio `id`); nenhum privilégio para `PUBLIC`; funções de lookup executáveis só pela dona e por quem
a declaração de cada uma nomeia: a runtime ou, em `lookup.payments_to_treat`, `nexus_payment_operations`.

**Nome de exibição (`GOV-27`):** classificado acima; o inventário efetivo passou a cobrir a role
`nexus_profile_writer` e o schema `identity_profile`. **Convites (`ACC-03`):** classificados acima;
o inventário efetivo lista 18 privilégios novos da runtime, e `token_hash` aparece só com `INSERT`.
**Vínculos de service principal (`IAM-05`):** classificados acima; o inventário efetivo lista só
`EXECUTE` da função para a runtime e quatro colunas para o lookup. **Projetos e tarefas (`PRJ-01`,
`PRJ-05`, `TSK-01`):** no inventário efetivo desde as entregas donas, e nesta tabela desde o `PAY-02`.
**Pagamentos (`PAY-02`):** classificados acima; o inventário efetivo ganhou 49 privilégios da runtime, e o
teste exige que na tabela de histórico só exista `INSERT`. **Reconciliação (`PAY-06`):** dez
privilégios da runtime e oito do lookup, todos na lista escrita. **Tratamento de pagamentos (`PAY-06`):** três da
runtime (ler a cobrança informada, em duas colunas, e contar o que falta tratar), onze do lookup e os da dona das funções,
cada um na lista escrita e em `ApprovedOperatorAccess`. **Fim do PRO (`PAY-06`):** quatro
da runtime (`EXECUTE` da função, ler o `id` e a marca, e alterar só a marca) e cinco do lookup. **Histórico de
pagamentos (`PAY-10`, 2026-12-30):** treze da runtime, todos de leitura e por coluna: sete das
divergências e seis dos tratamentos. Um teste exige que a referência no provedor, o operador e o chamado continuem
ilegíveis para ela. **Notificações de pagamento (`PAY-05`, 2026-12-30):** oito da runtime
(`EXECUTE` de duas funções, ler a tabela, escrever três colunas ao criar a linha e alterar só as duas horas) e quatro do
lookup (as duas funções e as duas colunas com que elas comparam). **Contradições do provedor (`PAY-06`,
2026-12-31, última atualização):** dez da runtime (`EXECUTE` das duas contagens, escrever quatro colunas da tabela nova,
ler três dela e uma dos tratamentos), nove do lookup, oito da dona das funções do operador e um do grupo de operadores.
O teste exige que a runtime não leia o que o provedor respondeu. **Não falta classificar nenhuma tabela que exista.** Uma
nova entra com a própria entrega: sem isso o build falha.

## 2. Cenários de isolamento (`ISO-05`)

Cenário por casos de uso reais (`MultiOrganizationIsolationScenarioIntegrationTest`): Ana é OWNER
de A (que provisionou) e MEMBER de B; Bruno é OWNER de B; Carla foi removida de A pela Ana, pelo
caso de uso de administração de membros; Davi não tem organização; C, de Ana, está suspensa. Cada
recusa tem um controle positivo da mesma pessoa em outra organização.

| # | Garantia | Prova |
|---|---|---|
| 1 | A não lê dados de B | Cenário: `theOwnerOfAAdministersAAndIsOnlyAMemberInB`, `peopleWithoutAMembershipCannotEvenConfirmThatAnOrganizationExists`; SQL: `BusinessTablesIsolationIntegrationTest.aCannotReadBByIdentifier` |
| 2 | A não altera dados de B | Cenário: papel, remoção e nome em B recusados para a OWNER de A; SQL: `aCannotChangeOrRemoveBsRows`, `aChangesNoneOfBsMembershipsWithTheRoleAndStatusPrivilege` |
| 3 | A não exclui dados de B | SQL: `aCannotChangeOrRemoveBsRows` (a runtime só tem `DELETE` em `project_members`, e a policy a prende às linhas da própria organização) |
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
| 20 | Pagamentos isolados (`PAY-02`) | SQL: `BusinessTablesIsolationIntegrationTest.aReachesNoneOfBsPaymentsAndCannotMixThemWithItsOwn` (A não lê, não altera, não confirma nem cancela cobranças de B; não escreve no histórico nem nas divergências de B; não compra em nome de alguém de B; a cobrança em aberto de B não impede a de A; sem contexto, nada); `PaymentStoreIntegrationTest` (a mesma chave em duas organizações são duas tentativas). HTTP (`PAY-03`): `PaymentHttpIntegrationTest` (o Proprietário de A não lê a cobrança de B, com `404` igual ao de uma que não existe, nem contrata por B) |

Mutação verificada: MEMBER com permissão de listar membros na matriz reprovou o cenário; arquivo
restaurado.

## 3. Planos de execução (`ISO-05`)

`RuntimeQueryPlansIntegrationTest`: `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` como `nexus_app`, em
transação ligada à organização medida (política de RLS incluída), desfeita no fim; o lookup de
idempotência como `nexus_lookup`, a role que executa o corpo da função. Dataset: 1.000
organizações; uma com 2.000 membros (50 removidos), uma com 3, 298 com 60 (19.883 memberships); 1.000
registros de idempotência; 4.492 convites (3.000 na organização grande, 5 em cada média, 2 na
pequena); 1.995 pagamentos (500 na organização grande, 5 em cada uma das outras com membros);
estatísticas coletadas.

**Correção de 2026-12-29.** Com 20 membros por organização média, a organização grande tinha um quarto de
todas as memberships e todas as participações em projetos, e ler a tabela inteira era um plano sensato para
o PostgreSQL. Dois limites deste teste passavam ou falhavam conforme a ordem em que as suítes rodavam no
banco compartilhado, **inclusive na `main`**. O dataset passou a ter 60 membros por organização média e
participações em todas elas; nenhum limite foi afrouxado e nenhuma consulta da aplicação mudou.

As asserções não citam nós nem índices: limitam as linhas **examinadas** (produzidas mais removidas
por filtro) na tabela. Uma consulta de uma organização nunca examina linha de outra.

| Consulta (código real) | Plano medido | Examinadas / devolvidas | Buffers | Execução |
|---|---|---|---|---|
| Ler a organização (`ORG-03`) | Index Scan `tenants_pkey` | 1 / 1 | 5 hit | 0,071 ms |
| Renomear com versão (`ORG-03`) | ModifyTable ← Index Scan `tenants_pkey` | 1 / 1 | 66 hit | 0,532 ms |
| Colaboradores, organização grande (`ACC-02`) | Limit ← Index Scan `memberships_pkey` | 52 / 51 | 52 hit | 0,117 ms |
| Colaboradores, organização pequena | Sort ← Bitmap Heap Scan ← Bitmap Index Scan `memberships_pkey` | 3 / 3 | 6 hit | 0,087 ms |
| Histórico de removidos, organização grande | Sort ← Bitmap Heap Scan (status filtrado) | 2.000 / 50 | 47 hit | 0,378 ms |
| Catálogo de planos por código (`ENT-01`) | Index Scan `plans_pkey` | 1 / 1 | 2 hit | 0,046 ms |
| Lookup de idempotência (`ORG-02`), como `nexus_lookup` | Index Scan `provisioning_requests_pkey` | 1 / 1 | 3 hit | 0,089 ms |
| Convites, primeira página, organização grande (`ACC-03`) | Limit ← Index Scan `invitations_listing` | 51 / 51 | 4 hit | 0,160 ms |
| Convites, página depois do cursor | Limit ← Index Scan `invitations_listing` | 51 / 51 | 6 hit | 0,164 ms |
| Convites, organização pequena | Limit ← Index Scan `invitations_listing` | 2 / 2 | 4 hit | 0,120 ms |
| Liberar o endereço de um convite vencido | ModifyTable ← Index Scan `invitations_one_pending_per_email` | 1 / 0 | 94 hit | 1,148 ms |
| Aceite: convite pelo hash do token (`ACC-04`), como `nexus_lookup` | Index Scan `invitations_token_hash_key` | 1 / 1 | 3 hit | 0,075 ms |
| Pagamento de uma chave (`PAY-02`) | Index Scan `payments_idempotency_key_once` | 1 / 1 | 3 hit | 0,091 ms |
| Cobrança em aberto da organização (`PAY-02`) | Index Scan `payments_one_open_per_organization` | 1 / 1 | 3 hit | 0,094 ms |
| Alterar um pagamento, com o histórico (`PAY-02`) | ModifyTable ← Index Scan `payments_pkey` | 1 / 1 | 128 hit | 2,281 ms |

Já medidos por testes anteriores, com o mesmo critério: lista de membros e lock da administração
(`MemberAdministrationQueryPlanIntegrationTest`), organizações da pessoa
(`OrganizationsOfPrincipalQueryPlanIntegrationTest`), memberships da identidade
(`RestrictedMembershipLookupQueryPlanIntegrationTest`), predicado da policy em índice
(`TenantPolicyQueryPlanIntegrationTest`).

**Leitura dos resultados.** O predicado de RLS (`tenant_id = current_setting(...)`) entra como
condição de índice nas chaves que começam por `tenant_id`; nenhuma consulta examina linhas de
outra organização. O histórico de removidos examina todas as memberships da organização (2.000) para
devolver 50: custo limitado à própria organização, medido em 0,38 ms; um índice por status só se
justificaria com organizações muito maiores, e não foi criado.

**Planos medidos fora daqui,** cada um no documento da própria capacidade: [projetos](PROJECTS.md),
[participantes](PROJECT_PARTICIPANTS.md), [arquivamento](PROJECT_ARCHIVING.md), [tarefas](TASKS.md),
[trilha de auditoria](AUDIT.md) e [resumo da organização](ORGANIZATION_SUMMARY.md).

**Limites:** laboratório em contêiner, cache quente, sem concorrência de carga; tempos não são SLA
nem previsão de produção. O lookup do vínculo de
service principal é uma busca pela chave primária `(tenant_id, issuer, subject)`.
