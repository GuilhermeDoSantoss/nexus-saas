# Lookup restrito de memberships antes do contexto de tenant

> **Summary (EN):** `ISO-03`, alternative A2 of [ADR-013](../adr/ADR-013-lookup-function-ownership.md).
> Before a tenant context exists, the application must learn in which organizations the
> authenticated identity is a member. That question crosses tenants, so Row-Level Security rightly
> answers nothing; the answer comes from narrow `SECURITY DEFINER` functions owned by
> `nexus_lookup` in a dedicated `lookup` schema. Delivered for real: the `lookup` schema
> (provisioning), its privileges (Liquibase changeset), and a catalog check that fails the build on
> any function, privilege, column read, policy, ownership or `CREATE` outside an explicit,
> reviewed declaration. The membership function was first proven on fixture tables created by
> Liquibase with the exact recipe, then created in the real schema over `identities`, `tenants` and
> `memberships` (`ORG-06`). Its only caller is the tenant access resolver (`ISO-06`), which takes
> the arguments from the identity token validated at login, kept in the server-side session, and
> never from the request ([tenant resolution](TENANT_ACCESS_RESOLUTION.md)).

Visão: [da requisição aos dados isolados da organização](diagrams/rendered/36-restricted-membership-lookup.light.svg)
([escuro](diagrams/rendered/36-restricted-membership-lookup.dark.svg)). Pressupõe o
[contexto por transação](TENANT_TRANSACTION_CONTEXT.md) (`ISO-01`) e o
[isolamento por RLS](TENANT_ROW_LEVEL_SECURITY.md) (`ISO-02`).

## 1. O que esta entrega é, e o que não é

| Item | Situação | Onde |
|---|---|---|
| Schema `lookup`, de propriedade de `nexus_migrator` | **Implementado** | `infra/postgres/init/10-provision-roles.sh` |
| Privilégios do schema: `USAGE` só para `nexus_app` | **Implementado** | changeset `tenant-isolation-restricted-lookup-schema` |
| Verificação de catálogo do modelo de lookup (17 regras) e declaração de acessos aprovados | **Implementado**, roda em todo build | `RestrictedLookupCatalog`, `ApprovedLookupAccess` |
| Leituras do `nexus_lookup` aceitas pela verificação do `ISO-02` só quando declaradas | **Implementado** | `TenantIsolationCatalog` |
| Receita A2 executada pelo Liquibase 5.0.5, inclusive falha no meio e substituição | **Provado com fixture** | `RestrictedLookupPrivilegesIntegrationTest` |
| Função `memberships_of_principal`: contrato, isolamento, revogação, concorrência, plano | **Provado com fixture** | `RestrictedMembershipLookupIntegrationTest`, `...QueryPlanIntegrationTest` |
| Função `lookup.identity_of_principal` no schema real: o identificador de um principal | **Implementado** (`IAM-04`): primeira função de produção pela receita A2, declarada em `ApprovedLookupAccess.APPLICATION` | changeset `identity-lookup-identity-of-principal`; [identidade global](GLOBAL_IDENTITY.md) |
| Função `lookup.memberships_of_principal` no schema real | **Implementado** (`ORG-06`): sobre `identities`, `memberships` e `tenants`, pela receita A2, declarada em `ApprovedLookupAccess.APPLICATION`; devolve `tenant_id`, `role` e `tenant_status` das memberships ativas | changeset `organizations-lookup-memberships-of-principal`; `MembershipLookupIntegrationTest`; [memberships](MEMBERSHIPS.md) |
| Função `lookup.organizations_of_principal` no schema real | **Implementado** (`ORG-03`): a lista das organizações da pessoa (nome, slug, status, papel) numa instrução, pela mesma receita; a role de lookup passou a ler `name` e `slug` de `tenants` | `OrganizationWorkspaceIntegrationTest`, `OrganizationsOfPrincipalQueryPlanIntegrationTest`, catálogo (`ApprovedLookupAccess`); [espaço de trabalho](ORGANIZATION_WORKSPACE.md) |
| Argumentos da função vindos só do token validado; `403`/`404` | **Implementado** (`ISO-06`): emissor e sujeito só da sessão do BFF; `404 tenant.not_found`, `403 tenant.suspended` | `TenantAccessHttpIntegrationTest`, `TenantAccessArgumentResolverTest`; [resolução do tenant](TENANT_ACCESS_RESOLUTION.md) |
| Lookup de convite por hash e de cobrança por referência | **Implementado** (`ACC-04`, `PAY-05`), pela mesma receita | `InvitationAcceptanceIntegrationTest`, `PaymentNotificationIntegrationTest`, `ApprovedLookupAccess` |

