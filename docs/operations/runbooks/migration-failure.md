# Runbook: falha de migration (job de migração)

> **Summary (EN):** Migrations run in a separate job (`GOV-36`, ADR-018): the `migrate` service of
> Compose applies the changelog with the migration role (`nexus_migrator`) and exits; the backend
> starts only after it exits with status 0, and refuses by itself to start on a schema behind its
> code. A failed job therefore keeps the backend down instead of crash-looping it. Re-observed on
> 2026-12-26 with the job: wrong migration password, schema behind the code, a changeset failing
> halfway, three concurrent jobs on an empty database. The detailed Liquibase diagnostics below
> were first observed on 2026-12-20/21, when Liquibase still ran inside the application; with the
> job, the same Liquibase lines appear in `docker compose logs migrate`, as plain text.

Regras das migrations: Liquibase forward-only, changeset aplicado é imutável (`CLAUDE.md`, seção
9). Relacionados: [ADR-018](../../adr/ADR-018-separate-migration-job.md),
[a aplicação não alcança o PostgreSQL](postgresql-connection-failure.md),
[recuperação do ambiente de desenvolvimento](development-environment-recovery.md).

## Sintoma

| Quadro | O que se vê (observado em 2026-12-26) |
|---|---|
| **Job falhou** (conexão, credencial, checksum, precondição, changeset com erro) | `docker compose up` termina com código 1 e `service "migrate" didn't complete successfully: exit 1`; a aplicação fica `Created`, **sem iniciar**: `Container nexus-saas-app-1 not started: condition "service_completed_successfully" of service "migrate" not met`. A última linha do job diz o motivo, por exemplo `migration job: The database migration did not complete: PSQLException: FATAL: password authentication failed for user "nexus_migrator"` |
| **Schema atrasado** (a aplicação subiu sem o job ou depois de um job que aplicou outro changelog) | A aplicação termina na inicialização, antes de abrir a porta, com `The database schema is behind the application: 1 changeset(s) not applied, for example [platform-missing-changesets-lookup::nexus]. Run the migration job first.` |
| **Job esperando** (outro job em andamento, ou lock do Liquibase preso com changeset pendente) | `migrate` em `running` sem terminar; a aplicação ainda não criada ou em `Created` |
| **Lock preso, sem job em execução** (um job foi morto no meio) | Com o profile de observabilidade e a aplicação no ar, o alerta `NexusMigrationLockHeld` dispara depois de 5 minutos com o lock tomado, antes que a próxima implantação trave |

## Impacto

A versão nova da aplicação não sobe enquanto as migrations não estiverem aplicadas. A versão em
execução, se houver, não é afetada pelo job. PostgreSQL e Keycloak não são afetados. Nenhuma
política de reinício entra em ciclo: o job tem `restart: "no"` e a aplicação nem chega a iniciar.

**Reação primária:** ler a última linha do job, corrigir a causa (tabela de causas abaixo) e rodar o
job de novo. Ele só aplica o que falta e é seguro repetir:

```bash
docker compose up --detach --wait migrate app
docker compose logs migrate | grep 'migration job'
```

No host, o equivalente é `./gradlew :backend:migrateDatabase` antes do `bootRun`.

## Diagnóstico

> Os comandos e as saídas desta seção foram observados quando o Liquibase rodava dentro da
> aplicação (antes do `GOV-36`). As linhas do Liquibase são as mesmas no job; troque
> `docker compose logs ... app` por `docker compose logs migrate`, que é texto simples (sem JSON).
> A contagem de reinícios não se aplica ao job.

1. Falha ou espera? `docker compose ps` mostra `running` nos dois casos; o que distingue é
   `restartCount`.

```bash
docker compose ps --all
docker inspect nexus-saas-app-1 \
  --format 'status={{.State.Status}} health={{.State.Health.Status}} restartCount={{.RestartCount}}'
```

Observado em falha (10 s depois do reinício) e em espera (40 s depois):

```text
status=running health=starting restartCount=3     # falha: checksum divergente
status=running health=starting restartCount=0     # espera: lock preso
```

