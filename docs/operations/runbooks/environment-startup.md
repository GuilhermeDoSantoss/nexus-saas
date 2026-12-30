# Runbook: subida do ambiente local

> **Summary (EN):** Bringing up the local Compose environment (PostgreSQL, Keycloak, the one-shot
> migration job and the backend) and confirming it is healthy.
> `docker compose up --detach --build --wait` returning zero is **not** proof of health: it
> follows Docker's healthcheck, which is liveness only, and it returned success with readiness
> `DOWN`. The proof is `scripts/smoke-test.sh`. The whole path was executed
> on 2026-12-20 starting from no containers, no volume and no `.env` (generate `.env`, start,
> probes, smoke test), as well as the start over an existing volume and the failure signatures.
> The image build itself (`--build`) was not exercised through Compose in this sandbox.
> Since `GOV-36` (2026-12-26) the backend no longer runs Liquibase: the `migrate` service applies
> the changelog with the migration role and exits, and the backend starts only after it exits with
> status 0, holding the runtime credential alone. The log sequences and the runtime validation
> below were recorded on 2026-12-20, before that change; rows and notes marked `GOV-36` describe
> the current behaviour, observed on 2026-12-26 (migration-failure runbook) and on 2026-12-30
> (startup with the job, wrong runtime password).

Relacionados: [recuperação do ambiente de desenvolvimento](development-environment-recovery.md)
(ambiente quebrado), [a aplicação não alcança o PostgreSQL](postgresql-connection-failure.md),
[falha de migration](migration-failure.md), [falha de readiness](readiness-failure.md).

## Sintoma

Quando usar: checkout novo, máquina reiniciada, ou containers do projeto parados.

```bash
docker compose ps --all
```

Nenhum serviço listado, ou serviços em `exited`, indicam que o ambiente não está no ar. Se o
comando falhar com `required variable ... is missing a value: set ... in .env`, falta o `.env`
(primeiro item do procedimento).

## Impacto

Sem o ambiente, não há como executar o smoke test, o backend no host com a infraestrutura do
Compose, nem validar em runtime qualquer mudança. Os testes unitários e de arquitetura
(`./gradlew :backend:test`) não dependem dele.

## Diagnóstico

Pré-condições, antes de subir:

| Pré-condição | Como conferir |
|---|---|
| Docker em execução, com Compose | `docker version --format '{{.Server.Version}}'` e `docker compose version` |
| Diretório correto | Executar a partir da raiz do repositório: o projeto Compose se chama `nexus-saas` ([`compose.yaml`](../../../compose.yaml)) |
| Arquivo `.env` presente | `ls .env` (o arquivo é ignorado pelo Git; nunca imprima o conteúdo) |
| Portas livres em `127.0.0.1` | 8080 (aplicação), 5432 (PostgreSQL), 8081 (Keycloak), ou os valores de `NEXUS_HTTP_PORT`, `NEXUS_DB_PORT` e `KEYCLOAK_PORT` |

Variáveis obrigatórias do `.env` (somente os nomes): `POSTGRES_SUPERUSER_PASSWORD`,
`NEXUS_DB_MIGRATOR_PASSWORD`, `NEXUS_DB_APP_PASSWORD`, `KEYCLOAK_ADMIN_PASSWORD`,
`NEXUS_BFF_CLIENT_SECRET`, `NEXUS_M2M_CLIENT_SECRET`. Modelo em
[`.env.example`](../../../.env.example).

## Causas prováveis

Sinais de falha na subida e onde tratar cada um. Os sinais sem marca foram observados em
2026-12-20; os marcados com *(GOV-36)* vêm do job de migrations separado
([ADR-018](../../adr/ADR-018-separate-migration-job.md)): as duas primeiras assinaturas foram
registradas em 2026-12-26 no [runbook de falha de migration](migration-failure.md); a da senha da
role de runtime foi provocada em 2026-12-30.

