# Runbook: a aplicação não alcança o PostgreSQL

> **Summary (EN):** The backend cannot use the database: PostgreSQL stopped, PostgreSQL hung, or
> wrong credentials of the runtime role (`nexus_app`) or of the migration role
> (`nexus_migrator`). With the application already running, readiness turns `503` and liveness
> stays `200`. At startup the application crash-loops, because Liquibase runs first. Two things are
> easy to misread: a wrong runtime password does **not** stop startup (Docker reports `healthy`
> and `docker compose up --wait` succeeds while readiness is `DOWN`), and a crash-looping
> container shows as `running (health: starting)`. Each case below was injected and recovered on
> 2026-12-20. True pool saturation could not be reproduced.

Relacionados: [falha de readiness](readiness-failure.md) (como achar o componente que falha),
[falha de migration](migration-failure.md) (Liquibase conecta, mas a migration falha).

## Sintoma

| Situação | O que se vê |
|---|---|
| Aplicação em execução, banco inacessível | `/actuator/health/readiness` e `/actuator/health` respondem `503` com `{"status":"DOWN"}`; `/actuator/health/liveness` continua `200` |
| Aplicação iniciando, banco inacessível ou senha da role de migration errada | Porta 8080 recusa ou derruba a conexão (`curl: (7)` ou `curl: (56)`); o container reinicia sem parar |
| Senha da role de runtime errada | Aplicação inicia normalmente e o container fica `healthy`; só a readiness acusa `503` |

## Impacto

- Com o banco fora, nenhuma operação que dependa de dados funciona. Hoje ainda não existe rota de
  negócio: o único efeito visível por HTTP é a readiness. Um orquestrador que consulte a
  readiness tira a instância de rotação; o Compose local **não consulta**.
- A autenticação não depende do banco: com o PostgreSQL parado, um token válido continuou sendo
  aceito em `/api/v1/**` (`404 request.route_not_found`).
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
| `org.postgresql.util.PSQLException: FATAL: password authentication failed for user "nexus_migrator"`, dentro de `Error creating bean with name 'liquibase'` | Senha da role de migration não confere; a aplicação não inicia | sem resposta (reinício em ciclo) |

Com o PostgreSQL parado, `Connection is not available ... (total=0, ...)` também apareceu antes de
`UnknownHostException: postgres` em uma das execuções (a probe levou 3,0 s): vale a última causa.

Com a aplicação em execução, a linha de log é
`WARN DataSourceHealthIndicator  DataSource health check failed`, uma por probe de readiness. Na
inicialização, a linha é `ERROR SpringApplication  Application run failed`.

Leitura das estatísticas do pool na mensagem do HikariCP: `total=0` significa que o pool **não
tem conexão nenhuma** (o banco não responde). Saturação pela própria aplicação apareceria como
`total` igual ao máximo (8) e `active` igual a `total`; esse caso não foi reproduzido.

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

Nenhuma linha de `nexus_app` não é, sozinha, sinal de falha: o pool de runtime só é criado no
primeiro uso (ver Causas prováveis).

## Causas prováveis

| Causa | Observação |
|---|---|
| Container do PostgreSQL parado manualmente | A política `unless-stopped` não o religa |
| PostgreSQL travado (disco, host sem recursos) | Injetado aqui com `docker compose pause postgres` |
| `.env` recriado sem apagar o volume | As senhas do `.env` deixam de conferir com as gravadas no volume: a aplicação entrou em ciclo de reinício com `password authentication failed for user "nexus_migrator"`. Injetado na validação da [recuperação do ambiente de desenvolvimento](development-environment-recovery.md) |
| Container da aplicação sem rede | Observado depois de um `up` que falhou por porta ocupada; o PostgreSQL estava saudável |
| Senha de role alterada diretamente no banco | Injetado aqui com `ALTER ROLE` |
| Pool saturado pela aplicação | Não reproduzido: nenhuma rota atual segura uma conexão |

Dois comportamentos que mudam a leitura do incidente:

- **O pool de runtime é criado no primeiro uso, não na inicialização.** Só o Liquibase conecta
  ao iniciar, e com a role de migration. Por isso uma senha errada de `nexus_app` não impede a
  inicialização.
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
tentativa seguinte.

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

Saída observada de cada comando: `ALTER ROLE`. A aplicação não precisou ser reiniciada.

Se o volume não tem nada a preservar, a alternativa é recriá-lo:
[recuperação do ambiente de desenvolvimento](development-environment-recovery.md).

## Verificação

```bash
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
docker compose ps --all
scripts/smoke-test.sh
```

Esperado: `{"status":"UP"} HTTP 200`, três containers `healthy` e `smoke test passed`. No log da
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
- Alerta de saturação do pool e de readiness depende das métricas e do pipeline de telemetria,
  ainda inexistentes (`OBS-02`, `OBS-03`).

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

Achado registrado, não corrigido: **credencial errada da role de runtime não é detectada na
inicialização**. O Docker marca o container como `healthy` e `docker compose up --wait` retorna
sucesso com a readiness em `DOWN`. A probe de readiness acusa; o smoke test a consulta, mas não
foi executado nesse estado.

## Não validado em runtime

- Saturação real do pool (`total=8, active=8`): exige uma rota que segure conexão, e ainda não
  existe rota de negócio. O sintoma descrito para esse caso é leitura da mensagem do HikariCP,
  não observação.
- Resposta `503` `platform.dependency_unavailable` em rota de negócio quando o banco falha
  (prevista no [catálogo de erros](../../api/ERROR_CATALOG.md)): não há rota que acesse o banco.
- Esgotamento de `max_connections` (40) no PostgreSQL.
- Falha das conexões antigas ao fim do `max-lifetime` (25 minutos) depois de uma troca de senha:
  o intervalo não foi aguardado.
- Banco gerenciado, falha de rede entre hosts, failover e qualquer ambiente de produção.
- A máquina de referência de 4 GB (`FND-10`) e arm64.