A lista completa das funções de produção está em `ApprovedLookupAccess.APPLICATION`, conferida contra
o banco em todo build.

O que foi provado com fixture usa tabelas criadas num schema de teste, nunca em `public`: na data
desta entrega, criar `identities`, `tenants` e `memberships` anteciparia três microtarefas e deixaria
tabelas sem dono funcional no schema de produção. As três existem desde o `IAM-04`, o `ORG-01` e o
`ORG-06`.

## 2. O problema

Uma pessoa pode trabalhar para duas empresas que usam o Nexus SaaS: uma consultora que atende
clientes diferentes, um diretor com duas empresas. Ela tem **uma** identidade (o par `issuer` +
`subject` do provedor de identidade) e **uma membership por organização**, cada uma com um papel.

Para abrir uma transação na organização da rota, a aplicação precisa antes saber se aquela
identidade é membro ativo dela. Essa pergunta atravessa tenants, e aí está o conflito:

- `ISO-01` só abre transação com um `TenantContext` já validado. Ele não sabe validar nada.
- `ISO-02` faz o banco responder **nada** para `nexus_app` sem contexto. É exatamente o que deve
  acontecer com as tabelas de negócio, e é também o que impede a pergunta de bootstrap.

Abrir uma exceção genérica (dar à runtime leitura de `memberships` sem contexto, `BYPASSRLS`,
ou deixar a runtime assumir uma role que lê tudo) transformaria a resolução do tenant numa porta
de leitura entre empresas. O ADR-013 reproduziu cada uma dessas saídas e mostrou o vazamento.

A solução é uma exceção **estreita e verificável**: uma função por pergunta, com entrada exata e
saída mínima, executada com os privilégios de uma role (`nexus_lookup`) que só lê as colunas
necessárias e não pode fazer mais nada.

## 3. Conceitos que não se confundem

| Conceito | O que é | Quem garante | Estado |
|---|---|---|---|
| Autenticação | Provar que o token é legítimo: assinatura, emissor, audiência, expiração | Spring Security Resource Server, com busca de chaves limitada (`SEC-06`) | Implementado em `/api/v1/**` |
| Identidade | Quem é a pessoa para o Nexus: `issuer` + `subject` do token validado | Registro em `identities` | Implementado (`IAM-04`) |
| Membership | Vínculo da identidade com uma organização, com papel e status `ACTIVE`/`REVOKED` | `memberships` | Implementado (`ORG-06`) |
| Lookup restrito | Descobrir as memberships ativas **dessa** identidade antes de haver contexto | Função `SECURITY DEFINER` deste documento | Implementado (`ISO-03`) |
| Autorização | Decidir se a identidade pode fazer a operação pedida na organização | Tenant Resolver (`ISO-06`) e matriz de permissões (`ACC-01`) | Implementado |
| Contexto de tenant | Fixar a organização de uma transação: `set_config('app.tenant_id', ?, true)` | `TenantTransactionRunner` (`ISO-01`) | Implementado |
| Isolamento RLS | Garantir que a transação só alcance linhas da sua organização | Policies canônicas (`ISO-02`) | Implementado e exigido no build |

O lookup **não autoriza**. Ele só informa os vínculos. Quem decide é o Resolver.

## 4. Limites de confiança: de onde vem a identidade

O banco não sabe quem está chamando a função. Ele recebe dois textos e devolve as memberships de
quem os possui. A restrição "à identidade autenticada" depende, portanto, de onde a aplicação tira
esses textos:

1. No login do BFF, o ID token é validado (assinatura com as chaves do provedor, com busca
   limitada pelo `SEC-06`, emissor, audiência, expiração e nonce) e a identidade é registrada. A
   sessão do servidor guarda o emissor e o sujeito desse token e o `IdentityId`.
2. O `issuer` e o `subject` usados no lookup **são os da sessão**, nunca de cabeçalho, rota, query
   string, corpo ou claim enviado na requisição. Só o módulo `access` pode construir o valor que os
   carrega (`AuthenticatedIdentity`, regra ArchUnit).
3. A organização da rota é confrontada com o resultado do lookup.

Os passos 2 e 3 são o Tenant Resolver (`ISO-06`, [resolução do tenant](TENANT_ACCESS_RESOLUTION.md)).
A consulta de produção aplica o filtro por organização ao resultado da função, numa só instrução
junto com `lookup.identity_of_principal`. Tokens de integração (`/api/v1`) não usam este lookup: o
vínculo do client com a organização é lido por uma função própria, `lookup.service_principal_link`
(`IAM-05`, [ADR-016](../adr/ADR-016-service-principal-links.md)). Testes que fixam o contrato:
cabeçalho e query com outra organização não mudam o resultado, e a identidade da sessão precisa
coincidir com a do banco.

Dentro do banco, a fronteira é a própria função:

| Quem | Pode | Não pode |
|---|---|---|
| `nexus_app` | Executar as funções aprovadas, com quaisquer argumentos | Ler `memberships` ou `tenants` sem contexto; ler `identities`; criar, alterar, substituir ou apagar funções; assumir `nexus_lookup` ou `nexus_migrator` |
| `nexus_lookup` | Ser dona das funções; ler as colunas declaradas, por policy só de leitura | Fazer login; escrever; ler outras colunas; criar qualquer objeto ou tabela temporária; ser assumida por `nexus_app` |
| `nexus_migrator` | Ser dona do schema; criar e transferir funções; assumir `nexus_lookup` com `SET` | Executar a função depois de transferi-la; carregar os privilégios de `nexus_lookup` sem `SET ROLE` (`INHERIT FALSE`); repassar `nexus_lookup` a outra role (sem `ADMIN`); editar a função publicada |

Risco residual, aceito no ADR-013: uma injeção de SQL em `nexus_app` poderia chamar a função com
argumentos escolhidos. O alcance é a lista de organizações de uma identidade cujo par
`issuer` + `subject` o atacante já conheça. A defesa primária continua sendo SQL sempre
parametrizado.

## 5. O contrato da função de memberships

Fixado pela fixture e pela declaração `RestrictedMembershipLookupFixture.APPROVED`:

```sql
lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
```

| Pergunta | Resposta | Por quê |
|---|---|---|
| O que devolve | Uma linha por membership `ACTIVE` da identidade: organização, papel, status da organização | O mínimo para o Resolver decidir |
| Membership `REVOKED` | Não aparece | `REVOKED` encerra o acesso ([máquinas de estado](data/state-machines.md), seção 5). Devolvê-la revelaria histórico sem uso |
| Organização `SUSPENDED` | Aparece, com o status | Pela `GOV-15`, o membro de uma organização suspensa a vê na própria lista, e o Resolver responde `403`, não `404` |
| Argumento `NULL` | Nenhuma linha | `STRICT` |
| Texto vazio, `%`, prefixo, variação de caixa, aspas | Nenhuma linha | Comparação por igualdade, sem padrão |
| Mesmo `subject` sob outro `issuer` | Outra identidade | A chave é o par |
| Ordem | Por `tenant_id` | Resultado determinístico para quem consome |
| Slug ou nome da organização | **Não devolve** | A listagem para o usuário tem função própria, `lookup.organizations_of_principal` (`ORG-03`) |

Em relação ao esboço do ADR-013, a saída perdeu `membership_status`: como só memberships ativas
são devolvidas, a coluna seria sempre `ACTIVE`. A mudança reduz o que a função revela e está
registrada no ADR.