| Sinal | Causa | Tratar em |
|---|---|---|
| Todo comando `docker compose` termina com `required variable NEXUS_DB_APP_PASSWORD is missing a value: set NEXUS_DB_APP_PASSWORD in .env` | `.env` ausente | Primeiro item do procedimento |
| `up` termina com `failed to bind host port 127.0.0.1:8080/tcp: address already in use`; a aplicação fica em `Created` | Porta do host ocupada | [Recuperação do ambiente](development-environment-recovery.md), seção "Porta ocupada" |
| `up` termina com código 1 e `service "migrate" didn't complete successfully: exit 1`; a aplicação fica em `Created`, sem iniciar *(GOV-36)* | O job de migrations não conectou ao banco ou um changeset falhou; `docker compose logs migrate` traz a linha `migration job: ...` com a causa | [PostgreSQL](postgresql-connection-failure.md), [migration](migration-failure.md) |
| A aplicação termina na inicialização com `The database schema is behind the application: ... Run the migration job first.` *(GOV-36)* | Algum changeset do changelog empacotado na aplicação não está aplicado: o job não rodou ou aplicou um changelog mais antigo | [migration](migration-failure.md) |
| `password authentication failed for user "nexus_migrator"` logo depois de recriar o `.env` (observado em 2026-12-20 no log da aplicação; desde o GOV-36, no log do serviço `migrate`, que termina com código 1 e impede a aplicação de iniciar) | Volume inicializado com as senhas do `.env` anterior | [Recuperação do ambiente](development-environment-recovery.md) |
| Ciclo de reinício com `UnknownHostException: postgres` e o PostgreSQL `healthy` | Container da aplicação sem rede, depois de uma falha de porta | [Recuperação do ambiente](development-environment-recovery.md), seção "Porta ocupada" |
| Observado em 2026-12-20: `up --wait` retorna 0, três containers `healthy`, e a readiness responde `503`. Desde o GOV-36: o `migrate` conclui, mas a aplicação entra em ciclo de reinício com `password authentication failed for user "nexus_app"`, porque a verificação do schema consulta o banco como `nexus_app` durante a inicialização; `up --wait` termina com código 1 e `container nexus-saas-app-1 is unhealthy` *(GOV-36, observado em 2026-12-30)* | Senha da role de runtime (`nexus_app`) não confere com a do volume | [PostgreSQL](postgresql-connection-failure.md) |
| `docker compose ps` mostra a aplicação sempre `Up N seconds (health: starting)` | Ciclo de reinício; conferir `restartCount` | [PostgreSQL](postgresql-connection-failure.md) |
| Token não é emitido ou a API responde `503` a um token válido | Keycloak fora do ar | [Keycloak](keycloak-unavailable.md) |

O smoke test foi executado em um estado de falha (aplicação em ciclo de reinício e Keycloak ainda
iniciando) e terminou com `smoke test FAILED: 15 check(s) failed`, a primeira reprovação sendo
`FAIL  aggregate health is public (expected HTTP 200, got HTTP 000)`. Nos demais estados da tabela
o que foi observado são as respostas HTTP de cada caso, não a saída do smoke test.

## Recuperação

Procedimento de subida.

1. Criar o `.env` (uma única vez por checkout):

```bash
scripts/generate-local-env.sh
```

Saída observada: `.env created with random local credentials (file mode 600).` O script recusa
sobrescrever um `.env` existente
(`error: .env already exists; remove it (and the postgres-data volume) to start over`). Se o
`.env` já existe, pule este passo.

2. Subir PostgreSQL, Keycloak, o job de migrations e a aplicação, construindo a imagem:

```bash
docker compose up --detach --build --wait
```

O serviço `migrate` usa a mesma imagem da aplicação com outro ponto de entrada
(`DatabaseMigrationJob`), recebe somente a credencial da role de migrations, aplica o changelog e
termina. A aplicação depende dele com `condition: service_completed_successfully`: só inicia depois
que o job termina com código 0 e recebe somente a credencial de runtime. Um segundo `up` é seguro:
o job serializa execuções concorrentes por advisory lock no PostgreSQL e, sem changeset pendente,
não aplica nada.

3. Conferir os containers:

```bash
docker compose ps --all
```

Saída observada depois de uma subida a partir do zero (2026-12-20, antes do GOV-36; desde então
`ps --all` lista também o serviço `migrate`, encerrado com código 0):

```text
NAME                    SERVICE    STATE     STATUS
nexus-saas-app-1        app        running   Up 20 seconds (healthy)
nexus-saas-keycloak-1   keycloak   running   Up 25 seconds (healthy)
nexus-saas-postgres-1   postgres   running   Up 25 seconds (healthy)
```

