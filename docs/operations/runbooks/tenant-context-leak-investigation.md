# Runbook — Investigação de possível vazamento de contexto entre tenants

> **English summary.** Procedure to investigate a suspicion that one organization saw or changed
> data of another. It checks, in order, the database (roles, persistent settings, table flags,
> policies), the scope of the tenant setting on a live session, and the application (single owner
> of the setting, single transaction boundary, isolation test suite). Every query was run against
> PostgreSQL 17.12 in the healthy state and with each defect introduced on purpose. Steps that
> cannot be exercised yet, because no tenant-scoped table or endpoint exists, are listed as such.

- **Capacidade:** Tenant Isolation
- **Severidade presumida:** crítica até prova em contrário. Dado de uma organização visível a outra
  é o pior defeito possível do produto.
- **Estado deste runbook:** validado em 2026-12-20 nos ambientes descritos na seção 7. Ainda não
  existe tabela de negócio nem endpoint tenant-scoped; o que depende deles está na seção 6.

## 1. Quando usar

| Sinal | Origem |
|---|---|
| Alguém relata ter visto ou alterado dado de outra organização | Cliente, suporte, teste manual |
| `TenantTransactionViolationException` no log da aplicação | A aplicação recusou uma troca de tenant, uma transação aberta por fora ou persistência fora de transação |
| Falha em `:backend:integrationTest` nas classes `Tenant*IntegrationTest` ou `JdbcTenantTransactionRunnerIntegrationTest` | CI ou execução local |
| Falha em `TenantSettingOwnershipTest` ou nas regras de transação do `ModularMonolithArchitectureTest` | CI ou execução local |
| Mudança em role, grant, policy, pool de conexões ou no `JdbcTenantTransactionRunner` | Revisão de código, antes do merge |

Uma `TenantTransactionViolationException` isolada **não é um vazamento**: é a aplicação recusando
uma operação e desfazendo a transação inteira. É um defeito de programação a corrigir, e um motivo
para seguir este runbook e confirmar que nenhuma barreira foi enfraquecida.

## 2. Contenção

1. **Preserve a evidência antes de reiniciar qualquer coisa:** log da aplicação com o
   `correlationId` da requisição suspeita e a saída dos passos 3 e 4.
2. **Ambiente local ou de teste:** pare a aplicação para impedir novas escritas. O banco continua
   disponível para o diagnóstico.

   ```bash
   docker compose stop app
   ```

3. **Ambiente com clientes reais:** ainda não existe. O procedimento de contenção em produção
   (bloqueio da organização afetada, comunicação, preservação de trilha de auditoria) depende de
   capacidades não implementadas e será escrito com elas (seção 6).

## 3. Diagnóstico no banco

As barreiras do banco não dependem do código da aplicação. Comece por elas.

### 3.1 Catálogo: roles, parâmetros persistentes, tabelas e policies

```bash
docker compose exec -T postgres psql -X -U postgres -d nexus \
  < infra/postgres/diagnostics/tenant-isolation-checks.sql
```

O script só lê catálogos. Interprete cada bloco:

| Bloco | Resultado saudável | Se divergir |
|---|---|---|
| 1. Atributos das roles | Em `nexus_app`, `nexus_migrator` e `nexus_lookup`, tudo `f`, exceto `rolcanlogin` (`t` nas duas primeiras) | `rolbypassrls` ou `rolsuper` em `t` na role de runtime explica o vazamento sozinho: nenhuma policy é aplicada |
| 2. Roles de que `nexus_app` é membro | Nenhuma linha | A aplicação herda ou pode assumir uma role que as policies tratam de outra forma |
| 3. Valor persistente para `app.*` | Nenhuma linha | Toda sessão nova já nasce com um tenant, antes de qualquer transação. O escopo por transação deixa de proteger |
| 4. Tabelas com `tenant_id` sem proteção completa | Nenhuma linha | A tabela listada não tem RLS habilitado, não tem `FORCE` ou não tem policy |
| 5. Todas as policies | Para `nexus_app`, um único predicado por tabela: `tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid` em `USING` e `WITH CHECK` | Predicado `true`, segunda policy permissiva na mesma tabela (policies permissivas são combinadas com `OR`) ou lista de roles vazia (`PUBLIC`) |
| 6. Objetos de propriedade de `nexus_app` | Nenhuma linha | A dona de uma tabela pode remover policies e, sem `FORCE`, não é filtrada |
| 7. Sessões de `nexus_app` | Informativo | Transação aberta há muito tempo mantém um tenant vinculado e uma conexão do pool presa |

### 3.2 Escopo do parâmetro em uma sessão real

```bash
docker compose exec -T postgres psql -X -U nexus_app -d nexus \
  < infra/postgres/diagnostics/tenant-setting-scope-check.sql
```