## 6. A receita (A2) e o que o Liquibase confirmou

Cada função de lookup é criada assim, num único changeset de SQL formatado:

```sql
create function lookup.<nome>(...) returns table (...)
  language sql stable strict security definer
  set search_path = pg_catalog, pg_temp
as $$ select ... from public.<tabela> ... $$;   -- nomes sempre qualificados

revoke all on function lookup.<nome>(...) from public;
grant execute on function lookup.<nome>(...) to nexus_app;   -- antes da transferência
grant create on schema lookup to nexus_lookup;                 -- transitório
alter function lookup.<nome>(...) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;              -- mesma transação
```

Mais, no changeset que cria as tabelas lidas: `grant select (<colunas>) ... to nexus_lookup` e
`create policy ... for select to nexus_lookup using (true)` em cada uma.

Confirmado com Liquibase 5.0.5 e PostgreSQL 17.12 (eram itens não verificados do ADR-013):

| Fato | Prova |
|---|---|
| A transferência funciona dentro de um changeset executado pelo Liquibase como `nexus_migrator` | Fixture aplicada por `RestrictedMembershipLookupFixture`; catálogo sem violação |
| Uma falha entre o `GRANT CREATE` e o `REVOKE` não deixa nada: nem função, nem `CREATE`, nem linha no histórico | `aTransferInterruptedByAFailureLeavesNothingBehind` (SQLSTATE `22012` no meio do changeset) |
| `CREATE OR REPLACE` da função publicada é recusado à role de migrations (`42501`) | `aPublishedLookupChangesOnlyByRepeatingTheWholeRecipe` |
| A substituição (`DROP` + receita completa) produz função nova, com o novo corpo e o modelo íntegro | Mesmo teste: OID diferente, resposta `replaced`, catálogo sem violação |
| Comentário de SQL formatado que começa com `-- changeset` é lido como diretiva e quebra o changelog | Observado ao escrever a fixture; registrado na guideline de banco |

Antes de qualquer função existir, o changeset de produção `tenant-isolation-restricted-lookup-schema`
só confere que o schema existe e é de `nexus_migrator` (pré-condição com `HALT`), revoga tudo de
`PUBLIC` e concede `USAGE` a `nexus_app`. Ele não cria o schema: a role de migrations não tem
`CREATE` no banco, por desenho. Um banco provisionado antes desta entrega falha fechado na
migration; o procedimento validado está no [runbook de falha de migration](../operations/runbooks/migration-failure.md).

## 7. Matriz de privilégios antes e depois

As duas primeiras colunas foram observadas no catálogo do PostgreSQL do ambiente local (volume
anterior a esta entrega e volume novo). A terceira era o estado projetado naquela data, alcançado no
`ORG-06`; as funções criadas depois seguem a mesma receita.

| Objeto / privilégio | `main` (`5d74ca8`) | Esta entrega | Quando existir a função de memberships (projetado) |
|---|---|---|---|
| Schema `lookup` | Não existe | Dono `nexus_migrator`; ACL `nexus_app=U` | Igual |
| `CREATE` em `lookup` | — | Só o dono | Igual; `nexus_lookup` só dentro da transação da transferência |
| Funções em `lookup` | — | Nenhuma | `memberships_of_principal`: dona `nexus_lookup`, `EXECUTE` só `nexus_app` |
| `nexus_lookup`: atributos | `NOLOGIN`, sem `SUPERUSER`/`BYPASSRLS`/`CREATEROLE`/`CREATEDB` | Igual | Igual |
| Quem assume `nexus_lookup` | `nexus_migrator` (`SET`, sem `INHERIT`, sem `ADMIN`) | Igual, agora fixado por teste | Igual |
| `nexus_lookup` em `public` | `USAGE` | Igual | + `SELECT` por coluna e policy `FOR SELECT` nas tabelas lidas |
| `nexus_app` membro de alguma role | Não | Não | Não |
| `TEMPORARY` para `nexus_app`/`PUBLIC` | Revogado | Revogado | Revogado (barreira contra sequestro por `pg_temp`) |

