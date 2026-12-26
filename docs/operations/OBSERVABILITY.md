# Observabilidade (`OBS-01` a `OBS-07`)

> **English summary.** The backend instruments itself with Micrometer (HTTP server timers with
> latency histograms, the connection pool, JVM and process) and three meters of its own: problems
> by status and code, rate-limit refusals by limit, and audited business events by action, counted
> after commit. Metrics and traces leave over OTLP to an OpenTelemetry Collector; the structured JSON
> logs, redacted at the source, are written to a bounded file the collector reads. The optional
> Compose profile `observability` runs the collector, Prometheus, Tempo, Loki and Grafana with four
> dashboards and seven alert rules as code, each alert pointing to a runbook. No label carries a
> tenant, identity or raw path. Everything below was exercised against the running stack.

**Estado:** implementado na branch `feat/observability-stack`, em revisão.

## 1. Arquitetura

```text
             OTLP (métricas, traces)              scrape 15 s
 aplicação ─────────────────────────► collector ◄──────────── Prometheus ──► alertas (7)
     │                                   │  │
     │ JSON redigido (arquivo, volume)   │  └──── OTLP ────► Tempo
     └──────────────────────────────────►│
                                         └────── OTLP ────► Loki
                                                              ▲
                                     Grafana (4 dashboards, 3 fontes de dados, só leitura)
```

| Decisão | Por quê |
|---|---|
| A aplicação **empurra** métricas por OTLP; nada de `/actuator/prometheus` | A guideline exige `prometheus` só em porta de gestão ou rede restrita. Sem endpoint novo, não há o que proteger |
| Logs pelo **arquivo** JSON, não por OTLP | Um único ponto de redação, no JSON da aplicação, vale para o console e para o Loki. Ler os arquivos do Docker no host exigiria root e um caminho que muda no Docker Desktop; um appender OTLP exigiria uma dependência *alpha* e uma segunda redação. O arquivo é limitado a cerca de 50 MB com rotação |
| Exportação **desligada por padrão** (`NEXUS_OTLP_ENABLED=false`) | O Spring Boot liga a exportação OTLP de métricas por padrão, apontando para `localhost:4318`. Sem o profile não existe collector, e um exportador apontado para o nada registraria uma falha a cada 15 s. Os medidores existem nos dois modos, então testes e produção medem a mesma coisa |
| Amostragem de traces configurável | Padrão da aplicação 10%; o laboratório usa 100% (`NEXUS_TRACING_SAMPLING_PROBABILITY`) |
| Grafana sem login, só leitura | Dashboards e fontes de dados são código: ninguém precisa editar. Portas só em `127.0.0.1` |

## 2. Como usar

```bash
# Uma vez: no .env, NEXUS_OTLP_ENABLED=true
docker compose --profile observability up --detach --wait
scripts/observability-demo.sh
```

Grafana em `http://localhost:3000` (pasta **Nexus SaaS**), Prometheus em `http://localhost:9090`.
Sem o profile, o conjunto core sobe como antes e nada é exportado.

## 3. Sinais

### Métricas

| Métrica (Prometheus) | Origem | Rótulos | Para quê |
|---|---|---|---|
| `http_server_requests_seconds_{count,sum,bucket}` | Micrometer, filtro HTTP | `method`, `uri` (template), `status`, `outcome`, `exception` | RED por rota; p50, p95 e p99 pelo histograma |
| `hikaricp_connections_{active,idle,pending,max}`, `..._acquire_seconds_*`, `..._usage_seconds_*`, `..._timeout_total` | HikariCP | `pool` | Saturação do pool de runtime (8) |
| `jvm_memory_used_bytes`, `process_cpu_usage`, `system_cpu_usage`, `process_uptime_seconds`, `process_start_time_seconds` | Micrometer | `area`, `id` | JVM, CPU, reinícios |
| `nexus_http_problems_total` | `ProblemLogger` | `status`, `code` | Recusas por motivo: autenticação, autorização, tenant, quota, limitação, 5xx |
| `nexus_rate_limit_refused_total` | `RateLimitPolicy` | `limit` (8 valores) | Qual limite está recusando, sem identificar o chamador |
| `nexus_audit_events_total` | `JdbcAuditTrail`, **depois do commit** | `action` (catálogo de auditoria) | Eventos de negócio: organizações provisionadas, convites, projetos, tarefas |