2. Linhas do Liquibase. **O motivo de uma falha de validação é escrito em `INFO`**, pelo logger
   `liquibase.ui`; um filtro só por `ERROR` mostra apenas `Application run failed` e
   `Validation Failed:` (requer `jq`):

```bash
docker compose logs --no-log-prefix --since 2m app | grep '^{' \
  | jq -r 'select(.log.logger | startswith("liquibase"))
           | [.["@timestamp"], .log.level, (.log.logger | split(".") | last), .message] | @tsv'
```

Observado com checksum divergente:

```text
INFO  changelog  Reading from public.databasechangelog
INFO  changelog  Change failed validation!
INFO  ui         ERROR: Exception Primary Class:  ValidationFailedException
INFO  ui         ERROR: Exception Primary Reason:  Validation Failed:
     1 changesets check sum
          db/changelog/platform/schema-privileges-baseline.sql::platform-schema-privileges-baseline::nexus was: 9:00000000000000000000000000000000 but is now: 9:7edd5ba15a89a185080258719bc8948a
INFO  ui         ERROR: Exception Primary Source:  5.0.4
```

`was` é o valor gravado em `databasechangelog`; `is now` é o valor calculado a partir do arquivo
empacotado na imagem.

Observado com o lock preso e um changeset pendente:

```text
17:17:00  INFO  lockservice  Waiting for changelog lock....
17:17:10  INFO  lockservice  Waiting for changelog lock....
17:17:20  INFO  lockservice  Waiting for changelog lock....
```

Observado com uma precondição reprovada (as nove últimas linhas de uma tentativa). O Liquibase
libera o lock antes de encerrar, e nenhuma linha diz **qual** precondição falhou:

```text
INFO  util         Update summary generated
INFO  command      Update command encountered an exception.
INFO  lockservice  Successfully released change log lock
INFO  command      Logging exception.
INFO  ui           ERROR: Exception Details
INFO  ui           ERROR: Exception Primary Class:  PreconditionFailedException
INFO  ui           ERROR: Exception Primary Reason:  Preconditions Failed
INFO  ui           ERROR: Exception Primary Source:  PostgreSQL 17.12
INFO  command      Command execution complete
```

O valor esperado e o valor obtido só aparecem **dentro do stack trace** do evento `ERROR`:

```bash
docker compose logs --no-log-prefix --since 2m app | grep '^{' \
  | jq -c 'select(.log.level == "ERROR")' | tail -1 \
  | jq -r '.error.stack_trace' | grep -i -E 'expected|precondition' | head -5
```

```text
          db/changelog/db.changelog-master.yaml : SQL Precondition failed.  Expected '2' got '1'
```

A mensagem cita o changelog mestre, não o arquivo do changeset. A consulta da precondição está no
cabeçalho do changeset (linha `--precondition-sql-check`); o changeset que falhou aparece na
cadeia de causas do item 3.

3. Para falha de conexão ou de credencial, o último erro e a cadeia de causas:

```bash
docker compose logs --no-log-prefix --since 5m app | grep '^{' \
  | jq -c 'select(.log.level == "ERROR")' | tail -1 \
  | jq -r '.message, (.error.stack_trace | split("\n") | map(select(startswith("Caused by"))) | .[])'
```

Observado com a senha da role de migration errada:

```text
Application run failed
Caused by: liquibase.exception.LiquibaseException: liquibase.exception.DatabaseException: org.postgresql.util.PSQLException: FATAL: password authentication failed for user "nexus_migrator"
Caused by: liquibase.exception.DatabaseException: org.postgresql.util.PSQLException: FATAL: password authentication failed for user "nexus_migrator"
Caused by: org.postgresql.util.PSQLException: FATAL: password authentication failed for user "nexus_migrator"
```

Com o PostgreSQL parado, a última causa foi `java.net.UnknownHostException: postgres`. Com
checksum divergente, as três causas terminam em `ValidationFailedException: Validation Failed:`,
sem o detalhe (que está no item 2). Com precondição reprovada, a cadeia observada foi:

```text
Application run failed
Caused by: liquibase.exception.MigrationFailedException: Migration failed for changeset db/changelog/platform/schema-privileges-baseline.sql::platform-schema-privileges-baseline::nexus:
Caused by: liquibase.exception.PreconditionFailedException: Preconditions Failed
```