## 8. Como o build exige o modelo

`RestrictedLookupCatalogIntegrationTest` sobe a aplicação e lê o catálogo de `lookup` e `public`
com `RestrictedLookupCatalog`, contra `ApprovedLookupAccess.APPLICATION`, que declara cada função de
produção e as colunas que ela lê. Para a
fixture, a mesma verificação roda contra a declaração dela. Toda regra tem uma fixture quebrada
que precisa ser reportada, ao lado de objetos corretos que não podem ser.

| Regra (`RestrictedLookupCatalog.Rule`) | Desvio que reprova |
|---|---|
| `LOOKUP_SCHEMA_MISSING`, `LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE` | Schema ausente ou com outro dono |
| `LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED` | Qualquer privilégio além de `USAGE` para `nexus_app` e para `nexus_payment_operations` (`PAY-06`) |
| `RELATION_IN_LOOKUP_SCHEMA` | Tabela, view ou sequência no schema de lookup |
| `LOOKUP_FUNCTION_NOT_APPROVED` | Função não declarada |
| `LOOKUP_FUNCTION_RESULT_NOT_APPROVED` | Resultado diferente do declarado (por exemplo, uma coluna a mais) |
| `LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE` | Dona diferente de `nexus_lookup` |
| `LOOKUP_FUNCTION_NOT_SECURITY_DEFINER` | Direitos do chamador |
| `LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED` | `search_path` ausente ou diferente de `pg_catalog, pg_temp` |
| `LOOKUP_FUNCTION_NOT_PLAIN_SQL` | Linguagem procedural (permite SQL dinâmico) ou procedure |
| `LOOKUP_FUNCTION_VOLATILE` | Volátil. `STABLE` impede comandos de escrita no próprio corpo, mas não é garantia de leitura (ver abaixo) |
| `LOOKUP_FUNCTION_NOT_STRICT` | `NULL` deixaria de significar "nenhuma linha" |
| `LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED` | `EXECUTE` para `PUBLIC`, para ninguém ou para uma role diferente da declarada para a função: `nexus_app` em todas, menos em `lookup.payments_to_treat`, que é da dona das funções do operador de pagamentos (`PAY-06`) |
| `LOOKUP_READ_NOT_APPROVED` | Grant de tabela inteira, coluna não declarada ou privilégio de escrita para `nexus_lookup` |
| `LOOKUP_POLICY_NOT_APPROVED` | Policy para `nexus_lookup` que não seja `FOR SELECT ... USING (true)` só para ela, em tabela declarada |
| `LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT` | `nexus_lookup` dona de qualquer coisa além das funções aprovadas |
| `LOOKUP_ROLE_CAN_CREATE` | `CREATE` em schema verificado, `CREATE` ou `TEMPORARY` no banco |

**`STABLE` não é garantia de somente leitura.** A regra `LOOKUP_FUNCTION_VOLATILE` exige uma
função não volátil, e o PostgreSQL recusa `INSERT`, `UPDATE` ou `DELETE` escritos no corpo de uma
função SQL não volátil. Mas a classificação de volatilidade é uma promessa ao planejador: uma
função `STABLE` ainda pode chamar uma função volátil que grava, ou `set_config`. Isso foi
observado no PostgreSQL 17.12, chamado pelo superusuário. O que impede o lookup de gravar são os
**privilégios efetivos** da dona: `nexus_lookup` só tem `SELECT` por coluna, não tem `EXECUTE` em
função alguma criada pelas migrations, nem `INSERT`, `UPDATE` ou `DELETE` em tabela alguma (regras
`LOOKUP_READ_NOT_APPROVED` e `LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT`). O teste
`privilegesNotVolatilityKeepALookupFromWriting` prova as duas coisas: a função `STABLE` grava
quando chamada pelo superusuário, e falha com `42501`
(`permission denied for function volatile_writer`) quando chamada pela runtime. Resta uma
exceção: funções do `pg_catalog` executáveis por `PUBLIC`, como `set_config`, continuam ao
alcance do corpo de uma função de lookup. Nenhuma verificação de catálogo lê o corpo: a
declaração fixa assinatura e resultado, e o corpo de cada função é item obrigatório de revisão.