Os eventos gravados em SQL pelo procedimento do operador (suspensão e reativação) não passam pelo
Java e não são contados. Pagamentos e ativação do PRO entram com o `PAY`.

### Logs

JSON ECS no stdout, com `correlationId`, `traceId` e `spanId` em cada linha de requisição. Todo
valor de texto passa pelo `SensitiveDataRedactor` antes de ser escrito: credenciais `Bearer`, JWT,
valores de chaves que nomeiam segredos (`password=`, `token=`, `client_secret:`), cookies da
aplicação, tokens de convite, números de cartão que passam no Luhn e e-mails, mascarados como
`j***@domínio`. Trade-off aceito: um número de 13 a 19 dígitos que por acaso passe no Luhn (por
exemplo, um epoch em milissegundos) também é mascarado.

### Traces

Span do servidor HTTP, da cadeia de segurança e da autorização, com o atributo
`nexus.correlation_id`. Esse atributo nunca vira rótulo de métrica. Um `401` é registrado em
`DEBUG` e por isso não tem linha de log, mas é encontrado no Tempo pelo correlation id que o
cliente recebeu (item a do `OBS-07`).

## 4. Dashboards (`infra/observability/grafana/dashboards`)

| Dashboard | Pergunta |
|---|---|
| Saúde e RED por rota | A aplicação está atendendo, com que taxa, erros e latência, rota a rota? |
| Recusas e abuso | Quem está sendo recusado, por quê, e algum chamador está acima do seu orçamento? |
| Banco, pool e JVM | O pool de conexões e a JVM estão saturando? |
| Eventos de negócio | O que os clientes estão fazendo, contado depois do commit? |

Cada painel tem descrição; o teste `ObservabilityConfigurationFilesTest` cobra a descrição, ids
únicos, `editable: false` e nenhum rótulo de alta cardinalidade nas consultas.

## 5. Alertas (`infra/observability/prometheus/alerts.yml`)

| Alerta | Sintoma | Runbook |
|---|---|---|
| `NexusTelemetryMissing` | Nenhuma métrica da aplicação por 2 min | [Subida do ambiente](runbooks/environment-startup.md) |
| `NexusRestartLoop` | Mais de 2 inícios do processo em 15 min (item e do `OBS-07`) | [Recuperação do ambiente](runbooks/development-environment-recovery.md) |
| `NexusServerErrors` | Mais de 5% de 5xx por 5 min | [PostgreSQL inacessível](runbooks/postgresql-connection-failure.md) |
| `NexusReadLatencyHigh` | p95 dos GET acima de 200 ms por 10 min | [Vizinho barulhento](runbooks/noisy-neighbor.md) |
| `NexusConnectionPoolSaturated` | Requisições esperando conexão por 2 min | [Vizinho barulhento](runbooks/noisy-neighbor.md) |
| `NexusRateLimitRefusals` | Recusas sustentadas acima de 1/s, por limite | [Vizinho barulhento](runbooks/noisy-neighbor.md) |
| `NexusAuthenticationFailures` | Tokens recusados e logins falhos acima de 1/s por 5 min | [Diagnóstico de autenticação](runbooks/authentication-diagnosis.md) |

Os limites são hipóteses, recalibradas com o `VAL-02`. As regras não notificam ninguém (não há
Alertmanager no laboratório): aparecem no Prometheus e no Grafana.

## 6. Sinais de operação do `OBS-07`