(recortada: antes dessas duas há três causas que repetem a primeira, embrulhada em
`LiquibaseException` e `CommandExecutionException`).

4. Estado registrado pelo Liquibase, lido **como a role de migration**. A senha vem da variável
   de ambiente do container; não aparece no comando nem na saída:

```bash
docker compose exec -T postgres sh -c 'PGPASSWORD="$NEXUS_DB_MIGRATOR_PASSWORD" psql --host 127.0.0.1 --username nexus_migrator --dbname nexus -x -c "select id, author, filename, dateexecuted, orderexecuted, exectype, md5sum, liquibase from databasechangelog order by orderexecuted" -c "select * from databasechangeloglock"'
```

Saída observada em estado saudável:

```text
-[ RECORD 1 ]-+-----------------------------------------------------
id            | platform-schema-privileges-baseline
author        | nexus
filename      | db/changelog/platform/schema-privileges-baseline.sql
dateexecuted  | 2026-12-20 11:47:31.20394
orderexecuted | 1
exectype      | EXECUTED
md5sum        | 9:7edd5ba15a89a185080258719bc8948a
liquibase     | 5.0.4

-[ RECORD 1 ]--
id          | 1
locked      | f
lockgranted |
lockedby    |
```

Lock preso aparece como `locked = t`, com `lockgranted` e `lockedby` preenchidos. Se o comando
falhar com `password authentication failed`, o problema é credencial.

A role de runtime não lê essas tabelas, por desenho. Observado com `nexus_app`:
`ERROR:  permission denied for table databasechangelog`. As duas tabelas pertencem a
`nexus_migrator`.

5. Há uma migration realmente em execução? Sessões da role de migration:

```bash
docker compose exec -T postgres psql --username postgres --dbname nexus -At -c \
  "select usename, state, left(query, 100) from pg_stat_activity where usename = 'nexus_migrator'"
```

Observado enquanto a aplicação esperava o lock (a sessão é da própria aplicação em espera):

```text
nexus_migrator|idle in transaction|SET LOCAL SEARCH_PATH TO public, "$user","public"
```

6. As roles que as migrations pressupõem existem? O changeset de base exige `nexus_app` e
   `nexus_lookup` (`expectedResult:2`, `onFail:HALT`):

```bash
docker compose exec -T postgres psql --username postgres --dbname nexus -At -c \
  "select rolname, rolcanlogin, rolsuper, rolbypassrls from pg_roles where rolname like 'nexus_%' order by 1"
```

Saída observada em estado saudável (nome, pode conectar, superusuário, `BYPASSRLS`):

```text
nexus_app|t|f|f
nexus_lookup|f|f|f
nexus_migrator|t|f|f
```

## Causas prováveis

| Causa | Observada? | Assinatura |
|---|---|---|
| PostgreSQL inacessível na inicialização | Sim | Última causa `java.net.UnknownHostException: postgres` |
| Senha de `nexus_migrator` não confere com a do volume | Sim | `FATAL: password authentication failed for user "nexus_migrator"` |
| Checksum de changeset aplicado diverge do arquivo | Sim | `Validation Failed: 1 changesets check sum ... was: ... but is now: ...` |
| Lock do changelog preso, com changeset pendente | Sim | `Waiting for changelog lock....` a cada 10 s; `restartCount=0` |
| Precondição de changeset reprovada (role `nexus_lookup` ausente) | Sim | Causa `PreconditionFailedException: Preconditions Failed`; no stack trace, `SQL Precondition failed.  Expected '2' got '1'` |
| Volume provisionado antes do schema `lookup` (`ISO-03`) | Sim | `Running Changeset: ...restricted-lookup-schema.sql::tenant-isolation-restricted-lookup-schema::nexus`, seguido de `encountered an exception` e `SQL Precondition failed.  Expected '1' got '0'`; resumo `Run: 0`, `Previously run: 1` |
| Erro de SQL em changeset novo | Não | Ver "Não validado em runtime" |

Um checksum diverge por dois motivos, e a recuperação é oposta em cada um:

- **O arquivo do changeset foi editado depois de aplicado** (o caso comum, e uma violação da
  regra de imutabilidade): o lado errado é o arquivo.
- **O valor gravado no banco foi alterado** (restauração parcial, edição manual): o lado errado é
  o banco. Foi este o caso injetado.

Sobre o lock: **um lock preso não impede a inicialização quando não há nada a migrar.** Com
`locked = t` e nenhum changeset pendente, a aplicação iniciou normalmente em 2,7 s e a linha
continuou marcada como presa. O lock só bloqueia quando existe changeset pendente, ou seja, na
implantação seguinte que trouxer uma migration.

## Recuperação

Em todos os casos **não reinicie a aplicação manualmente**: em falha, a política de reinício a
traz de volta na tentativa seguinte; em espera, ela prossegue sozinha.

**PostgreSQL inacessível:**

```bash
docker compose start postgres
```

**Senha da role de migration divergente** (valor lido da variável de ambiente dentro do
container, por `\getenv`):

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
\getenv migrator_password NEXUS_DB_MIGRATOR_PASSWORD
alter role nexus_migrator password :'migrator_password';
SQL
```

**Checksum divergente.** Primeiro decida qual lado está errado, comparando o arquivo do changeset
com o histórico do Git (`git log --follow -- <arquivo do changeset>`).

- Arquivo editado: reverter o arquivo ao conteúdo aplicado, reconstruir a imagem e subir de novo;
  a mudança desejada vira um changeset novo. **Não validado** aqui (exige reconstruir a imagem).
  Nunca "resolver" alterando o banco: isso esconde que o esquema real difere do arquivo.
- Valor do banco alterado, arquivo íntegro: regravar o valor que o Liquibase informa em `is now`,
  como a role de migration. O `and md5sum = ...` limita o `UPDATE` à linha com o valor errado:

```bash
docker compose exec -T postgres sh -c 'PGPASSWORD="$NEXUS_DB_MIGRATOR_PASSWORD" psql --host 127.0.0.1 --username nexus_migrator --dbname nexus -At -c "update databasechangelog set md5sum = '"'"'<valor de is now>'"'"' where id = '"'"'<id do changeset>'"'"' and md5sum = '"'"'<valor de was>'"'"'" -c "select id, md5sum from databasechangelog"'
```

Saída observada: `UPDATE 1` e a linha do changeset com o valor corrigido.

**Lock preso.** Só libere depois de confirmar, pelo item 5 do Diagnóstico, que não há outra
migration em execução (outra instância da aplicação ou um cliente conectado como
`nexus_migrator` além da instância em espera). Liberar um lock de uma migration em andamento
permite duas migrations simultâneas.

```bash
docker compose exec -T postgres sh -c 'PGPASSWORD="$NEXUS_DB_MIGRATOR_PASSWORD" psql --host 127.0.0.1 --username nexus_migrator --dbname nexus -At -c "update databasechangeloglock set locked = false, lockgranted = null, lockedby = null where id = 1" -c "select id, locked, lockgranted, lockedby from databasechangeloglock"'
```

Saída observada: `UPDATE 1` e `1|f||`. A aplicação em espera adquiriu o lock na verificação
seguinte e concluiu a inicialização.

**Precondição reprovada por role ausente.** A precondição do changeset de base protege a regra de
que roles são provisionadas pela infraestrutura. A correção é provisionar a role que falta com as
mesmas instruções de `infra/postgres/init/10-provision-roles.sh`, nunca afrouxar a precondição.
Para `nexus_lookup` (a role removida na injeção):

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
create role nexus_lookup nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant nexus_lookup to nexus_migrator with inherit false, set true;
SQL
```