**Não há exceção por nome de schema ou prefixo.** O que o `nexus_lookup` pode ter está numa
declaração explícita, objeto por objeto: assinatura e resultado de cada função, colunas de cada
tabela. A verificação do `ISO-02` (`TenantIsolationCatalog`) passou a aceitar as leituras do
`nexus_lookup` em tabelas por tenant **somente** quando declaradas, e continua reportando todo o
resto. Mudar a declaração é decisão de segurança, revisada como tal.

Atributos e memberships de roles não entram na verificação porque nenhum changeset pode alterá-los
(a role de migrations não tem `CREATEROLE` nem `ADMIN`). Eles são asserções diretas em
`DatabaseFoundationIntegrationTest` e `RestrictedLookupPrivilegesIntegrationTest`.

## 9. Provas

PostgreSQL 17.12 real (Testcontainers), provisionado pelo script do projeto, migrations aplicadas
como `nexus_migrator` pelo código do job de migrations (`DatabaseMigrations`), antes de qualquer
contexto Spring (`GOV-36`), função chamada como `nexus_app`.

| Cenário pedido | Teste | Situação |
|---|---|---|
| Identidade só em A, só em B, nas duas (com papel por organização) | `eachIdentitySeesExactlyItsOwnActiveMemberships`, `anIdentityInTwoOrganisationsGetsBothWithTheRoleItHoldsInEach` | Provado com fixture |
| Identidade sem vínculos | `anIdentityWithoutMembershipsGetsNothing` | Provado com fixture |
| Vínculo revogado; revogação vale na consulta seguinte | `aRevokedMembershipIsNotReturned`, `revokingAMembershipRemovesItFromTheNextLookup` | Provado com fixture |
| Organização suspensa | `aSuspendedOrganisationIsReturnedWithItsStatus` | Provado com fixture e na função real; o `403 tenant.suspended` é dado pelo `ISO-06` |
| Identidade inválida; sem identidade | `argumentsThatAreNotExactlyAnAuthenticatedIdentityMatchNothing`, `theSameSubjectUnderAnotherIssuerIsAnotherIdentity` | Provado no banco; a origem dos argumentos é provada no `ISO-06` |
| Identidade diferente da autenticada | `TenantAccessArgumentResolverTest`, `aSessionIdentityThatDoesNotMatchTheStoredOneIsRefused`, regra ArchUnit de `AuthenticatedIdentity` | **Provado no `ISO-06`**: o banco não conhece o chamador, a aplicação garante a origem |
| Runtime executa só o contrato autorizado | `theRuntimeRoleExecutesOnlyTheApprovedLookup` | Provado |
| Runtime sem acesso genérico aos dados | `theRuntimeRoleCannotReadTheTablesBehindTheLookup` | Provado com controle positivo |
| `PUBLIC` sem execução indevida | Regra `LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED`; `theMigrationRoleCannotExecuteTheLookupItHandedOver` | Provado |
| Runtime não altera a função nem o dono, não repassa privilégio | `theRuntimeRoleCannotAlterTheLookup`, `privilegeChangesByTheRuntimeRoleHaveNoEffect` | Provado |
| Runtime não assume roles privilegiadas | `theRuntimeRoleCannotAssumeAPrivilegedRole`, `onlyTheMigrationRoleMayAssumeTheLookupRoleAndItCannotPassItOn` | Provado |
| `nexus_lookup` não escreve nem cria nada | `theLookupRoleCannotWriteOrChangeAnything` | Provado |
| Propriedade e `search_path` efetivos | `theLookupCreatedByLiquibaseMatchesTheApprovedModelExactly`, `theFunctionRunsWithThePinnedSearchPath` | Provado |
| Lookup não contamina o contexto; reuso de conexão; A → B → A | `theLookupNeitherReadsNorLeavesATenantContextOnAReusedConnection` | Provado (pool de uma conexão) |
| Commit e rollback | `aLookupInsideATenantTransactionKeepsThatTransactionsTenant` | Provado |
| Falha intermediária na conexão compartilhada | `aFailedLookupLeavesTheConnectionClean` | Provado |
| Concorrência | `concurrentLookupsOfDifferentIdentitiesNeverMix` (8 threads, pool de 3, intercalado com transações de tenant) | Provado |
| Sequestro por relação temporária | `temporaryRelationsCannotStandInForTheTablesTheLookupReads` | Provado |
| O catálogo detecta permissões indevidas e funções fora da declaração | `theCheckReportsEveryKindOfViolationAndNothingForCompliantObjects`, `databaseWideViolationsAreReportedAndNeverLeftBehind` | Provado, 17 regras |
| ISO-01 e ISO-02 continuam válidos | Suítes existentes, sem alteração de asserções | Ver checklist |