O script não lê nem grava tabela alguma. Resultado saudável: a primeira e a última respostas são
`t`. A última é a expressão usada pelas policies: `t` significa que um comando emitido depois da
transação não enxerga linha de nenhum tenant.

Se a última resposta for `f`, o tenant sobreviveu à transação. As duas causas conhecidas e
reproduzidas:

- valor persistente na role ou no banco (bloco 3 do passo 3.1);
- parâmetro definido com escopo de sessão (`set_config(..., false)` ou `SET`), o que no código da
  aplicação só pode acontecer se a constante do `JdbcTenantTransactionRunner` for alterada.

### 3.3 Lookups anteriores ao contexto

O único caminho sancionado entre tenants são as funções do schema `lookup`
([lookup restrito](../../architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md)). Confira se ele continua
estreito:

```bash
docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -P pager=off' <<'SQL'
select p.oid::regprocedure as funcao, pg_get_userbyid(p.proowner) as dona, p.prosecdef as definer,
       p.proconfig as config, p.provolatile as volatilidade,
       coalesce(p.proacl::text, '(padrão: inclui PUBLIC)') as acl
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
 where n.nspname = 'lookup';
select c.oid::regclass as relacao, a.attname as coluna, x.privilege_type
  from pg_class c join pg_attribute a on a.attrelid = c.oid, aclexplode(a.attacl) x
 where x.grantee = 'nexus_lookup'::regrole
union all
select c.oid::regclass, '(tabela inteira)', x.privilege_type
  from pg_class c, aclexplode(c.relacl) x
 where x.grantee = 'nexus_lookup'::regrole;
select pg_get_userbyid(member) as membro, set_option, inherit_option, admin_option
  from pg_auth_members where roleid = 'nexus_lookup'::regrole;
SQL
```

Resultado saudável hoje: nenhuma função e nenhuma leitura do `nexus_lookup` (a função de
memberships chega com as tabelas que ela lê), e um único membro, `nexus_migrator | t | f | f`.
Quando houver funções, cada uma deve ter dona `nexus_lookup`, `definer` verdadeiro,
`{"search_path=pg_catalog, pg_temp"}`, volatilidade `s` e ACL só com `nexus_app=X`; as leituras
devem ser `SELECT` por coluna, exatamente as declaradas em `ApprovedLookupAccess.APPLICATION`.
Qualquer outra coisa é um caminho entre tenants que ninguém revisou: trate como incidente. O build
já reprova esses desvios (`RestrictedLookupCatalogIntegrationTest`); este passo é para o banco que
está rodando.

## 4. Diagnóstico na aplicação

### 4.1 Um único dono do parâmetro e uma única fronteira de transação

```bash
git grep -n -E "app\.tenant_id|set_config" -- backend/src/main
git grep -n -i -E "connection-init-sql|connectionInitSql" -- backend/src/main compose.yaml
```

- Primeiro comando: em código Java, só `JdbcTenantTransactionRunner` pode aparecer. Em changesets,
  `app.tenant_id` só pode aparecer dentro de policies.
- Segundo comando: nenhuma ocorrência. SQL de inicialização do pool roda fora de transação e
  transformaria o parâmetro em estado de sessão.

```bash
./gradlew :backend:test --tests '*TenantSettingOwnershipTest' --tests '*ModularMonolithArchitectureTest'
```

Aprovado significa: nenhuma outra classe compilada contém o nome do parâmetro, nenhuma classe fora
do adapter de transação demarca transação e só o módulo `access` cria `TenantContext`.

### 4.2 Suíte de isolamento contra PostgreSQL real

```bash
./gradlew :backend:integrationTest --tests '*shared.adapter.outbound.persistence*'
```

Precisa de Docker. São 75 testes que conectam como `nexus_app`: visibilidade por tenant, commit,
rollback, falha no commit, sequência A → B → A em pool de uma conexão, chamadas aninhadas, troca de
tenant, concorrência entre tenants, o comportamento do `set_config` no PostgreSQL, o isolamento por
RLS e o lookup restrito de memberships. Um teste que
falha aqui aponta a barreira enfraquecida; a tabela "O que quebra se alguém mudar" do
[desenho](../../architecture/TENANT_TRANSACTION_CONTEXT.md) relaciona cada mudança aos testes que
falham.

### 4.3 Log da aplicação

```bash
docker compose logs app | grep -F "TenantTransactionViolationException"
```

A mensagem da exceção diz qual regra foi violada (tenant diferente na mesma transação, transação
aberta por outro componente, escrita em transação somente leitura, persistência fora de transação
ou contexto ausente). Hoje nenhum endpoint chega a uma transação de tenant, portanto esse comando
não tem como retornar linhas em runtime; o formato do registro foi verificado apenas para falhas
inesperadas em geral (`500 platform.internal_error` com `correlationId`).

