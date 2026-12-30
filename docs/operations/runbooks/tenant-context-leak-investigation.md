# Runbook — Investigação de possível vazamento de contexto entre tenants

> **English summary.** Procedure to investigate a suspicion that one organization saw or changed
> data of another. It checks, in order, the database (roles, persistent settings, table flags,
> policies), the scope of the tenant setting on a live session, and the application (single owner
> of the setting, single transaction boundary, isolation test suite), and the audit trail, which
> bounds what was changed. In a healthy database every decisive check returns no row; an
> integration test runs the same file against the migrated schema and against each defect
> introduced on purpose, so the file cannot drift from the migrations.

- **Capacidade:** Tenant Isolation
- **Severidade presumida:** crítica até prova em contrário. Dado de uma organização visível a outra
  é o pior defeito possível do produto.
- **Estado deste runbook:** validado em 2026-12-20 e refeito em 2026-12-30, com o schema completo do
  produto. O que foi executado está na seção 7; o que ele não cobre, na seção 6.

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

3. **Ambiente com clientes reais:** ainda não existe produção. A contenção que a plataforma já oferece
   é suspender a organização afetada, com o motivo `SECURITY_INCIDENT`, pelo
   [runbook de suspensão](organization-suspension.md): o acesso dela é recusado na requisição
   seguinte e os dados ficam preservados. Se a falha não for de uma organização só, pare a aplicação.
   Comunicação a clientes e obrigações legais dependem de decisão do responsável (seção 6).

## 3. Diagnóstico no banco

As barreiras do banco não dependem do código da aplicação. Comece por elas.

### 3.1 Catálogo: roles, parâmetros persistentes, tabelas e policies

```bash
docker compose exec -T postgres psql -X -U postgres -d nexus \
  < infra/postgres/diagnostics/tenant-isolation-checks.sql
```

O script só lê catálogos. Nos blocos 1 a 7, **um banco íntegro não devolve nenhuma linha**; qualquer
linha é um defeito a tratar. As exceções revisadas (por exemplo, o catálogo de planos, que toda
organização lê) estão escritas nas próprias consultas.

| Bloco | O que uma linha significa |
|---|---|
| 1. Atributos das roles | Uma role da plataforma, ou o login de um operador, tem privilégio que ninguém aprovou. `BYPASSRLS` ou superusuário em `nexus_app` explica o vazamento sozinho: nenhuma policy é aplicada |
| 2. Membros das roles | Alguém herda, ou pode assumir, o que as policies liberam para outra role |
| 3. Valor persistente para `app.*` | Toda sessão nova já nasce com um tenant, antes de qualquer transação. O escopo por transação deixa de proteger |
| 4. Tabelas sem proteção completa | A tabela não tem RLS habilitado, não tem `FORCE` ou não tem policy. Vale também para as que não têm `tenant_id` |
| 5. Policies que alcançam a aplicação | Um predicado mais largo do que a comparação com o tenant da transação. Policies permissivas são combinadas com `OR`: uma só abre a tabela |
| 6. Funções que rodam com o privilégio da dona | Dona não aprovada, `search_path` de quem chama, execução por qualquer um, ou uma função de operação que a aplicação executa |
| 7. Objetos de `nexus_app` | A dona de uma tabela pode remover policies e, sem `FORCE`, não é filtrada |

Os blocos 8 a 11 são inventário, para quem investiga: sessões da aplicação (uma transação aberta há
muito tempo mantém um tenant vinculado e uma conexão presa), roles e logins de operação, todas as
policies e todas as funções restritas com quem as executa.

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

### 3.3 Diferença entre o banco em execução e o último backup

