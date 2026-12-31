# Runbook: a aplicação não alcança o PostgreSQL

> **Summary (EN):** The backend cannot use the database: PostgreSQL stopped, PostgreSQL hung, or
> wrong credentials of the runtime role (`nexus_app`) or of the migration role
> (`nexus_migrator`). With the application already running, readiness turns `503` and liveness
> stays `200`. A crash-looping container shows as `running (health: starting)`. Each case below
> was injected and recovered on 2026-12-20, when the application itself ran Liquibase at startup
> with the migration credential; then a wrong runtime password did **not** stop startup (Docker
> reported `healthy` and `docker compose up --wait` succeeded while readiness was `DOWN`). Since
> `GOV-36` (2026-12-26) migrations run in the separate `migrate` service: a database unreachable by
> it, or a wrong migration password, makes the job exit with status 1 and the application is not
> started; the application then checks at startup, as `nexus_app`, that its schema is current, so a
> wrong runtime password now stops startup too. The wrong migration password was observed on
> 2026-12-26 (migration-failure runbook); the other `GOV-36` cases and the `503` of a business
> route with PostgreSQL stopped were injected on 2026-12-30. True pool saturation could not be
> reproduced.

Relacionados: [falha de readiness](readiness-failure.md) (como achar o componente que falha),
[falha de migration](migration-failure.md) (o job de migrations conecta, mas um changeset falha).

## Sintoma

| Situação | O que se vê |
|---|---|
| Aplicação em execução, banco inacessível | `/actuator/health/readiness` e `/actuator/health` respondem `503` com `{"status":"DOWN"}`; `/actuator/health/liveness` continua `200` |
| Aplicação iniciando, banco inacessível | Porta 8080 recusa ou derruba a conexão (`curl: (7)` ou `curl: (56)`); o container reinicia sem parar |
| Subida com o banco inacessível ou senha da role de migration errada *(GOV-36)* | O serviço `migrate` termina com código 1 e a aplicação fica em `Created`, sem iniciar; a causa está em `docker compose logs migrate` (senha errada observada em 2026-12-26 no [runbook de falha de migration](migration-failure.md); banco parado observado em 2026-12-30: `migration job: The database migration did not complete: UnknownHostException: postgres`) |
| Senha da role de runtime errada | Observado em 2026-12-20: aplicação iniciava normalmente e o container ficava `healthy`; só a readiness acusava `503`. Desde o GOV-36, a aplicação já em execução continua assim até precisar de conexão nova, mas um reinício a deixa em ciclo de reinício: a verificação do schema conecta como `nexus_app` ao iniciar *(GOV-36, observado em 2026-12-30)* |

## Impacto