## 5. Interpretação

| Achado | Conclusão | Ação |
|---|---|---|
| Passo 3.1 ou 3.2 com divergência | Defeito de configuração do banco. O código da aplicação não é a causa primária | Corrigir por changeset ou pelo script de provisionamento de roles, nunca manualmente em um ambiente só. Repetir 3.1 e 3.2 |
| Passos 3.x saudáveis e 4.1 com divergência | Alguém introduziu um segundo caminho para o parâmetro ou para a transação | Reverter a mudança; a regra de arquitetura deveria ter barrado, investigar por que não barrou |
| Passos 3.x e 4.1 saudáveis, 4.2 falhando | Regressão no adapter de transação ou mudança de comportamento do driver, do pool ou do PostgreSQL | Tratar como bloqueador de release. Comparar versões com `versions.lock` |
| Tudo saudável | As barreiras de banco e de transação estão íntegras | Investigar a camada acima: resolução do tenant e autorização. Ainda não implementadas (seção 6) |

Qualquer correção em role, grant, policy, função de lookup ou no adapter de transação exige
reexecutar os passos 3.1, 3.2 e 4.2 antes do merge.

## 6. O que este runbook ainda não cobre

Não foi validado porque a capacidade não existe. Cada item entra junto com a microtarefa indicada.

| Lacuna | Entra com |
|---|---|
| Verificar linhas reais de tabelas de negócio visíveis por tenant | `ISO-02`, `ISO-05` |
| Auditar o resolvedor de tenant e a autorização (membership ativa, organização ativa) | `ISO-06`, `ACC-01` |
| Auditar o conteúdo das funções de lookup reais (o passo 3.3 hoje só vê o schema vazio) | `IAM-04`, `ORG-01`, `ORG-02` |
| Consultar a trilha de auditoria para delimitar o que foi lido ou alterado | `AUD-01` |
| Buscar a violação por `correlationId` em logs centralizados e alertar por métrica | `OBS-01` a `OBS-04` |
| Contenção em produção, comunicação ao cliente e obrigações legais de notificação | Depende de ambiente de produção e de decisão do responsável |
| Comportamento com pooler externo (PgBouncer) | Sem previsão; hoje a aplicação fala direto com o PostgreSQL |

## 7. Evidência de validação

Executado em 2026-12-20, em sessão remota efêmera (Linux, Docker 29.9.3), PostgreSQL
`17.12-alpine` no digest fixado em `compose.yaml`.

| O que foi executado | Resultado |
|---|---|
| Passo 3.1 em banco recém-provisionado pelo script do projeto, com o changeset de base aplicado | Blocos 2, 3, 4 e 6 sem linhas; bloco 1 com todos os atributos `f`, exceto login |
| Passo 3.1 com uma tabela protegida no padrão do projeto | Bloco 4 sem linhas; bloco 5 mostra o predicado esperado |
| Passo 3.1 com defeitos provocados: `BYPASSRLS` em `nexus_app`, `nexus_app` membro de `nexus_lookup`, `ALTER ROLE nexus_app SET app.tenant_id`, tabela sem RLS, tabela sem `FORCE`, tabela sem policy, tabela de propriedade de `nexus_app` | Cada bloco apontou o defeito correspondente; depois de desfeitos, todos voltaram ao estado saudável |
| Passos 3.1 e 3.2, com os comandos exatos deste runbook, no ambiente do Compose com a aplicação em execução | Mesmo resultado saudável; o bloco 7 mostrou as conexões ociosas do pool da aplicação, sem transação aberta |
| Passo 3.2 no estado saudável | `t` e `t` |
| Passo 3.2 com o valor persistente na role | `f` e `f` |
| Parâmetro com escopo de sessão (`set_config(..., false)`) | O valor permaneceu depois do `COMMIT` |
| Passo 4.1 | Somente `JdbcTenantTransactionRunner`; nenhuma ocorrência de SQL de inicialização do pool; 18 testes aprovados |
| Passo 4.3 no ambiente do Compose | Nenhuma linha, como esperado: nenhum endpoint chega a uma transação de tenant |
| Passo 4.2 | 41 testes, 0 falhas (2026-12-20); 75 testes, 0 falhas em 2026-12-21, depois de `ISO-02` e `ISO-03` |
| Passo 3.3 no ambiente do Compose, volume novo, em 2026-12-21 | Nenhuma função, nenhuma leitura do `nexus_lookup`; membro único `nexus_migrator`, com `set_option` verdadeiro e `inherit_option` e `admin_option` falsos |
| Passo 4.2 com o adapter alterado de propósito (nove alterações, uma por vez) | Entre 1 e 28 testes falharam em cada caso; código restaurado e conferido byte a byte |

Não executado: nada foi rodado na máquina de 4 GB; o passo 4.3 não tem como produzir linhas hoje.