4. Conferir as probes:

```bash
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/liveness
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
```

Saída observada:

```text
{"groups":["liveness","readiness"],"status":"UP"} HTTP 200
{"status":"UP"} HTTP 200
{"status":"UP"} HTTP 200
```

5. Rodar o smoke test. **Este é o passo que prova a subida**; os anteriores não bastam.

```bash
scripts/smoke-test.sh
```

## Verificação

Esperado: toda linha começa com `PASS`, e a última é `smoke test passed`. A saída abaixo é a de
2026-12-20, com as 18 verificações daquela data. Hoje o script confere também as páginas da interface,
os scopes do token e o login pelo navegador, e o token sem scope recebe `403` `auth.access_denied`,
não mais `404`:

```text
== Backend probes
PASS  aggregate health is public (HTTP 200)
PASS  liveness probe is up (HTTP 200)
PASS  readiness probe is up (database reachable) (HTTP 200)
== Deny by default
PASS  unknown route is denied to anonymous callers (HTTP 401)
PASS  sensitive actuator endpoint is denied (HTTP 401)
PASS  integration API rejects a request without token (HTTP 401)
PASS  anonymous POST is denied (HTTP 401)
== Error contract (RFC 9457)
PASS  anonymous request is answered with a problem document (HTTP 401, auth.authentication_required, correlation id in header and body)
PASS  catch-all denial is answered with a problem document (HTTP 401, auth.authentication_required, correlation id in header and body)
PASS  well-formed client correlation id is preserved (smoke-test-0123456789)
PASS  malformed client correlation id is replaced (server generated 5fc9c1e7-80c6-4fbe-93fc-e3a2964409e3)
PASS  anonymous request is challenged with the bare scheme (Bearer)
== Identity provider
PASS  realm discovery document is served (HTTP 200)
PASS  issuer is the fixed public URL (http://localhost:8081/realms/nexus)
== Token flow (client credentials -> integration API)
PASS  service principal obtains an access token (token received, not printed)
PASS  valid token is accepted by the integration API (HTTP 404, request.route_not_found, correlation id in header and body)
PASS  token with a tampered signature is rejected (HTTP 401, auth.invalid_token, correlation id in header and body)
PASS  rejected token is challenged without the reason (Bearer error="invalid_token")

smoke test passed
```

Na **primeira inicialização de um volume**, o log do PostgreSQL mostra a criação das roles pelo
script de infraestrutura:

```bash
docker compose logs --no-log-prefix postgres \
  | grep -E 'running /docker-entrypoint-initdb.d|CREATE ROLE|init process complete'
```

```text
/usr/local/bin/docker-entrypoint.sh: running /docker-entrypoint-initdb.d/10-provision-roles.sh
CREATE ROLE
CREATE ROLE
CREATE ROLE
PostgreSQL init process complete; ready for start up.
```

A saída é de 2026-12-20, quando o script criava três roles. Hoje há uma linha `CREATE ROLE` para cada
`create role` de [`10-provision-roles.sh`](../../../infra/postgres/init/10-provision-roles.sh).

Desde o GOV-36 a aplicação não executa o Liquibase. O resultado das migrations fica no log do
job, que termina com a linha `migration job: applied N changeset(s); M recorded`:

```bash
docker compose logs --no-log-prefix migrate
```

As duas sequências a seguir foram registradas em 2026-12-20, quando a própria aplicação executava o
Liquibase ao iniciar; as linhas do Liquibase não aparecem mais no log da aplicação, e a sequência
atual ainda não foi registrada aqui.

Sequência de log de uma inicialização saudável da aplicação (mensagens observadas, na ordem):

```bash
docker compose logs --no-log-prefix --since 5m app | grep '^{' \
  | jq -r '[.["@timestamp"], .log.level, (.log.logger | split(".") | last), .message] | @tsv'
```

Sobre um banco já migrado:

```text
INFO  NexusApplication   Starting NexusApplication v0.1.0 using Java 21.0.13.1 with PID 1 (...)
INFO  NexusApplication   No active profile set, falling back to 1 default profile: "default"
INFO  TomcatWebServer    Tomcat initialized with port 8080 (http)
INFO  database           Set default schema name to public
INFO  changelog          Reading from public.databasechangelog
INFO  ui                 Database is up to date, no changesets to execute
INFO  util               Previously run:               1
INFO  command            Command execution complete
INFO  EndpointLinksResolver  Exposing 1 endpoint beneath base path '/actuator'
INFO  TomcatWebServer    Tomcat started on port 8080 (http) with context path '/'
INFO  NexusApplication   Started NexusApplication in 2.401 seconds (process running for 2.625)
```

Sobre um banco novo, as linhas do Liquibase são outras:

```text
INFO  changelog          Creating database changelog table with name: public.databasechangelog
INFO  lockservice        Successfully acquired change log lock
INFO  ui                 Running Changeset: db/changelog/platform/schema-privileges-baseline.sql::platform-schema-privileges-baseline::nexus
INFO  changelog          ChangeSet db/changelog/platform/schema-privileges-baseline.sql::platform-schema-privileges-baseline::nexus ran successfully in 24ms
INFO  util               Run:                          1
INFO  util               Previously run:               0
INFO  ui                 Liquibase: Update has been successful. Rows affected: 0
INFO  lockservice        Successfully released change log lock
INFO  NexusApplication   Started NexusApplication in 5.866 seconds (process running for 6.389)
```

A primeira linha do log não é JSON
(`Picked up JAVA_TOOL_OPTIONS: -XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError`); por isso o
`grep '^{'` antes do `jq`.

Nas sequências registradas, o pool de conexões de runtime **não** aparecia: ele só era criado na
primeira consulta ao banco (a primeira probe de readiness), com as linhas
`nexus-runtime - Starting...` e `nexus-runtime - Start completed.`. Desde o GOV-36 a verificação
de versão do schema (`SchemaCurrencyCheck`) consulta o banco como `nexus_app` durante a
inicialização, antes de a aplicação ficar pronta; o pool passa a ser criado nesse momento.

## Prevenção

- Rodar `scripts/smoke-test.sh` depois de toda subida, inclusive quando `up --wait` retorna zero.
- Não recriar o `.env` de um ambiente que já tem volume: as senhas do PostgreSQL ficam gravadas
  no volume na primeira inicialização
  ([recuperação do ambiente de desenvolvimento](development-environment-recovery.md)).
- Depois de reiniciar o Keycloak local, pedir tokens novos: as chaves de assinatura mudam a cada
  início ([Keycloak indisponível](keycloak-unavailable.md)).

## Validação em runtime

Executado em 2026-12-20 no Compose local (Docker 29.9.3, Compose v5.7.1, x86_64, sandbox de nuvem
com 16 GB de memória), em duas rodadas: 12:49 UTC, com a imagem construída do commit `79603d2`
(subida sobre volume e `.env` existentes), e 17:19 a 17:29 UTC, com a imagem reconstruída no
intervalo (id `sha256:d688e51b65ba`, já com o contexto de tenant por transação: o jar da imagem
contém `JdbcTenantTransactionRunner`).

O comando documentado é `docker compose up --detach --build --wait`. Aqui ele foi executado como
`docker compose up --detach --no-build --wait`, sobre uma imagem `nexus-saas-app` construída
antes com `docker build`, porque o build neste sandbox precisa de argumentos de proxy e de uma
autoridade certificadora adicional que o `compose.yaml` não carrega. O "checkout limpo" foi
reproduzido como: nenhum container, nenhum volume e nenhum `.env` do projeto; a imagem já existia.