**Atualização para o ciclo de vida das organizações (`GOV-35`).** Um banco criado antes do
`GOV-35` não tem as roles `nexus_lifecycle` e `nexus_platform_operator`; a precondição do changeset
`organizations-lifecycle-roles-preconditions` interrompe a migração sem aplicar nada. Provisionar uma
vez, com as mesmas instruções do script de infraestrutura, e rodar o job de migração de novo:

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
create role nexus_lifecycle nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant nexus_lifecycle to nexus_migrator with inherit false, set true;
create role nexus_platform_operator nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant connect on database nexus to nexus_platform_operator;
SQL
```

Operadores cadastrados antes do `GOV-35` não têm login e não conseguem agir: cadastrar cada um de
novo pelo [runbook de suspensão](organization-suspension.md) e desativar o registro antigo.

**Atualização para o tratamento de pagamentos (`PAY-06`).** Um banco criado antes do tratamento operacional não tem
as roles `nexus_payment_operations` e `nexus_payment_operator`; a precondição do changeset
`payments-operations-roles-preconditions` interrompe a migração sem aplicar nada. Provisionar uma vez, com as mesmas
instruções do script de infraestrutura, e rodar o job de migração de novo:

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
create role nexus_payment_operations nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant nexus_payment_operations to nexus_migrator with inherit false, set true;
create role nexus_payment_operator nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant connect on database nexus to nexus_payment_operator;
SQL
```