- Com o banco fora, nenhuma operação que dependa de dados funciona: as rotas de negócio respondem `503`
  `platform.dependency_unavailable`. Uma alteração que perdeu a conexão no instante do `COMMIT` responde
  `500` `platform.outcome_unknown`: ela pode ter sido gravada ([alteração em
  dúvida](#alteração-em-dúvida)). As páginas da interface continuam abrindo, sem dados. Um
  orquestrador que consulte a readiness tira a instância de rotação; o Compose local **não consulta**.
- A autenticação não depende do banco: com o PostgreSQL parado, um token válido continuou sendo
  aceito em `/api/v1/**` (em 2026-12-20, `404 request.route_not_found`; hoje, sem o scope de uma
  operação, `403 auth.access_denied`).
- O container da aplicação continua `healthy` para o Docker durante a queda do banco. É
  deliberado: o healthcheck da imagem usa só a liveness, para que uma queda do banco não faça o
  Docker matar um processo saudável ([`Dockerfile`](../../../Dockerfile)).

## Diagnóstico

1. Estado dos containers e contagem de reinícios:

```bash
docker compose ps --all
docker inspect nexus-saas-app-1 \
  --format 'status={{.State.Status}} exitCode={{.State.ExitCode}} restartCount={{.RestartCount}}'
```

Um container em ciclo de reinício **não** aparece como parado. Saída observada com o banco fora
durante a inicialização:

```text
NAME                    STATE     STATUS
nexus-saas-app-1        running   Up 2 seconds (health: starting)
nexus-saas-keycloak-1   running   Up 7 minutes (healthy)
nexus-saas-postgres-1   exited    Exited (0) 20 seconds ago

status=running exitCode=0 restartCount=4
```

Os sinais confiáveis são o tempo de atividade sempre de poucos segundos e `restartCount`
crescendo (foi de 0 a 7 em cerca de 35 s).

2. Probes, com o tempo de resposta:

```bash
curl -sS -w ' -> HTTP %{http_code} in %{time_total}s\n' http://127.0.0.1:8080/actuator/health/liveness
curl -sS -w ' -> HTTP %{http_code} in %{time_total}s\n' http://127.0.0.1:8080/actuator/health/readiness
```

Saída observada com o PostgreSQL parado:

```text
{"status":"UP"} -> HTTP 200 in 0.007261s
{"status":"DOWN"} -> HTTP 503 in 1.033717s
```

3. Causa no log da aplicação (requer `jq`):

```bash
docker compose logs --no-log-prefix --since 10m app | grep '^{' \
  | jq -r 'select(.error.stack_trace != null) | .error.stack_trace' \
  | grep -E '^Caused by' | sort | uniq -c
```

A última causa identifica o caso:

| Última causa observada | Caso | Tempo da probe de readiness |
|---|---|---|
| `java.net.UnknownHostException: postgres`, com o container do PostgreSQL `exited` | Container do PostgreSQL parado | 1,0 a 3,0 s |
| `java.net.UnknownHostException: postgres`, com o container do PostgreSQL `healthy` | Container da **aplicação** sem rede, depois de um `up` que falhou por porta ocupada. Ver [recuperação do ambiente](development-environment-recovery.md), seção "Porta ocupada" | sem resposta (reinício em ciclo) |
| `java.sql.SQLTransientConnectionException: nexus-runtime - Connection is not available, request timed out after 3000ms (total=0, active=0, idle=0, waiting=N)`, junto com `PSQLException: This connection has been closed.` | PostgreSQL travado: a conexão TCP existe e nada responde | 3,0 a 4,0 s |
| `org.postgresql.util.PSQLException: FATAL: password authentication failed for user "nexus_app"` | Senha da role de runtime não confere com a do banco | cerca de 1,0 s |
| `org.postgresql.util.PSQLException: FATAL: password authentication failed for user "nexus_migrator"`, dentro de `Error creating bean with name 'liquibase'` (observado em 2026-12-20, no log da aplicação). Desde o GOV-36 a aplicação não usa essa role: a falha aparece em `docker compose logs migrate`, como `migration job: The database migration did not complete: PSQLException: FATAL: password authentication failed for user "nexus_migrator"` (observado em 2026-12-26, [runbook de falha de migration](migration-failure.md)) | Senha da role de migration não confere; o job termina com código 1 e a aplicação não inicia | sem resposta (aplicação não iniciada) |

Com o PostgreSQL parado, `Connection is not available ... (total=0, ...)` também apareceu antes de
`UnknownHostException: postgres` em uma das execuções (a probe levou 3,0 s): vale a última causa.

Com a aplicação em execução, a linha de log é
`WARN DataSourceHealthIndicator  DataSource health check failed`, uma por probe de readiness. Na
inicialização, a linha é `ERROR SpringApplication  Application run failed`.

Leitura das estatísticas do pool na mensagem do HikariCP: `total=0` significa que o pool **não
tem conexão nenhuma** (o banco não responde). Saturação pela própria aplicação apareceria como
`total` igual ao máximo (8) e `active` igual a `total`; esse caso não foi reproduzido neste runbook.

4. Lado do banco:

```bash
docker compose logs --no-log-prefix --since 10m postgres | grep -v checkpoint | tail -20
```

Saída observada com senha errada:

```text
2026-12-20 13:00:06.896 UTC [119] FATAL:  password authentication failed for user "nexus_app"
2026-12-20 13:00:06.896 UTC [119] DETAIL:  Connection matched file "/var/lib/postgresql/data/pg_hba.conf" line 128: "host all all all scram-sha-256"
```

5. Sessões abertas, por role (o superusuário entra sem senha pelo socket local do container):

```bash
docker compose exec -T postgres psql --username postgres --dbname nexus -At -c \
  "select usename, application_name, state, count(*) from pg_stat_activity where datname = 'nexus' and usename is not null group by 1, 2, 3 order by 1"
```

Saída observada em estado saudável, depois de a readiness ter sido consultada:

```text
nexus_app|nexus-backend|idle|2
postgres|psql|active|1
```

Na validação de 2026-12-20, nenhuma linha de `nexus_app` não era, sozinha, sinal de falha: o pool
de runtime só era criado no primeiro uso. Desde o GOV-36 a verificação do schema abre o pool
durante a inicialização, então uma aplicação pronta já tem sessões de `nexus_app` (ver Causas
prováveis).

### Alteração em dúvida

Quem recebeu `500 platform.outcome_unknown`, ou ficou sem resposta durante a queda, quer saber se a
alteração valeu. A trilha de auditoria responde: o evento é gravado na mesma transação da alteração,
então os dois existem ou nenhum existe. O `correlationId` está na resposta que a pessoa recebeu e no
log:

```bash
docker compose logs app | grep -F "platform.outcome_unknown"
```

Com o banco de volta, como administrador, veja primeiro se a transação da pessoa ainda está aberta no
servidor. O PostgreSQL pode levar minutos para perceber que a conexão caiu, e até lá a alteração não
aparece na trilha:

```bash
docker compose exec -T postgres psql -X -U postgres -d nexus -P pager=off <<'SQL'
select pid, state, date_trunc('second', xact_start) as aberta_desde, left(query, 60) as comando
  from pg_stat_activity
 where usename = 'nexus_app' and xact_start is not null
 order by xact_start;
SQL
```

| O que se vê, em transações abertas antes da falha | O que fazer |
|---|---|
| Nenhuma linha | A consulta seguinte é conclusiva |
| `active`, com `COMMIT` no comando | O banco ainda está confirmando. Esperar e repetir |
| `idle in transaction` | O `COMMIT` nunca chegou ao banco. A alteração será desfeita quando ele notar a queda, e até lá segura os locks que tomou. Para desfazer agora: `select pg_terminate_backend(<pid>);` |

Só então procure o evento:

```bash
docker compose exec -T postgres psql -X -U postgres -d nexus -P pager=off \
  -v correlacao="'<correlationId da resposta>'" <<'SQL'
select e.occurred_at, e.tenant_id, e.action, e.resource_type, e.resource_id
  from public.audit_events e
 where e.correlation_id = :correlacao
 order by e.occurred_at;
SQL
```

| Resultado | Conclusão |
|---|---|
| `payment.created` | A compra foi gravada, e **nenhuma cobrança foi pedida** ao provedor. Um Pix se encerra sozinho em cerca de 32 minutos. Um cartão segura novas compras da organização até um operador agir: seguir [cartão cuja resposta se perdeu](payment-treatment.md#cartão-cuja-resposta-se-perdeu) |
| Qualquer outra linha | A alteração foi gravada. Não repetir |
| Nenhuma linha | Nada foi gravado, ou o pedido não mudava nada (o mesmo papel, um participante que já estava no projeto). Repetir segue a tabela do [catálogo de erros](../../api/ERROR_CATALOG.md), seção 3 |

Não corrija o banco à mão: não há estado intermediário a desfazer.

## Causas prováveis

| Causa | Observação |
|---|---|
| Container do PostgreSQL parado manualmente | A política `unless-stopped` não o religa |
| PostgreSQL travado (disco, host sem recursos) | Injetado aqui com `docker compose pause postgres` |
| `.env` recriado sem apagar o volume | As senhas do `.env` deixam de conferir com as gravadas no volume: a aplicação entrou em ciclo de reinício com `password authentication failed for user "nexus_migrator"`. Injetado na validação da [recuperação do ambiente de desenvolvimento](development-environment-recovery.md). Desde o GOV-36 a mesma falha para o serviço `migrate` (código 1) e a aplicação não é iniciada |
| Container da aplicação sem rede | Observado depois de um `up` que falhou por porta ocupada; o PostgreSQL estava saudável |
| Senha de role alterada diretamente no banco | Injetado aqui com `ALTER ROLE` |
| Pool saturado | Não injetado neste runbook. Outra sessão que tranca uma tabela o provoca: medido no laboratório de alertas ([observabilidade](../OBSERVABILITY.md), seção 5.1). Tratar em [vizinho barulhento](noisy-neighbor.md) |

Dois comportamentos que mudam a leitura do incidente:

- **A aplicação conecta como `nexus_app` já na inicialização (GOV-36).** Ela não executa mais
  migrations nem recebe a credencial da role de migration; antes de ficar pronta, a verificação de
  versão do schema (`SchemaCurrencyCheck`) consulta o banco pelo pool de runtime. Por isso uma
  senha errada de `nexus_app`, ou o banco inacessível, impede a inicialização. Na validação de
  2026-12-20, anterior a essa mudança, o pool só era criado no primeiro uso e só o Liquibase
  conectava ao iniciar, com a role de migration.
- **Trocar a senha de uma role não derruba as conexões já abertas.** Depois do `ALTER ROLE`, a
  readiness continuou `200` em três probes seguidas. A falha só aparece quando o pool precisa
  abrir conexão nova: no reinício da aplicação ou ao fim da vida das conexões (`max-lifetime` de
  25 minutos em `application.yaml`).

## Recuperação

**PostgreSQL parado:**

```bash
docker compose start postgres
```

Não é preciso reiniciar a aplicação. Se ela estiver em ciclo de reinício, volta sozinha na
tentativa seguinte. Se o banco estava parado durante a subida, o serviço `migrate` terminou com
código 1, não é reiniciado (`restart: "no"`) e a aplicação não foi iniciada: depois de religar o
banco, rodar de novo `docker compose up --detach --wait`.

**PostgreSQL travado (pausado):**

```bash
docker compose unpause postgres
```

**Senha de role divergente, com o volume a preservar.** O comando realinha a senha gravada no
banco com o valor com que o container do PostgreSQL foi criado (o do `.env`). A senha é lida da
variável de ambiente **dentro** do container por `\getenv`: não aparece na linha de comando nem
na saída.

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
\getenv app_password NEXUS_DB_APP_PASSWORD
alter role nexus_app password :'app_password';
SQL
```

Para a role de migration:

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
\getenv migrator_password NEXUS_DB_MIGRATOR_PASSWORD
alter role nexus_migrator password :'migrator_password';
SQL
```

Saída observada de cada comando: `ALTER ROLE`. A aplicação não precisou ser reiniciada. Desde o
GOV-36, depois de realinhar a senha da role de migration, rodar de novo
`docker compose up --detach --wait` para que o job de migrations execute e a aplicação inicie.

Se o volume não tem nada a preservar, a alternativa é recriá-lo:
[recuperação do ambiente de desenvolvimento](development-environment-recovery.md).

## Verificação

```bash
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
docker compose ps --all
scripts/smoke-test.sh
```

Esperado: `{"status":"UP"} HTTP 200`, três containers `healthy` (mais o serviço `migrate`,
encerrado com código 0) e `smoke test passed`. No log da
aplicação, a recuperação do pool aparece como:

```text
INFO  HikariDataSource  nexus-runtime - Starting...
INFO  HikariPool        nexus-runtime - Added connection org.postgresql.jdbc.PgConnection@71478ca8
INFO  HikariDataSource  nexus-runtime - Start completed.
```

## Prevenção

- Depois de `docker compose up --wait`, rodar sempre `scripts/smoke-test.sh`: o `--wait` olha o
  healthcheck do Docker (liveness) e retornou sucesso com a readiness em `DOWN`.
- Nunca recriar o `.env` sem apagar o volume do PostgreSQL (regra em `CLAUDE.md`, seção 12).
- Com o profile de observabilidade ligado, `NexusConnectionPoolSaturated` avisa que há requisições
  esperando conexão, e `NexusServerErrors`, que as respostas `5xx` passaram de 5%
  ([observabilidade](../OBSERVABILITY.md)). Não há alerta sobre a readiness, e nenhum alerta é enviado
  a alguém.

## Validação em runtime

Executado em 2026-12-20, entre 12:55 e 13:01 UTC, no Compose local (imagem construída do commit
`79603d2`, PostgreSQL 17.12, Docker 29.9.3, x86_64, sandbox de nuvem). As chamadas a
`docker compose up` usaram `--no-build` sobre imagem construída antes, porque o build neste
sandbox exige argumentos de proxy.

| Falha injetada | Como | Observado | Recuperação e tempo medido |
|---|---|---|---|
| Banco parado, aplicação em execução | `docker compose stop postgres` | Readiness `503` em 1,0 s; liveness `200`; container da aplicação `healthy`; `WARN DataSource health check failed`, causa `UnknownHostException: postgres`; token válido ainda aceito na API | `docker compose start postgres`: readiness `200` em 1,6 s, sem reiniciar a aplicação. Repetido às 17:32 UTC: readiness `503` em 3,0 s (a cadeia de causas trouxe também `Connection is not available ... (total=0, ...)` antes de `UnknownHostException: postgres`) e `200` em 3,8 s depois do `start` |
| Banco parado na inicialização | `docker compose stop postgres` e `docker compose restart app` | `Application run failed`, bean `liquibase`, causa `UnknownHostException: postgres`; `restartCount` 7 em cerca de 35 s; `docker compose ps` mostrando `running (health: starting)` | `docker compose start postgres`: readiness `200` em 4,0 s, sem ação sobre a aplicação |
| Banco travado | `docker compose pause postgres` | Readiness `503` em 4,0 s e depois 3,0 s; liveness `200` em 5 ms; 24 probes simultâneas, todas `503` entre 3,01 e 3,04 s; `Connection is not available ... (total=0, active=0, idle=0, waiting=N)` | `docker compose unpause postgres`: readiness `200` em 0,1 s. O container do PostgreSQL apareceu `unhealthy` logo após o `unpause` e voltou a `healthy` em até 12 s |
| Senha de `nexus_app` errada | `ALTER ROLE nexus_app PASSWORD` com valor aleatório, como superusuário | Readiness continuou `200` (3 probes). Após `docker compose restart app`: aplicação iniciou, container `healthy`, `docker compose up --detach --no-build --wait` retornou 0, readiness `503` com `password authentication failed for user "nexus_app"` | Realinhamento com `\getenv`: readiness `200` em 0,16 s, sem reiniciar a aplicação |
| Senha de `nexus_migrator` errada | `ALTER ROLE nexus_migrator PASSWORD` com valor aleatório | Readiness `200` até reiniciar. Após `docker compose restart app`: ciclo de reinício, `password authentication failed for user "nexus_migrator"`; `docker compose up --detach --no-build --wait` retornou 1 em 1,2 s com `container nexus-saas-app-1 is unhealthy` | Realinhamento com `\getenv`: readiness `200` em 7,2 s, pela política de reinício |

Os dois casos acrescentados à tabela de causas (`.env` recriado com o volume mantido e container
da aplicação sem rede) foram observados entre 17:19 e 17:22 UTC, com a imagem reconstruída no
intervalo (id `sha256:d688e51b65ba`); injeção, saídas e tempos estão em
[recuperação do ambiente de desenvolvimento](development-environment-recovery.md).

Todas essas execuções antecedem o GOV-36 ([ADR-018](../../adr/ADR-018-separate-migration-job.md)).
Com o código atual, três linhas da tabela mudam: "banco parado na inicialização" falha na
verificação do schema, e não no bean `liquibase`; "senha de `nexus_app` errada" deixa a aplicação
em ciclo de reinício; "senha de `nexus_migrator` errada" não afeta a aplicação em execução nem o seu
reinício, porque ela não recebe essa credencial, e só aparece na próxima execução do serviço
`migrate`. As duas primeiras foram provocadas em 2026-12-30:

| Falha injetada | Como | Observado | Recuperação e tempo medido |
|---|---|---|---|
| Banco parado, rota de negócio | `docker compose stop postgres`, sessão de navegador aberta | `GET /app/api/v1/organizations`: `503` `platform.dependency_unavailable`; a página `/organizations` continua `200`; readiness `503`. No log, avisos do HikariCP (`Failed to validate connection`) e a entrada do problema | `docker compose start postgres`: readiness `200` em menos de 1 s e a mesma requisição `200`, com a mesma sessão |
| Banco parado na inicialização | `docker compose stop postgres` e `docker compose restart app` | Ciclo de reinício (6 vezes em 30 s): bean `schemaCurrencyCheck`, causa `UnknownHostException: postgres` | `docker compose start postgres`: readiness `200` em cerca de 5 s, sem ação sobre a aplicação |
| Senha de `nexus_app` errada | Container da aplicação recriado com `NEXUS_DB_APP_PASSWORD` diferente | Ciclo de reinício (5 vezes em 25 s), `password authentication failed for user "nexus_app"`; `docker compose up --wait` termina com código 1 em 13 s | Container recriado com a senha certa: `healthy` |
| Banco parado, job de migrations | `docker compose run --rm --no-deps migrate` | Código 1 em 1 s, com a causa em uma linha: `migration job: The database migration did not complete: UnknownHostException: postgres` | O job não altera nada; rodar de novo com o banco no ar |

As consultas da seção [Alteração em dúvida](#alteração-em-dúvida) foram executadas em 2026-12-31, na
imagem do `R-19`, com duas transações abertas como `nexus_app` e um gatilho de laboratório que
atrasava o `COMMIT`:

| Situação provocada | Observado |
|---|---|
| Transação parada antes do `COMMIT` | `idle in transaction` na primeira consulta. `pg_terminate_backend` devolveu `t`, a sessão recebeu `FATAL: terminating connection due to administrator command` e nada foi gravado |
| `COMMIT` em andamento | `active`, com `COMMIT` no comando. Terminou sozinha, e a linha ficou gravada |
| Nenhuma transação aberta | Nenhuma linha |
| Busca na trilha | Uma linha para o código de um projeto criado; nenhuma para um código que não existe |

Achado registrado em 2026-12-20: **credencial errada da role de runtime não era detectada na
inicialização**. O Docker marcava o container como `healthy` e `docker compose up --wait` retornava
sucesso com a readiness em `DOWN`. A probe de readiness acusava; o smoke test a consulta, mas não
foi executado nesse estado. Desde o GOV-36 a verificação do schema conecta como `nexus_app` durante
a inicialização, e a credencial errada impede a subida (observado em 2026-12-30, tabela acima).

## Não validado em runtime

- Saturação do pool (`total=8, active=8`) como caso deste runbook: a mensagem do HikariCP descrita
  para ela é leitura, não observação. O laboratório de alertas a provoca com uma tabela trancada, e
  mede o alerta, não a mensagem.
- Esgotamento de `max_connections` (40) no PostgreSQL.
- Falha das conexões antigas ao fim do `max-lifetime` (25 minutos) depois de uma troca de senha:
  o intervalo não foi aguardado.
- Banco gerenciado, falha de rede entre hosts, failover e qualquer ambiente de produção.
- A máquina de referência de 4 GB (`FND-10`) e arm64.