| Execução | Observado |
|---|---|
| Subida a partir do zero, em sequência: `docker compose down --volumes`, `.env` removido, `scripts/generate-local-env.sh`, `up --detach --no-build --wait`, probes, smoke test | `.env` criado (mensagem citada no procedimento); `up` retornou 0 em 26,0 s; três containers `healthy`, `restartCount` 0; roles criadas pelo script de inicialização; changeset de base executado em 24 ms; aplicação iniciada em 5,9 s; probes `200`/`UP`; `smoke test passed` (código 0) |
| A mesma subida a partir do zero com o `.env` original restaurado | `up` retornou 0 em 26,2 s e, em outra execução, em 21,1 s; smoke test 18 de 18 |
| `scripts/generate-local-env.sh` em diretório sem `.env` (três execuções) | Arquivo com modo 600, os 10 nomes de `.env.example`, 6 valores aleatórios de 48 caracteres hexadecimais e nenhum placeholder (conferido em uma das execuções) |
| Segunda execução de `scripts/generate-local-env.sh` | Recusada com código 1 e a mensagem citada no procedimento |
| `docker compose ps` e `up` sem `.env` | Código 1, `required variable NEXUS_DB_APP_PASSWORD is missing a value: set NEXUS_DB_APP_PASSWORD in .env` (e o equivalente para `NEXUS_DB_MIGRATOR_PASSWORD` e `KEYCLOAK_ADMIN_PASSWORD`); os containers em execução não foram afetados |
| `up` com a porta 8080 ocupada por outro processo | Código 1, `failed to bind host port 127.0.0.1:8080/tcp: address already in use`; aplicação em `Created`; recuperação em [recuperação do ambiente](development-environment-recovery.md) |
| `up --detach --no-build --wait` sobre volume e `.env` existentes | Retornou 0 em 22,2 s, recriando os containers do PostgreSQL e do Keycloak e mantendo a aplicação; três containers `healthy`; smoke test 18 de 18 |
| `up --wait` com a aplicação em ciclo de reinício | Código de saída 1 em 1,2 s (em outras execuções, depois de 7,3 s, 19,9 s e 23,3 s): `container nexus-saas-app-1 is unhealthy` |
| `up --wait` com a senha de `nexus_app` errada | Código de saída 0, containers `healthy`, readiness `503` |
| Smoke test com a aplicação em ciclo de reinício e o Keycloak ainda iniciando | `smoke test FAILED: 15 check(s) failed` |

As execuções acima antecedem o GOV-36: as migrations ainda rodavam na aplicação, com a credencial
da role de migrations no container `app`. Dois resultados da tabela não valem mais para o código
atual: a senha de `nexus_app` errada passa a impedir a inicialização (a verificação do schema
conecta como `nexus_app` ao iniciar), e uma falha de migration passa a parar no serviço `migrate`,
sem iniciar a aplicação.

Refeito em 2026-12-30, com o serviço `migrate` e a imagem construída da árvore da auditoria de
aderência ao blueprint:

| Execução | Observado |
|---|---|
| Subida com o volume vazio | O job registra `migration job: applied 111 changeset(s); 111 recorded` e termina com 0; só então a aplicação inicia. O log do PostgreSQL traz 8 linhas `CREATE ROLE`. `scripts/smoke-test.sh`: 65 verificações aprovadas |
| `up --detach --no-build --wait` sobre volume já migrado | Código 0 em 7 s; o job registra `migration job: applied 0 changeset(s); 111 recorded` |
| Senha de `nexus_app` errada | `up --wait` termina com código 1 em 13 s, `container nexus-saas-app-1 is unhealthy`. Sem intervenção, a aplicação reinicia em ciclo (5 vezes em 25 s), uma linha `password authentication failed for user "nexus_app"` por tentativa |

Tempos de referência medidos aqui (não são metas): Keycloak `healthy` de 10,8 a 12,0 s depois de
iniciar; recriação da aplicação com `up --wait` em cerca de 6 s; aplicação iniciada em 2,4 a
3,9 s sobre banco migrado e em 5,9 a 6,6 s sobre banco novo.

## Não validado em runtime

- `docker compose up` com `--build` a partir do `compose.yaml` (ver nota de proxy acima), e
  portanto a subida a partir de um clone novo do repositório, sem imagem local.
- Falta de uma única variável obrigatória em um `.env` existente: só a ausência do arquivo inteiro
  foi exercitada.
- Conflito nas portas 5432 e 8081: só a 8080 foi ocupada.
- A alternativa leve descrita no cabeçalho do `compose.yaml`: infraestrutura no Compose e
  aplicação no host com `SPRING_PROFILES_ACTIVE=dev ./gradlew :backend:bootRun`, precedido de
  `./gradlew :backend:migrateDatabase` (o job de migrations no host, com as variáveis do `.env`
  carregadas): sem ele, a aplicação recusa iniciar sobre um schema atrasado.
- Consumo de memória dos containers: não foi medido nesta validação.
- A máquina de referência de 4 GB (`FND-10` no [checklist](../../PROJECT_CHECKLIST.md)) e arm64.