Nenhum operador ganha acesso aos pagamentos com isso: cada pessoa é autorizada pelo
[runbook de tratamento](payment-treatment.md#cadastrar-um-operador-de-pagamentos-administrador).

Executado em 2026-12-29 sobre um banco criado pela `main` em `d78cb9c` (86 changesets). O job novo parou na
precondição, com os mesmos 86 changesets e o lock livre; depois do bloco acima, aplicou os 14 que faltavam (100). A
impressão digital do catálogo ficou igual à de um banco criado do zero, nas 527 linhas.

**Atualização para o nome de exibição (ADR-015).** Um banco criado antes do `GOV-27` não tem a role
`nexus_profile_writer` nem o schema `identity_profile`; a precondição do changeset
`identity-display-name-preconditions` interrompe a migração sem aplicar nada. Provisionar uma vez,
com as mesmas instruções do script de infraestrutura, e rodar o job de migração de novo:

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
create role nexus_profile_writer nologin
  nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant nexus_profile_writer to nexus_migrator with inherit false, set true;
create schema identity_profile authorization nexus_migrator;
SQL
```

Saída observada: `CREATE ROLE` e `GRANT ROLE`. Como a falha aconteceu antes de qualquer alteração
(`databasechangelog` com zero linhas, lock livre), a tentativa seguinte aplicou o changeset
inteiro. No ambiente local, quando o volume não tem nada a preservar, apagar o volume
([recuperação do ambiente](development-environment-recovery.md), nível 4) reexecuta o script de
provisionamento completo.

**Schema `lookup` ausente** (volume criado antes de `ISO-03`). O script de provisionamento só roda
quando o volume é criado; volumes anteriores não têm o schema que ele passou a criar, e a role de
migrations não pode criá-lo (não tem `CREATE` no banco, por desenho). A correção é a mesma
instrução do script, como superusuário, nunca dar `CREATE` no banco a `nexus_migrator` nem afrouxar
a precondição:

```bash
docker compose exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "create schema if not exists lookup authorization nexus_migrator"'
```

Saída observada: `CREATE SCHEMA`. A falha acontece antes de qualquer alteração do changeset, então
a tentativa seguinte o aplica inteiro. Conferência:

```bash
docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -c "select id from public.databasechangelog order by orderexecuted" -c "select nspname, pg_get_userbyid(nspowner), nspacl from pg_namespace where nspname = '"'"'lookup'"'"'"'
```

Esperado: `platform-schema-privileges-baseline`, `tenant-isolation-restricted-lookup-schema` e
`lookup|nexus_migrator|{nexus_migrator=UC/nexus_migrator,nexus_app=U/nexus_migrator}` (nada para
`PUBLIC` nem para `nexus_lookup`). Desde o `PAY-06` aparece também `nexus_payment_operations=U`.

Para as causas não observadas não há procedimento validado. Regra que vale para todas: a correção
de um changeset aplicado é um changeset novo.

## Verificação

```bash
docker compose up --detach --build --wait
docker compose logs --no-log-prefix --since 2m app | grep '^{' \
  | jq -r 'select(.log.logger | startswith("liquibase")) | [.log.level, .message] | @tsv'
scripts/smoke-test.sh
```

Linhas observadas quando a migration está em dia:

```text
INFO  Reading from public.databasechangelog
INFO  Database is up to date, no changesets to execute
INFO  UPDATE SUMMARY
INFO  Run:                          0
INFO  Previously run:               1
INFO  Total change sets:            1
INFO  Command execution complete
```

Linhas observadas quando um changeset é aplicado depois de liberar o lock:

```text
INFO  Successfully acquired change log lock
INFO  Running Changeset: db/changelog/platform/schema-privileges-baseline.sql::platform-schema-privileges-baseline::nexus
INFO  ChangeSet db/changelog/platform/schema-privileges-baseline.sql::platform-schema-privileges-baseline::nexus ran successfully in 14ms
INFO  Run:                          1
INFO  Liquibase: Update has been successful. Rows affected: 0
INFO  Successfully released change log lock
```

Em seguida, `Started NexusApplication in ... seconds` e `smoke test passed`.

## Prevenção

- Changeset aplicado é imutável; revisão de PR deve barrar alteração em arquivo de migration já
  integrado.
- Depois de um incidente, conferir `databasechangeloglock`: um lock preso só trava a implantação
  seguinte. A métrica `nexus_migration_lock_held` o mostra antes disso, e `NexusMigrationLockHeld`
  avisa. Limite: quem mede é a aplicação, então sem aplicação no ar só há `NexusTelemetryMissing`.
- O job `migration-upgrade` da branch principal (aplicar as migrations sobre um banco no estado
  da versão anterior) está previsto em [estratégia de CI/CD](../CI_CD_STRATEGY.md), seção 3, e
  ainda não existe.
- Roles são provisionadas pela infraestrutura, nunca por migration
  (`infra/postgres/init/10-provision-roles.sh`).

## Validação em runtime

Executado em 2026-12-20 no Compose local (Liquibase 5.0.4, PostgreSQL 17.12, Docker 29.9.3,
x86_64, sandbox de nuvem), em três rodadas:

- 12:58 a 13:01 UTC, imagem da aplicação construída do commit `79603d2`: conexão e credencial.
- 17:15 a 17:18 UTC, imagem reconstruída no intervalo (id `sha256:d688e51b65ba`, já com o
  contexto de tenant por transação: o jar da imagem contém `JdbcTenantTransactionRunner`):
  checksum e lock.
- 17:21 a 17:22 UTC, mesma imagem, volume novo: precondição.

`docker compose up` foi executado com `--no-build`, pelo motivo de proxy do sandbox.

| Falha injetada | Como | Observado | Recuperação e tempo medido |
|---|---|---|---|
| Banco fora na inicialização | `docker compose stop postgres` e `docker compose restart app` | `Application run failed`, bean `liquibase`, causa `UnknownHostException: postgres`; `restartCount` 7 em cerca de 35 s | `docker compose start postgres`: readiness `200` em 4,0 s, sem ação sobre a aplicação |
| Senha da role de migration errada | `ALTER ROLE nexus_migrator PASSWORD` com valor aleatório, como superusuário, e `docker compose restart app` | Ciclo de reinício com `password authentication failed for user "nexus_migrator"`; `up --wait` retornou 1 em 1,2 s | Realinhamento com `\getenv`: readiness `200` em 7,2 s |
| Checksum divergente | `update databasechangelog set md5sum = '9:000...0'` como `nexus_migrator`, e `docker compose restart app` | Readiness `200` até reiniciar. Depois: `restartCount` 3 em 10 s; mensagem `was: 9:000...0 but is now: 9:7edd5ba1...` em `INFO`; `up --wait` retornou 1 em 1,2 s com `container nexus-saas-app-1 is unhealthy` | `UPDATE` de volta ao valor de `is now`: readiness `200` em 3,2 s, pela política de reinício |
| Lock preso, nada a migrar | `update databasechangeloglock set locked = true, ...` e `docker compose restart app` | Aplicação iniciou em 2,7 s e ficou `healthy`; a linha continuou `locked = t` | Nenhuma necessária para subir |
| Lock preso, changeset pendente | Lock mantido e registro do changeset de base removido de `databasechangelog` (o changeset é idempotente: só `REVOKE` e `GRANT`), e `docker compose restart app` | `Waiting for changelog lock....` a cada 10 s durante os 50 s observados; porta derrubando conexões; `health: starting`; `restartCount=0` | `UPDATE` liberando o lock: lock adquirido na verificação seguinte, changeset executado em 14 ms, readiness `200` em 1,1 s, sem reiniciar |
| Schema `lookup` ausente | Volume existente, criado antes de `ISO-03` (só com `platform-schema-privileges-baseline`); imagem reconstruída com o código de `ISO-03` e `docker compose up --detach --no-build --no-deps --force-recreate app` | Ciclo de reinício (`Restarting (1)`); `SQL Precondition failed.  Expected '1' got '0'` no changeset `tenant-isolation-restricted-lookup-schema`; `Run: 0`, `Previously run: 1` | `create schema if not exists lookup authorization nexus_migrator` como superusuário; a aplicação foi reiniciada manualmente para encurtar a espera e ficou `healthy` em até 6 s (a política de reinício faria o mesmo; esse caminho não foi cronometrado); changeset `EXECUTED`; ACL como na conferência acima; `smoke test passed` (18 de 18) |
| Precondição reprovada | Volume novo; só o PostgreSQL iniciado; `drop role nexus_lookup` como superusuário, antes da primeira migration; depois `up --wait` | `up --wait` retornou 1 depois de 19,9 s com `container nexus-saas-app-1 is unhealthy`; ciclo de reinício (`restartCount` 3 e, pouco depois, 5); causa `PreconditionFailedException: Preconditions Failed`; no stack trace, `Expected '2' got '1'`; lock liberado e `databasechangelog` com zero linhas depois da falha | `create role` e `grant` acima: readiness `200` em 1,0 s, pela política de reinício; `up --wait` retornou 0; changeset registrado como `EXECUTED` com o checksum original; `smoke test passed` |

Estado do banco ao fim das injeções de checksum e de lock: checksum original, lock livre,
changeset de base registrado de novo. Depois de todas as injeções o volume foi apagado e recriado
([recuperação do ambiente](development-environment-recovery.md), nível 4): o banco atual não
guarda nenhum resíduo delas.

Também executado, sem injeção: leitura das duas tabelas como `nexus_migrator`; recusa da mesma
leitura como `nexus_app`; dono das tabelas.

Achados registrados, não corrigidos:

- **O motivo da falha de validação sai em `INFO`** (`liquibase.ui`, com o texto
  `ERROR: Exception Primary Reason`). Quem filtra o log por `ERROR` ou `WARN` não encontra o
  changeset nem os checksums.
- **A precondição reprovada não é identificada na mensagem**: `Preconditions Failed`, sem a
  consulta nem os valores, que só estão no stack trace.
- **Um lock preso passa despercebido** enquanto não houver changeset pendente. Corrigido em
  2026-12-26 com o alerta `NexusMigrationLockHeld` (`OBS-07`).

## Não validado em runtime

Nenhum item abaixo foi injetado; não os trate como procedimento.

- **Checksum divergente por arquivo editado**: reverter o arquivo e reconstruir a imagem. Só o
  caso em que o valor do banco é o lado errado foi exercitado.
- **Precondição reprovada em outros cenários**: ausência de `nexus_app` (role com senha, cuja
  recriação exige também os privilégios de conexão do script de provisionamento), e role removida
  de um banco que já tem o changeset aplicado. Só a ausência de `nexus_lookup` em banco novo foi
  injetada.
- **Fim da espera pelo lock.** A espera foi interrompida aos 50 s pela liberação do lock; o que
  acontece quando o Liquibase desiste de esperar não foi observado.
- **Erro de SQL em changeset novo** e migration parcialmente aplicada.
- Upgrade de migrations sobre um banco com dados, rollback de versão da aplicação com esquema já
  migrado, duas instâncias iniciando ao mesmo tempo, e qualquer ambiente que não seja o Compose
  local.
- A máquina de referência de 4 GB (`FND-10`) e arm64.