Os blocos acima procuram defeitos conhecidos. Este passo acha **qualquer** mudança de estrutura ou de
privilégio feita por fora das migrations, inclusive uma coluna ou um `EXECUTE` a mais: compara o
catálogo atual com a impressão digital que acompanha cada
[backup](database-recovery.md#1-backup-rotina-antes-de-qualquer-incidente).

```bash
docker compose exec -T postgres psql -X -At -U postgres -d nexus \
  < scripts/operations/sql/catalog-fingerprint.sql \
  | diff /caminho/seguro/nexus-<UTC>.catalog -
```

Resultado saudável: nenhuma diferença, se nenhuma migration foi aplicada depois do backup. Cada linha
diferente precisa ser explicada por um changeset; a que não for é uma alteração manual, e deve ser
tratada como incidente. Sem backup anterior, compare com um ambiente novo da mesma versão.

O caminho sancionado entre tenants são as funções do schema `lookup`
([lookup restrito](../../architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md)) e as de operação. O que cada uma
pode ler, e quem a executa, está declarado em `ApprovedLookupAccess` e `ApprovedOperatorAccess`, e o
build reprova qualquer desvio (`RestrictedLookupCatalogIntegrationTest`,
`OperatorAccessCatalogIntegrationTest`).

## 4. Diagnóstico na aplicação

### 4.1 Um único dono do parâmetro e uma única fronteira de transação

```bash
git grep -n -E "app\.tenant_id|set_config" -- backend/src/main
git grep -n -i -E "connection-init-sql|connectionInitSql" -- backend/src/main compose.yaml
```

- Primeiro comando: em código Java, só `JdbcTenantTransactionRunner` define o parâmetro (as outras
  ocorrências são comentários). Em changesets, `app.tenant_id` aparece nas policies, e `set_config` só
  nas funções de operação (`organization-lifecycle-operators.sql` e `payment-treatments.sql`), sempre
  com o terceiro argumento `true`, que limita o valor à transação.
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

Precisa de Docker. Os testes conectam como `nexus_app`: visibilidade por tenant em cada tabela de
negócio, commit, rollback, falha no commit, sequência A → B → A em pool de uma conexão, chamadas
aninhadas, troca de tenant, concorrência entre tenants, o comportamento do `set_config` no PostgreSQL,
o isolamento por RLS, os lookups restritos e o próprio script do passo 3.1. Um teste que
falha aqui aponta a barreira enfraquecida; a tabela "O que quebra se alguém mudar" do
[desenho](../../architecture/TENANT_TRANSACTION_CONTEXT.md) relaciona cada mudança aos testes que
falham.

### 4.3 Log da aplicação

```bash
docker compose logs app | grep -F "TenantTransactionViolationException"
```

A mensagem da exceção diz qual regra foi violada (tenant diferente na mesma transação, transação
aberta por outro componente, escrita em transação somente leitura, persistência fora de transação
ou contexto ausente). Quem fez a requisição recebeu `500 platform.internal_error`, com o mesmo
`correlationId` que está no log. Nenhuma linha é o resultado saudável.

### 4.4 O que foi alterado, e por quem

A trilha de auditoria registra as alterações, não as leituras: ela delimita o que foi **mudado**, e não
prova que ninguém **viu** um dado. Para a organização e o intervalo suspeitos, como administrador:

```bash
docker compose exec -T postgres psql -X -U postgres -d nexus -P pager=off \
  -v tenant="'<id da organização>'" -v desde="'<início, em UTC>'" <<'SQL'
select e.occurred_at, e.actor_kind, e.actor_identity_id, e.action, e.resource_type, e.resource_id,
       e.correlation_id,
       (e.actor_kind <> 'IDENTITY'
        or exists (select 1 from public.memberships m
                    where m.tenant_id = e.tenant_id and m.identity_id = e.actor_identity_id))
         as actor_is_known
  from public.audit_events e
 where e.tenant_id = :tenant and e.occurred_at >= :desde
 order by e.occurred_at;
SQL
```

`actor_is_known` falso é uma pessoa que nunca foi membro da organização e alterou algo nela: é a prova
de um vazamento de escrita. O `correlation_id` leva à requisição no log e, com a observabilidade no ar,
ao trace ([observabilidade](../OBSERVABILITY.md)).

## 5. Interpretação

| Achado | Conclusão | Ação |
|---|---|---|
| Passo 3.1 ou 3.2 com divergência | Defeito de configuração do banco. O código da aplicação não é a causa primária | Corrigir por changeset ou pelo script de provisionamento de roles, nunca manualmente em um ambiente só. Repetir 3.1 e 3.2 |
| Passos 3.x saudáveis e 4.1 com divergência | Alguém introduziu um segundo caminho para o parâmetro ou para a transação | Reverter a mudança; a regra de arquitetura deveria ter barrado, investigar por que não barrou |
| Passos 3.x e 4.1 saudáveis, 4.2 falhando | Regressão no adapter de transação ou mudança de comportamento do driver, do pool ou do PostgreSQL | Tratar como bloqueador de release. Comparar versões com `versions.lock` |
| Tudo saudável | As barreiras de banco e de transação estão íntegras | Investigar a camada acima: [resolução do tenant](../../architecture/TENANT_ACCESS_RESOLUTION.md) e [autorização](../../architecture/AUTHORIZATION.md). Confirmar com `./gradlew :backend:integrationTest --tests '*AuthorizationBoundary*' --tests '*MultiOrganizationIsolation*'` e com o papel que a pessoa tinha no momento |

Qualquer correção em role, grant, policy, função de lookup ou no adapter de transação exige
reexecutar os passos 3.1, 3.2 e 4.2 antes do merge.

## 6. O que este runbook ainda não cobre

| Lacuna | Situação |
|---|---|
| Provar quais linhas foram **lidas** | A plataforma não registra leituras. Log e trace mostram a rota, a pessoa e o resultado de uma requisição, nunca o conteúdo |
| Alertar sozinho sobre um vazamento | Não há alerta próprio. Uma recusa da barreira de transação vira `500`, que entra em `NexusServerErrors` |
| Comunicação ao cliente e obrigações legais de notificação | Depende de ambiente de produção e de decisão do responsável |
| Comportamento com pooler externo (PgBouncer) | Sem previsão; a aplicação fala direto com o PostgreSQL |

## 7. Evidência de validação

Refeito em 2026-12-30, com o schema completo (111 changesets), PostgreSQL `17.12-alpine` no digest
fixado em `compose.yaml`:

| O que foi executado | Resultado |
|---|---|
| Passo 3.1 no ambiente do Compose | Blocos 1 a 7 sem linhas; inventário com 8 roles, 48 policies e as funções restritas |
| Passo 3.1 com 21 defeitos provocados, um por vez (`TenantIsolationDiagnosticsIntegrationTest`) | Cada defeito acusado uma vez, só pelo bloco dele |
| Passo 3.2 no ambiente do Compose | `t` e `t` |
| Passo 3.3 contra um backup recém-feito | Nenhuma diferença nos 547 fatos |
| Passo 3.3 depois de conceder a `nexus_app` a execução de uma função que não é dela | Uma linha diferente, a daquela função |
| Passo 4.1 | Só o runner define o parâmetro em Java; 22 testes aprovados |
| Passo 4.2 | 197 testes, 0 falhas |
| Passo 4.4 sobre três eventos sintéticos: de um membro, de uma pessoa de fora e do sistema | Só o evento da pessoa de fora com `actor_is_known` falso; remover o membro depois não muda o resultado |

**Por que foi refeito:** a versão anterior descrevia o banco de antes das tabelas de negócio. Ela
conferia 3 das 8 roles e mandava tratar como incidente funções e policies que são o estado saudável.

### Validação original

Executado em 2026-12-20, em sessão remota efêmera (Linux, Docker 29.9.3), PostgreSQL
`17.12-alpine` no digest fixado em `compose.yaml`. Os números de bloco são os da versão daquele dia, que
juntava as funções restritas em um passo à parte.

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

Não executado: nada foi rodado na máquina de 4 GB. O passo 4.3 nunca devolveu linhas em runtime: a
exceção só foi observada nos testes, porque nenhum código do produto a provoca.