Mutações executadas e revertidas (cada uma derrubou ao menos dois testes): função sem o filtro
`ACTIVE`; função que ignora o `issuer`; `CREATE` em `lookup` para `nexus_app` no changeset de
produção; `REVOKE CREATE` esquecido na transferência; `search_path` com `public`; `EXECUTE` para
`PUBLIC`.

## 10. Desempenho (laboratório)

`RestrictedMembershipLookupQueryPlanIntegrationTest`, com 500 organizações, 20.001 identidades e
60.050 memberships (uma identidade em 50 organizações), estatísticas coletadas. O plano é o plano
genérico do corpo da função sob a role `nexus_lookup`:

- identidade localizada por `Index Scan using identities_issuer_subject_key` (`issuer`, `subject`);
- memberships por `Bitmap Index Scan on memberships_identity_id_idx`;
- organização por `Index Scan using tenants_pkey`;
- nenhum `Seq Scan` nas tabelas grandes, também para a identidade com 50 organizações.

Tempos observados numa execução, só como registro: corpo em 0,2 ms (identidade típica) e 0,4 ms
(50 organizações); a chamada da função como `nexus_app`, 2,5 ms. A diferença sugere que o custo
de planejar o corpo a cada chamada domina; é hipótese, a medir sob carga em `ISO-05`. **Nada
disso é medida de produção.** Não há cache de autorização: a revogação vale na consulta seguinte,
por decisão de produto.

## 11. O que fica para a integração com o modelo real

| Dependência | O que entra | Microtarefa |
|---|---|---|
| Tabelas `tenants`, `memberships` | **Feito** no `ORG-06`: `memberships` criada; leitura de `(id, status)` de `tenants` e de `(tenant_id, identity_id, role, status)` de `memberships` pelo `nexus_lookup`, com policies só de leitura, em changeset próprio | `ORG-06` |
| Função real | **Feito** no `ORG-06`: receita da seção 6, a mesma assinatura da fixture e a entrada em `ApprovedLookupAccess.APPLICATION`. Diferença da fixture: o resultado tem `tenant_status`, para o resolvedor distinguir organização suspensa (`GOV-15`) | `ORG-06` |
| Policies da runtime em `tenants`; leitura de identidades de membros do tenant corrente | `tenants`: **feito** no `ORG-01` (policy canônica sobre `id`, regra nominal no verificador). Identidades de membros: **feito** sem dar leitura à runtime, que em `identities` só insere; o nome de exibição vem de `lookup.display_names` | `ORG-01`, `GOV-27` |
| Argumentos só do token validado; `403`/`404` | **Feito** no `ISO-06`: Tenant Resolver, borda HTTP e seus testes | `ISO-06` |
| Lista de organizações com nome ou slug para a interface | **Feito**: função própria de listagem, `lookup.organizations_of_principal`, em vez de ampliar o resultado desta | `ORG-03` |
| Convite por hash, cobrança por referência | **Feito**, pela mesma receita e com a mesma verificação | `ACC-04`, `PAY-05` |

## 12. Alternativas consideradas nesta entrega

