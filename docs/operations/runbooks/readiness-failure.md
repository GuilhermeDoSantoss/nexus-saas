# Runbook: readiness não está `UP`

> **Summary (EN):** `/actuator/health/readiness` answers `503`. The public health endpoints show
> only the aggregate status (`{"status":"DOWN"}`), never the failing component, and the
> per-component path is denied (`401`). The readiness group is `readinessState` plus `db`, so the
> component is found in the application log (`DataSource health check failed` and its last
> `Caused by`), in `docker compose ps` and in the PostgreSQL log. Docker's `healthy` status of the
> application container reflects liveness only and stays green while readiness is down. Database
> causes were injected and observed on 2026-12-20; a `readinessState` refusal was not observed.

Relacionados: [a aplicação não alcança o PostgreSQL](postgresql-connection-failure.md)
(recuperação de cada causa de banco), [Keycloak indisponível](keycloak-unavailable.md) (não afeta
a readiness).

## Sintoma

```bash
curl -sS -i http://127.0.0.1:8080/actuator/health/readiness
```

Resposta observada com o banco fora:

```http
HTTP/1.1 503
X-Correlation-Id: 3afbbbc5-c6a2-4617-8164-4135445bd20d
Content-Type: application/vnd.spring-boot.actuator.v3+json
Connection: close

{"status":"DOWN"}
```

O corpo é o formato do Actuator, não um documento `application/problem+json`.

## Impacto

A instância declara que não pode atender tráfego. Um orquestrador que consulte a readiness a
retira de rotação. No Compose local **nada consulta a readiness**: o container continua
`healthy` e a porta continua publicada.

## Diagnóstico

### O que os endpoints públicos mostram e o que não mostram

Observado em estado saudável e com o banco fora:

| Endpoint | Saudável | Banco fora |
|---|---|---|
| `GET /actuator/health` | `200` `{"groups":["liveness","readiness"],"status":"UP"}` | `503` `{"groups":["liveness","readiness"],"status":"DOWN"}` |
| `GET /actuator/health/liveness` | `200` `{"status":"UP"}` | `200` `{"status":"UP"}` |
| `GET /actuator/health/readiness` | `200` `{"status":"UP"}` | `503` `{"status":"DOWN"}` |
| `GET /actuator/health/db` | `401` `auth.authentication_required` | não consultado |
| `GET /actuator/info`, `GET /actuator/env` | `401` `auth.authentication_required` | não consultado |

Nenhum endpoint diz **qual** componente falhou: `show-details: never` em `application.yaml`, e a
cadeia de segurança só libera os três caminhos de health. É deliberado (nomes de componentes
descrevem a topologia interna). O componente se descobre pelos passos abaixo.

### Passos

1. Liveness e readiness lado a lado, com tempo de resposta:

```bash
curl -sS -w ' -> HTTP %{http_code} in %{time_total}s\n' http://127.0.0.1:8080/actuator/health/liveness
curl -sS -w ' -> HTTP %{http_code} in %{time_total}s\n' http://127.0.0.1:8080/actuator/health/readiness
```

Liveness `200` com readiness `503` aponta para o banco (os casos observados). Liveness sem
resposta significa que o processo não está no ar: veja o item 2.

2. Containers:

```bash
docker compose ps --all
docker inspect nexus-saas-app-1 \
  --format 'status={{.State.Status}} health={{.State.Health.Status}} restartCount={{.RestartCount}}'
```

**`healthy` na aplicação não significa readiness `UP`.** Observado com a senha de runtime
errada:

```text
NAME                    STATE     STATUS
nexus-saas-app-1        running   Up 5 seconds (healthy)
nexus-saas-keycloak-1   running   Up 8 minutes (healthy)
nexus-saas-postgres-1   running   Up 49 seconds (healthy)

readiness: {"status":"DOWN"} HTTP 503 in 1.037599s
```

3. Linha de log da probe que falhou. Cada probe de readiness reprovada gera uma linha `WARN`:

```bash
docker compose logs --no-log-prefix --since 10m app | grep '^{' \
  | jq -r 'select(.log.level == "WARN" or .log.level == "ERROR")
           | [.["@timestamp"], .log.level, (.log.logger | split(".") | last), .message, (.error.message // "")] | @tsv' \
  | tail -20
```

Linha observada:

```text
2026-12-20T12:55:51.604...Z  WARN  DataSourceHealthIndicator  DataSource health check failed  Failed to obtain JDBC Connection
```

Para ligar uma probe específica à sua linha, envie um identificador e procure por ele:

```bash
curl -sS -H 'X-Correlation-Id: diag-readiness-01' -w ' HTTP %{http_code}\n' \
  http://127.0.0.1:8080/actuator/health/readiness
docker compose logs --no-log-prefix --since 2m app | grep '"correlationId":"diag-readiness-01"' \
  | jq -r 'select(.error.stack_trace != null) | .error.stack_trace' | grep -E '^Caused by'
```

Saída observada com o PostgreSQL parado (a resposta devolve o mesmo identificador em
`X-Correlation-Id`):

```text
Caused by: java.sql.SQLTransientConnectionException: nexus-runtime - Connection is not available, request timed out after 3001ms (total=0, active=0, idle=0, waiting=0)
Caused by: org.postgresql.util.PSQLException: The connection attempt failed.
Caused by: java.net.UnknownHostException: postgres
```

4. A última linha `Caused by` identifica a causa:

| Última causa observada | Causa | Tempo da probe |
|---|---|---|
| `java.net.UnknownHostException: postgres` | Container do PostgreSQL parado | 1,0 a 3,0 s |
| `PSQLException: This connection has been closed.`, logo depois de `SQLTransientConnectionException: nexus-runtime - Connection is not available, request timed out after 3000ms (total=0, active=0, idle=0, waiting=N)` | PostgreSQL travado | 3,0 a 4,0 s |
| `PSQLException: FATAL: password authentication failed for user "nexus_app"` | Senha da role de runtime divergente | cerca de 1,0 s |

Com o PostgreSQL parado, a mesma mensagem `Connection is not available` também apareceu no meio
da cadeia; o que distingue os dois casos é a **última** causa.

5. Confirmação pelo lado do banco:

```bash
docker compose logs --no-log-prefix --since 10m postgres | grep -v checkpoint | tail -20
```

Se **não houver** linha `DataSource health check failed` no log e a readiness estiver `503`, a
causa não é o banco: resta o componente `readinessState` (a aplicação recusando tráfego na
inicialização ou no encerramento). Esse caso não foi observado; ver "Não validado em runtime".

## Causas prováveis

| Componente | Causa | Observada? |
|---|---|---|
| `db` | PostgreSQL parado | Sim |
| `db` | PostgreSQL travado | Sim |
| `db` | Senha de `nexus_app` divergente | Sim |
| `db` | Pool saturado | Não neste runbook |
| `readinessState` | Aplicação iniciando ou encerrando | Não |

O Keycloak **não** é causa: com ele parado a readiness permaneceu `200`, e com ele pausado o
health agregado permaneceu `200` (`UP`).

## Recuperação

A recuperação é a da causa encontrada, descrita em
[a aplicação não alcança o PostgreSQL](postgresql-connection-failure.md), seção Recuperação:

| Causa | Comando |
|---|---|
| PostgreSQL parado | `docker compose start postgres` |
| PostgreSQL travado | `docker compose unpause postgres` |
| Senha divergente | Realinhamento com `\getenv` (comando completo no runbook citado) |

Em nenhum dos três casos foi preciso reiniciar a aplicação: a readiness voltou sozinha na probe
seguinte.

## Verificação

```bash
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health
scripts/smoke-test.sh
```

Esperado: `{"status":"UP"} HTTP 200`, `{"groups":["liveness","readiness"],"status":"UP"} HTTP 200`
e `smoke test passed`.

## Prevenção

- Não tratar `docker compose ps` nem `docker compose up --wait` como prova de prontidão: os dois
  refletem a liveness. A prova é a probe de readiness ou o smoke test.
- Não acrescentar o Keycloak ao grupo de readiness: a queda do provedor de identidade retiraria
  de rotação uma instância que ainda atende tokens com chave em cache.
- Não há alerta sobre a readiness. Com o profile de observabilidade ligado, a mesma causa aparece em
  `NexusServerErrors` (respostas `5xx`) ou em `NexusConnectionPoolSaturated`
  ([observabilidade](../OBSERVABILITY.md)).

## Validação em runtime

Executado em 2026-12-20, entre 12:49 e 13:01 UTC, no Compose local (imagem construída do commit
`79603d2`; `docker compose up` com `--no-build` sobre imagem construída antes, pelo motivo de
proxy do sandbox).

| Falha injetada | Como | Readiness observada | Volta a `200` depois da recuperação |
|---|---|---|---|
| PostgreSQL parado | `docker compose stop postgres` (duas vezes: 12:55 e 17:32 UTC) | `503` em 1,0 s e, na segunda vez, em 3,0 s; liveness `200`; container da aplicação `healthy` | 1,6 s e 3,8 s após `docker compose start postgres` |
| PostgreSQL travado | `docker compose pause postgres` | `503` em 3,0 a 4,0 s; 24 probes simultâneas, todas `503` em cerca de 3,0 s | 0,1 s após `docker compose unpause postgres` |
| Senha de `nexus_app` divergente | `ALTER ROLE` e reinício da aplicação | `503` em 1,0 s, com o container `healthy` | 0,16 s após o realinhamento da senha |
| Keycloak parado | `docker compose stop keycloak` | `200` | não se aplica |
| Keycloak travado | `docker compose pause keycloak` | Health agregado `200` (`UP`); a readiness isolada não foi sondada | não se aplica |

Também observado: `GET /actuator/health/db` responde `401`, e o endpoint agregado lista os
grupos (`liveness`, `readiness`), não os componentes. A busca de uma probe pelo identificador de
correlação (item 3 do Diagnóstico) foi executada às 17:32 UTC, com a imagem reconstruída no intervalo (id
`sha256:d688e51b65ba`), e devolveu a cadeia de causas reproduzida acima.

Achado registrado, não corrigido: **nada no ambiente local consulta a readiness**. O healthcheck
da imagem é só de liveness (decisão documentada no [`Dockerfile`](../../../Dockerfile)), então
`docker compose up --wait` e `docker compose ps` ficam verdes com a readiness em `DOWN`.

## Não validado em runtime

- `readinessState` recusando tráfego (`REFUSING_TRAFFIC`). Durante a inicialização observada, a
  porta recusou ou derrubou a conexão (`curl: (7)` e `curl: (56)`) em vez de responder `503`; o
  encerramento gracioso (`server.shutdown: graceful`) não foi sondado.
- Readiness `DOWN` por saturação do pool: o laboratório de alertas satura o pool com uma tabela
  trancada, mas não registra a readiness.
- Comportamento de um orquestrador real diante do `503` (retirada de rotação, reinício).
- A máquina de referência de 4 GB (`FND-10`) e arm64.