| Item | Situação |
|---|---|
| (a) `401` localizável pelo correlation id sem mudar o nível de log | **Resolvido**: busca no Tempo por `nexus.correlation_id`, mais a contagem por código em `nexus_http_problems_total` |
| (b) Motivo da falha de migração no evento de erro, com o changeset | **Resolvido pelo `GOV-36`**: o job imprime a causa raiz e termina com 1 ([falha de migração](runbooks/migration-failure.md)) |
| (c) Lock de changelog preso detectável | **Parcial**: o advisory lock do job é liberado com a sessão e não fica preso. O lock da tabela do Liquibase, se um job for morto no meio, aparece como falha do job seguinte, com a mensagem do Liquibase. Não há alerta próprio |
| (d) Credencial de runtime errada detectada na subida | **Resolvido pelo `GOV-36`**: a checagem do schema abre o pool na subida, e a aplicação não sobe |
| (e) Ciclo de reinício visível sem consultar `restartCount` | **Resolvido**: `NexusRestartLoop` e o painel "Tempo no ar" |

## 7. Validação

| Prova | Onde | Resultado |
|---|---|---|
| Redação | `SensitiveDataRedactorTest` (7) | Cada padrão removido; identificadores, rotas e códigos preservados; aplicada a valores aninhados pelo customizador |
| Medidores | `TelemetryIntegrationTest` (4) | Problema contado por status e código; provisionamento contado uma vez, por ação; ação depois do commit roda no commit e nunca no rollback, com o gerenciador de transações real; nenhum medidor da suíte tem rótulo de tenant ou identidade, nem valor com identificador |
| Configuração | `ObservabilityConfigurationFilesTest` (2), `promtool check rules`, `otelcol validate` | 7 regras válidas, cada uma com runbook existente; configuração do collector válida. Mutações: rótulo `tenant_id` num painel e runbook inexistente num alerta, as duas reprovadas |
| Ponta a ponta | `scripts/observability-demo.sh` (16 verificações) | Métricas no Prometheus, `401` achado no Tempo pelo correlation id, linha de log achada no Loki pelo correlation id, nenhuma credencial, JWT ou e-mail na última hora de logs do Loki, 4 dashboards e 3 fontes de dados provisionados, 7 regras com runbook |
| Recusas por limite | [Vizinho barulhento](runbooks/noisy-neighbor.md), validação em runtime | Aumento da métrica igual ao número de recusas de cada cenário do laboratório de abuso; `NexusRateLimitRefusals` em `firing` |

**Memória medida** neste ambiente, com a pilha inteira em execução depois dos laboratórios:
1.382 MiB no total, sendo cerca de 430 MiB nos cinco serviços de observabilidade (limites: 1.248 MiB
depois do ajuste do Tempo; eram 1.120 MiB). **Não** é a medição no notebook de 4 GB (`FND-10`).

## 8. Limites

- **A própria pilha de observabilidade não é monitorada.** A medição de carga (`VAL-02`) encontrou o
  Tempo em ciclo de reinício: 66 mortes por memória, sem nenhum alerta, e a única pista era o
  collector registrando "Exporting failed. Dropping data". A causa eram os blocos padrão do
  ingester, que ficam em memória por até 30 min. Cortar e compactar um bloco grande passava dos
  256 MiB do contêiner, e cada reinício reproduzia o mesmo bloco do WAL. Correção: blocos de até 5
  min ou 16 MiB e `GOMEMLIMIT` de 200 MiB (`infra/observability/tempo/tempo.yaml`, `compose.yaml`).
  Validada numa carga de 11 min sem reinício ([performance](../testing/PERFORMANCE.md)). Coletar as
  métricas internas do collector e alertar sobre falhas de exportação fica como pendência do
  `OBS-07`.
- Sem Alertmanager: alertas não notificam.
- Retenção de 2 dias em Prometheus, Tempo e Loki: é um laboratório, não produção.
- O collector lê só a partir do início dele (`start_at: end`): linhas anteriores não vão ao Loki.
- Métricas de pagamentos, outbox, Redis e RabbitMQ entram com as respectivas capacidades.
- Runbooks ainda não escritos, porque dependem de capacidades futuras: [lista](runbooks/README.md).