| Alternativa | Por que não |
|---|---|
| Criar `identities`, `tenants` e `memberships` agora, para a função existir em `public` | Anteciparia `IAM-04`, `ORG-01` e `ORG-02`, sem os use cases que dão sentido às colunas; tabelas fictícias permanentes no schema de produção |
| Porta e adapter Java do lookup agora, no módulo `access` | Sem a função real, o adapter chamaria um objeto inexistente; o consumidor é o Resolver (`ISO-06`), que define a porta pelo uso |
| Devolver também `membership_status` e memberships revogadas | Revela histórico que o Resolver não usa; o status seria redundante |
| `plpgsql` na função | Permite `EXECUTE` de texto dinâmico; uma função SQL não monta SQL a partir de texto |
| Aceitar o `nexus_lookup` em qualquer schema chamado `lookup` ou com prefixo | Exceção genérica: uma função nova passaria sem revisão. A declaração por objeto obriga a revisar cada uma |
| Event trigger que recusa função fora do modelo | Exige superusuário para criar; a verificação de catálogo dá a mesma garantia no build |
| O changeset criar o schema | Exigiria `CREATE` no banco para `nexus_migrator`, alargando a role de migrations (descartado no ADR-013) |
| Mensagem própria na pré-condição | O SQL formatado do Liquibase 5.0.5 só aceita `onFail`, `onError` e `onUpdate`; o log nomeia o changeset e o runbook mapeia o sintoma |

## 13. Trade-offs aceitos

- **Entrega parcial, já completada.** O `ISO-03` entregou o mecanismo e a verificação; a função de
  memberships só entrou no schema real com o `ORG-06`, quando `tenants` e `memberships` passaram a
  existir.
- **Rigidez proposital.** Adicionar uma função ou uma coluna lida pelo `nexus_lookup` exige mudar
  a declaração no mesmo commit. É o custo de não haver exceção genérica.
- **Bancos já provisionados** precisam de um passo manual de superusuário. A alternativa
  (migrations com mais poder) foi recusada.
- **Superusuário nos testes** para semear tabelas sob `FORCE` (o escritor de produção ainda não
  existe) e para montar estados quebrados dentro de transações desfeitas. Nunca para uma asserção
  sobre o que uma role da aplicação pode fazer.
- **Custo por chamada** não medido isoladamente sob carga (seção 10); as leituras completas, que o
  incluem, estão em [performance](../testing/PERFORMANCE.md).

## 14. O que quebra se alguém mudar

| Mudança | Consequência | O que pega |
|---|---|---|
| Função de lookup sem declaração, ou com resultado maior | Leitura entre tenants não revisada | `LOOKUP_FUNCTION_NOT_APPROVED`, `..._RESULT_NOT_APPROVED` |
| `search_path` sem `pg_temp` por último, ou nomes sem schema | Sequestro por relação temporária, se `TEMPORARY` for concedido | `LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED`; teste adversarial |
| Esquecer o `REVOKE CREATE` | `nexus_lookup` cria objetos no schema | `LOOKUP_ROLE_CAN_CREATE` |
| `EXECUTE` para `PUBLIC` | Qualquer role executa a leitura entre tenants | `LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED` |
| Tornar `nexus_app` membro de `nexus_lookup` | Leitura de memberships de todos os tenants | `runtimeRoleIsNotMemberOfAnyOtherRole`; `onlyTheMigrationRoleMayAssumeTheLookupRole...` |
| Tirar o filtro `ACTIVE` ou o `issuer` da função | Revogação sem efeito; identidades misturadas | Testes de comportamento (mutações da seção 9) |
| Dar à runtime leitura de `memberships` sem contexto | Lista de vínculos de todas as empresas | `NON_CANONICAL_TENANT_POLICY` (`ISO-02`); `theRuntimeRoleCannotReadTheTablesBehindTheLookup` |
| Policy do `nexus_lookup` para escrita ou compartilhada com `nexus_app` | Escrita indevida ou alargamento do que o tenant vê | `LOOKUP_POLICY_NOT_APPROVED`; `POLICY_FOR_UNEXPECTED_ROLE` |
