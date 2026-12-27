# Runbook: falha da pilha de observabilidade

> **Summary (EN):** One component of the optional observability profile (collector, Prometheus,
> Tempo, Loki, Grafana) stopped, or the collector is losing telemetry. The product keeps working:
> the application pushes telemetry asynchronously and never waits for it. What is lost is sight,
> so the other alerts may stay silent while something is wrong. Two alerts lead here:
> `NexusObservabilityTargetDown` and `NexusTelemetryDataLost`. Prometheus itself is the exception:
> when it stops, nothing alerts, and it has to be noticed from outside.

Relacionados: [observabilidade](../OBSERVABILITY.md) (arquitetura e alertas),
[subida do ambiente](environment-startup.md) (quando quem parou foi a aplicação).

## Sintoma

- `NexusObservabilityTargetDown`: um componente não responde ao Prometheus há 2 minutos. O rótulo
  `job` diz qual (`nexus-backend` é a porta do collector que expõe as métricas da aplicação);
- `NexusTelemetryDataLost`: o collector desistiu de entregar spans ou logs, ou recusou o que recebeu;
- painéis vazios no Grafana, ou o Grafana e o Prometheus sem responder.

## Impacto

O produto não é afetado. A exportação é assíncrona, e uma medição de carga com o Tempo caindo em
ciclo deu a mesma latência ([performance](../../testing/PERFORMANCE.md), seção 4). O que se perde:

| Componente parado | O que deixa de existir |
|---|---|
| `otel-collector` | Métricas, traces e logs novos. `NexusTelemetryMissing` também dispara |
| `tempo` | Traces. O collector guarda e tenta por 5 minutos; depois descarta |
| `loki` | Logs no Grafana, do mesmo modo. O JSON continua em `docker compose logs app` |
| `grafana` | Painéis. Os alertas continuam visíveis no Prometheus |
| `prometheus` | **Métricas e todos os alertas, em silêncio** |

## Diagnóstico

1. Quem parou, e como terminou:

```bash
docker compose --profile observability ps --all --format '{{.Service}} {{.State}} {{.Status}}'
docker inspect nexus-saas-tempo-1 \
  --format 'oom={{.State.OOMKilled}} exit={{.State.ExitCode}} restarts={{.RestartCount}}'
```

`oom=true` ou `restarts` crescendo é falta de memória, o caso já visto com o Tempo.

2. O que o Prometheus enxerga (`0` é o componente fora):

```bash
curl -sS -G 'http://127.0.0.1:9090/api/v1/query' --data-urlencode 'query=up' \
  | jq -r '.data.result[] | "\(.metric.job) \(.value[1])"'
```

Observado com o Tempo parado:

```text
nexus-backend 1
tempo 0
otel-collector 1
grafana 1
loki 1
prometheus 1
```

3. O que o collector está guardando ou já perdeu, por destino:

```bash
curl -sS -G 'http://127.0.0.1:9090/api/v1/query' \
  --data-urlencode 'query={__name__=~"otelcol_exporter_send_failed_.*_total|otelcol_exporter_queue_size"}' \
  | jq -r '.data.result[] | "\(.metric.__name__) \(.metric.exporter) \(.value[1])"'
```

Fila crescendo, sem `send_failed`: ainda não se perdeu nada, e religar o destino em até 5 minutos
entrega tudo. `send_failed` presente: aquela quantidade foi descartada.

## Causas prováveis

| Causa | Assinatura |
|---|---|
| Contêiner parado | `exited`, `oom=false`, `exit=0` |
| Morto por memória | `oom=true`, `exit=137`, `restarts` crescendo |
| Configuração inválida depois de uma edição | `restarts` crescendo com `oom=false`; o motivo está em `docker compose logs <serviço>` |
| Destino lento, fila cheia | `queue_size` perto da capacidade (1.000), com todos os componentes no ar |

## Recuperação

**Componente parado:**

```bash
docker compose --profile observability start tempo   # ou o componente que parou
```

**Morto por memória:** religar resolve só se a carga caiu. Se repetir, reduza a amostragem
(`NEXUS_TRACING_SAMPLING_PROBABILITY`, no `.env`, e recrie a aplicação) antes de aumentar o limite
no `compose.yaml`.

**Configuração inválida:** reverta a edição e recrie o serviço com
`docker compose --profile observability up --detach --force-recreate <serviço>`. O teste
`AlertRulesIntegrationTest` valida os arquivos do Prometheus e do collector antes do push.

Telemetria descartada não volta. Para o período perdido, use `docker compose logs app`.

## Verificação

`up` igual a `1` nos seis alvos e `queue_size` voltando a `0`. `NexusObservabilityTargetDown` limpa em
até um minuto e meio. `NexusTelemetryDataLost` **continua por até dez minutos depois da última
perda**, porque compara com o total de dez minutos antes: não é uma falha nova.

## Prevenção

- Os limites de memória e o `GOMEMLIMIT` do Tempo foram ajustados com carga real; mudar amostragem ou
  carga pede nova medição.
- Prometheus fora do ar não gera alerta. Um vigia externo (um *heartbeat* que avisa quando para de
  chegar) exige um canal de notificação, que o projeto ainda não tem.

## Validação em runtime

Executado em 2026-12-26 no Compose local, com `scripts/observability-alerts-demo.sh`:

| Alerta | Falha provocada | Disparou em | Limpou em |
|---|---|---|---|
| `NexusObservabilityTargetDown` | `docker compose stop tempo` | 127 s | 18 s depois de religar |
| `NexusTelemetryDataLost` | A mesma parada, com traces chegando ao collector | 321 s | 512 s depois de religar |

## Não validado em runtime

- Fila cheia por destino lento, e Loki parado: só o Tempo foi parado. O caminho do collector é o
  mesmo, e a regra cobre os dois.
- Métricas recusadas na entrada do collector (limite de memória dele).
- Edição inválida da configuração em um ambiente em execução.
- Morte por memória do Tempo depois da correção: não voltou a ocorrer.
