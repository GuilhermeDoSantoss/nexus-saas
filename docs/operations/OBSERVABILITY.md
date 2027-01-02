# Observabilidade (`OBS-01` a `OBS-07`)

> **English summary.** The backend instruments itself with Micrometer (HTTP server timers with
> latency histograms, the connection pool, JVM and process) and with meters of its own: problems by
> status and code, rate-limit refusals by limit, audited business events by action, counted after
> commit, and, for payments, how each one ended and how long it took, the calls to the provider,
> what each check of the reconciliation changed, what became of each notification, how many payments
> have been without an outcome for too long, and how much money that fits no payment, or was denied
> after its confirmation, waits for a person. Metrics and traces leave over OTLP to an OpenTelemetry
> Collector, the traces redacted before they leave; the structured JSON logs, redacted at the source,
> are written to a bounded file the collector reads. The optional Compose profile `observability`
> runs the collector, Prometheus, Tempo, Loki and Grafana with five dashboards and seventeen alert
> rules as code, each alert pointing to a runbook. The stack also watches itself. An alert that fires
> is seen in Prometheus and Grafana; nothing is delivered to anyone. No label carries a tenant,
> identity or raw path. Everything below was exercised against the running stack.

**Estado:** `OBS-01` a `OBS-05` aceitos em 2026-12-26. O `OBS-07` foi aceito em 2026-12-27, depois
das correções da branch `fix/backend-closure`, com três limitações que continuam valendo: nenhum
alerta é entregue a alguém fora do Prometheus e do Grafana, o próprio Prometheus não é monitorado
por outro sistema e a recuperação do alerta de reinício não é verificada pelo laboratório (a
tabela da seção 5.1 registra uma única observação, de 691 s; o script não a confere).

## 1. Arquitetura

```text
             OTLP (métricas, traces)              scrape 15 s
 aplicação ─────────────────────────► collector ◄──────────── Prometheus ──► alertas (17)
     │                                   │  │
     │ JSON redigido (arquivo, volume)   │  └──── OTLP ────► Tempo
     └──────────────────────────────────►│
                                         └────── OTLP ────► Loki
                                                              ▲
                                     Grafana (5 dashboards, 3 fontes de dados, só leitura)

 Prometheus coleta também as métricas do próprio collector, do Tempo, do Loki, do Grafana e dele mesmo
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
| `hikaricp_connections_{active,idle,pending,max}`, `..._acquire_seconds_*`, `..._usage_seconds_*`, `..._timeout_total` | HikariCP | `pool` | Saturação do pool de runtime (8); p95 da espera e do uso de uma conexão, pelas faixas declaradas no `application.yaml` |
| `jvm_memory_used_bytes`, `process_cpu_usage`, `system_cpu_usage`, `process_uptime_seconds`, `process_start_time_seconds` | Micrometer | `area`, `id` | JVM, CPU, reinícios |
| `nexus_http_problems_total` | `ProblemLogger` | `status`, `code` | Recusas por motivo: autenticação, autorização, tenant, quota, limitação, 5xx |
| `nexus_rate_limit_refused_total` | `RateLimitPolicy` | `limit` (10 valores) | Qual limite está recusando, sem identificar o chamador |
| `nexus_migration_lock_held` | `MigrationLockGauge`, pela função `lookup.migration_lock_held()` | nenhum | Se o lock de migração do Liquibase está preso agora (0 ou 1) |
| `nexus_audit_events_total` | `JdbcAuditTrail`, **depois do commit** | `action` (catálogo de auditoria) | Eventos de negócio: organizações provisionadas, convites, projetos, tarefas, contratações |
| `nexus_payments_provider_requests_seconds_{count,sum,bucket}`, `nexus_payments_provider_requests_max_seconds` | `ObservedPaymentGateway`, em toda chamada ao provedor de pagamento | `provider` (`simulated`, `pagbank`), `operation` (`request_charge`, `find_charge`, `find_card_key`, `open_card_authentication`), `outcome` | Quanto o provedor demora e como responde. `find_card_key` é a chave com que a página cifra cartões: cada instância a pede uma vez por hora, ou por minuto enquanto não consegue. Com `unknown`, a última conhecida serve por um dia; sem nenhuma, o cartão sai da tela e os outros meios continuam. `open_card_authentication` é o começo de uma compra por débito; com `unknown`, só ela para. Nenhuma das duas conta no alerta do provedor. Nas cobranças, `unknown` é a que ninguém sabe se existe: bloqueia a organização e deixa um `WARN` com o identificador do pagamento. `failed` é defeito do nosso lado, com o erro no log. A referência de cada cobrança criada sai em `INFO` com o identificador do pagamento, antes de o banco gravá-la: é com ela que se pergunta ao provedor |
| `nexus_payments_outcome_seconds_{count,sum,bucket}`, `nexus_payments_outcome_max_seconds` | `PaymentOutcomeMeters`, onde a mudança é gravada, **depois do commit** | `method` (`pix`, `credit_card`, `debit_card`), `outcome` (`confirmed`, `declined`, `expired`, `canceled`) | Como os pagamentos terminam e quanto tempo levam desde a criação: aprovação, recusa, expiração e tempo de confirmação. O que um operador encerra no banco não passa por aqui |
| `nexus_payments_open` | `PaymentsAwaitingAttentionGauges`, pela função `lookup.open_payments()` | nenhum | Quantos pagamentos ainda não têm resultado, no prazo ou não. É um indicador, e não um problema: um Pix recém-criado está aberto |
| `nexus_payments_divergences_total` | `PaymentOutcomeMeters`, **depois do commit** | `reason` (`late_payment`, `amount_mismatch`, `another_charge`, `duplicate_payment`) | Dinheiro que chegou e não serviu ao pagamento. Os dois últimos motivos são a duplicidade |
| `nexus_payments_contradictions_untreated` | `PaymentsAwaitingAttentionGauges`, pela função `lookup.untreated_contradictions()` | nenhum | Quantos pagamentos confirmados aqui o provedor passou a negar e ninguém apurou, somando todas as organizações e sem dizer de quem |
| `nexus_payments_overdue` | `PaymentsAwaitingAttentionGauges`, pela função `lookup.overdue_payments()` | nenhum | Quantos pagamentos estão sem desfecho 15 min além do prazo, somando todas as organizações e sem dizer de quem (`PAY-06`) |
| `nexus_payments_divergences_untreated` | `PaymentsAwaitingAttentionGauges`, pela função `lookup.untreated_divergences()` | nenhum | Quantas vezes chegou dinheiro que não confere e ninguém registrou o que fez com ele, somando todas as organizações e sem dizer de quem (`PAY-06`) |
| `nexus_payments_checks_total` | `PaymentReconciliationJob`, a rotina que pergunta ao provedor | `outcome` (8 valores: `activated`, `confirmed_without_period`, `divergence_recorded`, `closed_unpaid`, `unchanged`, `not_known`, `contradicted`, `failed`) | O que a reconciliação descobriu em cada consulta. `contradicted` é um pagamento confirmado aqui que o provedor passou a negar: fica registrado no banco, deixa um `WARN` com o identificador e dispara `NexusPaymentContradicted` até alguém o apurar |
| `nexus_payments_notifications_total` | `PagBankNotificationController`, o endereço que recebe o provedor de pagamento | `result` (7 valores: `recorded`, `unknown_charge`, `too_many_charges`, `refused`, `unrecognized`, `post_transactional`, `failed`) | O que foi feito de cada notificação (`PAY-05`). `refused` é a que nada provou: ou um estranho, ou a prova configurada não é a da conta. `post_transactional` conta com e sem prova; o log diz qual foi. `failed` é a provada que não pôde ser gravada. As recusadas pelo limite de requisições ou de corpo não chegam aqui: saem em `nexus_http_problems_total` |
| `tasks_scheduled_execution_seconds_{count,sum}`, `tasks_scheduled_execution_max_seconds` | Spring, em toda rotina agendada | `code_namespace` (a classe da rotina), `code_function`, `outcome` (`SUCCESS`, `ERROR`), `exception` | Se cada rotina ainda roda, e se termina. São duas: a reconciliação de pagamentos e o registro do fim do PRO |

Os contadores que um alerta ou um painel compara no tempo são registrados **em zero na subida**: recusas da plataforma
por código e por limite, eventos de auditoria por ação e tudo o que é de pagamentos. Os códigos de erro de negócio de
cada módulo não são: nenhum alerta os lê, e a série deles aparece com a primeira ocorrência. Sem o zero, a primeira ocorrência criava a série já com valor, o
Prometheus não tinha ponto anterior para comparar, e o que aconteceu primeiro depois de cada subida não contava em
nenhum `rate()`. Num sistema com poucos pagamentos por dia, "o primeiro" é quase todos.

O collector esquece uma série **1 minuto** depois do último envio (`metric_expiration`; o padrão são 5).
Com o padrão, as métricas de uma aplicação morta continuavam no Prometheus, e o alerta de ausência
levava mais de 8 minutos. A aplicação envia a cada 15 s, então 1 minuto tolera três envios perdidos.

Os eventos gravados em SQL pelos procedimentos do operador (suspensão, reativação e tratamento de
pagamentos) não passam pelo Java e não são contados. A confirmação de um pagamento (`payment.confirmed`), a ativação do
PRO (`subscription.activated`), o fim dele (`subscription.expired`), o dinheiro que não confere
(`payment.divergence_detected`) e o pagamento que o provedor passou a negar (`payment.contradiction_detected`) são
contados. As duas últimas situações deixam também um `WARN` com o identificador do pagamento, e
`nexus_payments_divergences_untreated` e `nexus_payments_contradictions_untreated` contam as que ninguém tratou
([runbook](runbooks/payment-treatment.md)).

### Logs

JSON ECS no stdout, com `correlationId`, `traceId` e `spanId` em cada linha de requisição. Todo
valor de texto passa pelo `SensitiveDataRedactor` antes de ser escrito. Ele retira:

| O que | Como reconhece |
|---|---|
| Credenciais | `Bearer`, JWT, cookies, tokens de convite, a senha dentro de um endereço (`https://user:…@host`) e o valor de toda chave cujo nome termina como o de um segredo (`password`, `NEXUS_PAGBANK_TOKEN`, `clientSecret`, `security_code`), como propriedade, lista, em JSON ou no cabeçalho `Authorization` |
| O que serve para pagar | Pix copia e cola, mesmo cortado no meio; linha digitável e código de barras de boleto |
| Documento | CPF e CNPJ: com a pontuação toda, pela forma; sem ela ou só com parte dela, pelos dígitos verificadores; e o valor de `cpf`, `cnpj` e `tax_id` |
| Cartão | De 13 a 19 dígitos que passam na conta de Luhn |
| E-mail | Mostrado como `j***@domínio` |

Trade-off aceito: um em cada dez números de 13 a 19 dígitos passa no Luhn (um instante em
milissegundos, por exemplo), e um em cada cem de 11 passa na conta do CPF. Esses também são mascarados. Um UUID e o
identificador de um trace saem sempre inteiros, porque é por eles que se procura.
**O que ele não reconhece:** nome, endereço ou telefone soltos no texto; e um documento, um cartão ou um e-mail escritos
de um jeito incomum, como o cartão com pontos entre os grupos ou a arroba codificada de uma URL. Eles só ficam de fora
porque ninguém os registra. O tempo do mascaramento cresce com o tamanho do texto, e não com o quadrado dele: parte do que se registra vem
de fora.

O que cada canal pode mostrar de um pagamento, e como isso é provado, está em
[pagamentos, seção 8](../architecture/PAYMENTS.md#8-dados-do-pagador-gov-19).

### Traces

Span do servidor HTTP, da cadeia de segurança e da autorização, com o atributo
`nexus.correlation_id`. Esse atributo nunca vira rótulo de métrica. Um `401` é registrado em
`DEBUG` e por isso não tem linha de log, mas é encontrado no Tempo pelo correlation id que o
cliente recebeu (item a do `OBS-07`).

A instrumentação grava no span a mensagem e a pilha de toda exceção que ela observa. Por isso o `RedactingSpanExporter`
aplica aos atributos, aos eventos e à descrição do resultado de cada span o mesmo mascaramento dos logs, antes de o span
sair do processo.

## 4. Dashboards (`infra/observability/grafana/dashboards`)

| Dashboard | Pergunta |
|---|---|
| Saúde e RED por rota | A aplicação está atendendo, com que taxa, erros e latência, rota a rota? |
| Recusas e abuso | Quem está sendo recusado, por quê, e algum chamador está acima do seu orçamento? |
| Banco, pool e JVM | O pool de conexões e a JVM estão saturando? |
| Eventos de negócio | O que os clientes estão fazendo, contado depois do commit? |
| Pagamentos | Os clientes estão conseguindo pagar, o PRO está sendo ativado, e há dinheiro esperando por uma pessoa? |

Cada painel tem descrição; o teste `ObservabilityConfigurationFilesTest` cobra a descrição, ids
únicos, `editable: false` e nenhum rótulo de alta cardinalidade nas consultas. `SignalNamesIntegrationTest` cobra que
toda série da aplicação citada num painel ou numa regra exista de verdade, com os rótulos e os valores que a consulta
usa, e que todo percentil tenha faixas de onde ser calculado: sem elas o painel fica vazio, e nada mais avisa.

Cada número isolado declara onde muda de cor. Sem isso, o Grafana usa as faixas dele, verde até 80 e vermelho depois,
em qualquer unidade: 50% de erros ficaria verde, e uma aplicação no ar há dois minutos, vermelha. Azul só informa. Nos
erros 5xx e no p95 das leituras, o vermelho começa no mesmo valor em que o alerta dispara, o que
`ObservabilityConfigurationFilesTest` confere.

## 5. Alertas (`infra/observability/prometheus/alerts.yml`)

| Alerta | Sintoma | Runbook |
|---|---|---|
| `NexusTelemetryMissing` | Nenhuma métrica da aplicação por cerca de 3 min | [Subida do ambiente](runbooks/environment-startup.md) |
| `NexusRestartLoop` | Mais de 2 inícios do processo em 15 min (item e do `OBS-07`) | [Recuperação do ambiente](runbooks/development-environment-recovery.md) |
| `NexusServerErrors` | Mais de 5% de 5xx por 5 min, sem contar os `429` | [PostgreSQL inacessível](runbooks/postgresql-connection-failure.md) |
| `NexusReadLatencyHigh` | p95 dos GET acima de 200 ms por 10 min, sem contar os `429` | [Vizinho barulhento](runbooks/noisy-neighbor.md) |
| `NexusConnectionPoolSaturated` | Requisições esperando conexão por 2 min (média de 1 min) | [Vizinho barulhento](runbooks/noisy-neighbor.md) |
| `NexusRateLimitRefusals` | Recusas sustentadas acima de 1/s, por limite | [Vizinho barulhento](runbooks/noisy-neighbor.md) |
| `NexusAuthenticationFailures` | Tokens recusados e logins falhos acima de 1/s por 5 min | [Diagnóstico de autenticação](runbooks/authentication-diagnosis.md) |
| `NexusMigrationLockHeld` | Lock de migração do Liquibase preso há 5 min | [Falha de migração](runbooks/migration-failure.md) |
| `NexusPaymentWithoutOutcome` | Algum pagamento sem desfecho 15 min além do prazo, por 5 min | [Pagamento sem desfecho](runbooks/payment-without-outcome.md) |
| `NexusPaymentReconciliationStopped` | Nenhuma rodada da reconciliação terminou em 10 min, com a aplicação no ar há mais que isso | [Pagamento sem desfecho](runbooks/payment-without-outcome.md) |
| `NexusPaymentDivergenceUntreated` | Alguma divergência financeira sem tratamento registrado, sem espera: o dinheiro já está com a plataforma | [Tratamento de pagamentos](runbooks/payment-treatment.md) |
| `NexusPaymentChecksFailing` | Duas ou mais consultas ao provedor em que a aplicação não conseguiu aplicar a resposta, nas últimas 3 h | [Pagamento sem desfecho](runbooks/payment-without-outcome.md) |
| `NexusPaymentContradicted` | Algum pagamento confirmado que o provedor passou a negar, sem espera: o dinheiro talvez não esteja mais lá, e o PRO que ele comprou continua valendo | [Tratamento de pagamentos](runbooks/payment-treatment.md) |
| `NexusPaymentProviderFailing` | Três ou mais chamadas ao provedor sem resposta útil em 15 min, sendo mais da metade delas, por 2 min | [Pagamento sem desfecho](runbooks/payment-without-outcome.md) |
| `NexusPaymentNotificationsRefused` | Três ou mais notificações sem prova em 1 h, e nenhuma provada nesse tempo | [Pagamento sem desfecho](runbooks/payment-without-outcome.md) |
| `NexusObservabilityTargetDown` | Um componente da pilha sem responder por 2 min | [Pilha de observabilidade](runbooks/observability-stack-failure.md) |
| `NexusTelemetryDataLost` | O collector descartou ou recusou telemetria nos últimos 10 min | [Pilha de observabilidade](runbooks/observability-stack-failure.md) |

Os limites são hipóteses, recalibradas com o `VAL-02`.

**Alerta disparado não é notificação entregue.** Não há Alertmanager nem outro canal configurado: o
alerta aparece no Prometheus e no Grafana, e só é visto por quem estiver olhando. Escolher e ligar um
canal (e-mail, chat, plantão) é decisão do responsável; até lá, nenhum alerta chega a alguém.

### 5.1 Tempo até o disparo: esperado e medido

Medido com falhas reais no Compose, por `scripts/observability-alerts-demo.sh`. O tempo conta do
início do sintoma até o estado `firing` no Prometheus. A faixa esperada soma o `for` da regra, a
janela do `rate`, o envio (15 s), a coleta (15 s) e a avaliação da regra.

| Alerta | Sintoma provocado | Esperado | Medido no PR 95 | Repetido na `main` | Limpou em |
|---|---|---|---|---|---|
| `NexusRateLimitRefusals` | 1.500 requisições de um endereço, logo depois de reiniciar a aplicação | 60 a 135 s | **77 s** | 88 s | 320 e 327 s |
| `NexusObservabilityTargetDown` | Tempo parado | 120 a 175 s | **127 s** | 138 s | 18 e 30 s |
| `NexusConnectionPoolSaturated` | Tabela trancada por outra sessão, 16 leitores | 120 a 180 s | **145 s** | 161 e 157 s | 76 s |
| `NexusTelemetryMissing` | Aplicação parada | 165 a 225 s | **193 s** (antes da correção: 496 s) | 208 s | 16 e 43 s |
| `NexusMigrationLockHeld` | Lock do Liquibase marcado como preso | 300 a 350 s | **320 s** | 328 s | 15 e 31 s |
| `NexusTelemetryDataLost` | Tempo parado, com traces chegando | 300 a 450 s | **321 s** | 328 s | 512 e 511 s |
| `NexusServerErrors` | Tabela trancada | 300 a 390 s | **339 s** | 351 s | 257 s |
| `NexusAuthenticationFailures` | 3 tokens forjados por segundo | 360 a 540 s | **424 s** | 419 s | 212 e 209 s |
| `NexusReadLatencyHigh` | Tabela trancada | 600 a 690 s | **638 s** | 650 s | 257 s |
| `NexusRestartLoop` | Terceira subida do processo em 15 min | até 120 s | **21 s** | 30 s | 691 s depois da última subida |

Os dois alertas de pagamento chegaram com o `PAY-06`, medidos do mesmo modo em 2026-12-29, duas vezes:

| Alerta | Sintoma provocado | Esperado | 1ª medição | 2ª medição | Limpou em |
|---|---|---|---|---|---|
| `NexusPaymentWithoutOutcome` | Cartão com 16 minutos de idade e provedor sem responder | 300 a 350 s | **323 s** | 340 s | 39 s |
| `NexusPaymentReconciliationStopped` | Fila da reconciliação trancada por outra sessão | 570 a 660 s | **620 s** | 622 s | 15 e 31 s |

Os dois que dependem de uma pessoa vieram com o tratamento operacional, medidos duas vezes no mesmo dia (grupo `treatment`):

| Alerta | Sintoma provocado | Esperado | Medido | Limpou em |
|---|---|---|---|---|
| `NexusPaymentChecksFailing` | Assinaturas trancadas por outra sessão enquanto a resposta do provedor é aplicada | 5 a 75 s | **21 s** e **29 s** | não medido: fica aceso até 3 h depois da última falha |
| `NexusPaymentDivergenceUntreated` | Dinheiro encontrado para um cartão que um operador fechou como não cobrado | até 75 s | **24 s** e **21 s** | 16 s e 15 s depois do tratamento |

`NexusPaymentChecksFailing` olha 3 h para trás porque um pagamento antigo só é consultado de hora em hora, e espera a
segunda falha porque uma só costuma ser uma conexão perdida. Nas duas medições, a plataforma se recuperou sozinha: com a
trava solta, a consulta seguinte confirmou o pagamento e ativou o PRO.

Os três sobre o que o provedor responde foram medidos três vezes em 2026-12-31 (grupo `provider`), a última com o código
final:

| Alerta | Sintoma provocado | Esperado | Medido | Limpou em |
|---|---|---|---|---|
| `NexusPaymentNotificationsRefused` | Três notificações assinadas com outra credencial | até 75 s | **15 s**, 21 s e 15 s | 15 a 30 s depois da primeira provada |
| `NexusPaymentProviderFailing` | Três compras que o provedor não atende | 120 a 195 s | **137 s**, 142 s e 137 s | 26 a 33 s depois de ele voltar a atender |
| `NexusPaymentContradicted` | O provedor passa a mostrar como cancelada a cobrança de um pagamento confirmado, duas vezes | até 75 s | **16 a 30 s**, nas seis vezes | 15 a 31 s depois do registro do operador |

`NexusPaymentNotificationsRefused` olha para um endereço público: um estranho consegue acendê-lo. Por isso ele se cala
assim que uma notificação provada chega na mesma hora, e o runbook ensina a separar o estranho da credencial trocada.

**O que eles não veem.** Uma devolução ou contestação feita no provedor sem que ninguém a registre aqui. Se o provedor
anunciar uma mudança na cobrança e passar a respondê-la como recusada ou cancelada, `NexusPaymentContradicted` chama
alguém. Se ele não anunciar nada, só o painel dele a mostra: um pagamento confirmado não volta a ser perguntado por conta
própria, e a detecção automática completa é posterior ao P0
([ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md)).

**Defeito achado ao olhar o painel com dados.** A linha do pior tempo de resposta do provedor nunca aparecia. A consulta
pedia `..._seconds_max`, e no Prometheus de verdade a série se chama `..._max_seconds`: o nome final só nasce no
collector. O teste repetia o mesmo engano, porque deduzia o nome em vez de observá-lo. Os dois foram corrigidos, e
`scripts/observability-demo.sh` passou a comparar todos os nomes citados nos painéis e nas regras com os que o Prometheus
em execução conhece; com o nome antigo, ele reprova.

**Defeito achado ao medir o painel.** Com o banco sem responder, a métrica de pagamentos sem desfecho vale `NaN`, para
nunca afirmar que não há ninguém esperando. O painel mostrava `0`, porque usava o último número válido do período.
Passou a mostrar "Sem resposta", conferido com a tabela trancada e liberada.

**Defeito achado pela medição.** `NexusConnectionPoolSaturated` levou 236 s na primeira vez e se apagou
durante o incidente. A regra comparava o valor instantâneo de requisições em espera, que às vezes é
zero entre duas ondas, e cada zero reiniciava os 2 minutos. Passou a usar a média de 1 minuto. A série
medida virou cenário sintético (a regra antiga o reprova), e o laboratório passou a exigir que o
alerta continue ativo até a recuperação.

**Defeitos achados pela repetição na `main`.** A leitura final do grupo de banco recebeu `429`: com o
banco livre, os 16 leitores, todos da mesma pessoa, pediam 70 leituras por segundo contra o limite de
20, e a recuperação era medida sobre recusas. Os leitores passaram a 16 por segundo, e o grupo foi
repetido sem recusas. Isso mostrou que as recusas diluíam também as regras: naquele minuto a taxa de
erros aparecia como 5,5% e era 16,6%. Um cliente insistente poderia esconder uma queda do banco, então
`NexusServerErrors`, `NexusReadLatencyHigh` e os dois painéis equivalentes deixaram de contar o `429`.
Os 137 s medidos antes para esses dois alertas limparem vinham dessa diluição; o valor real é 257 s.

**A mesma diluição pelas páginas da interface (`WEB-01`, 2026-12-27).** A aplicação passou a servir
as páginas e os arquivos da interface, que respondem `200` em milissegundos sem tocar o banco e
continuam respondendo enquanto a API falha. Contados no total, repetiriam o defeito acima: cada
carregamento de página soma várias requisições rápidas e bem-sucedidas ao denominador da taxa de
erro e à distribuição de latência. As duas regras e os dois painéis passaram a deixar fora do total
os endereços da interface (`uri!~"/|/home|/assets/.*"` naquela entrega; o filtro acompanha o
catálogo de páginas, que desde o `WEB-09` tem treze: `/`, `/home`, `/organizations`,
`/new-organization`, `/overview`, `/projects`, `/project`, `/members`, `/plan`, `/checkout`, `/audit`,
`/settings` e `/invitation`); um `5xx`
em qualquer endereço continua contando como erro. Dois cenários novos do `promtool` provam os dois lados (a regra sem o filtro
reprova), e `ObservabilityConfigurationFilesTest` falha se uma página for acrescentada ao catálogo
sem entrar no filtro ou se o filtro citar um endereço que não é página. **O disparo real dos
alertas (laboratório de 40 minutos) não foi repetido depois dessa mudança**: a prova é a sintética.

O laboratório também confere que nenhum alerta está ativo antes dos sintomas e que todos limpam
depois da recuperação, menos `NexusPaymentChecksFailing`, que olha três horas para trás. Os cenários em que cada regra **não** deve disparar são sintéticos
(`alerts.test.yml`, com `promtool`).

## 6. Sinais de operação do `OBS-07`

| Item | Situação |
|---|---|
| (a) `401` localizável pelo correlation id sem mudar o nível de log | **Resolvido**: busca no Tempo por `nexus.correlation_id`, mais a contagem por código em `nexus_http_problems_total` |
| (b) Motivo da falha de migração no evento de erro, com o changeset | **Resolvido pelo `GOV-36`**: o job imprime a causa raiz e termina com 1 ([falha de migração](runbooks/migration-failure.md)) |
| (c) Lock de changelog preso detectável | **Resolvido**: o advisory lock do job é liberado com a sessão e não fica preso. O lock da tabela do Liquibase fica, se um job for morto no meio; a aplicação em execução o observa por uma função restrita que devolve só um booleano, e `NexusMigrationLockHeld` dispara depois de 5 min. **Limite:** quem observa é a aplicação; sem nenhuma no ar (primeira instalação), o sinal é `NexusTelemetryMissing` e o job que não termina |
| (d) Credencial de runtime errada detectada na subida | **Resolvido pelo `GOV-36`**: a checagem do schema abre o pool na subida, e a aplicação não sobe |
| (e) Ciclo de reinício visível sem consultar `restartCount` | **Resolvido**: `NexusRestartLoop` e o painel "Tempo no ar" |

## 7. Validação

| Prova | Onde | Resultado |
|---|---|---|
| Redação dos traces | `RedactingSpanExporterTest` (7) | Mensagem e pilha da exceção, atributos, eventos, ligações e descrição mascarados; o nome de um atributo basta para esconder o valor; a cadeia montada pelo Spring Boot, da observação ao exportador; identificadores do span preservados |
| Redação | `SensitiveDataRedactorTest` (71) | Cada padrão removido, em cada forma em que se escreve; identificadores (20 mil sorteados), rotas, durações e códigos preservados; textos de 400 mil caracteres preparados para travar os padrões; aplicada a valores aninhados pelo customizador |
| Medidores | `TelemetryIntegrationTest` (5) | Problema contado por status e código; provisionamento contado uma vez, por ação; ação depois do commit roda no commit e nunca no rollback, com o gerenciador de transações real; nenhum medidor da suíte tem rótulo de tenant ou identidade, nem valor com identificador |
| Indicadores financeiros | `PaymentIndicatorsIntegrationTest`, `PaymentOutcomeMetersTest` | Cada desfecho contado uma vez, por meio, com o tempo desde a criação, só depois do commit; toda combinação possível em zero desde a subida |
| Nomes dos sinais | `SignalNamesIntegrationTest` (3) | Toda série, todo rótulo e todo valor citado nos painéis e nas regras existe nos medidores da aplicação, e todo percentil tem faixas de onde ser calculado |
| Dados de pagamento em todos os canais | `FinancialDataPrivacyIntegrationTest`, `PublishedContentPrivacyTest` | [Pagamentos, seção 8](../architecture/PAYMENTS.md#8-dados-do-pagador-gov-19) |
| Regras de alerta | `AlertRulesIntegrationTest` (3), `promtool test rules` | 36 cenários sintéticos: cada regra tem ao menos um em que dispara e um em que fica em silêncio; configuração do Prometheus e do collector validada com as imagens fixadas do Compose |
| Disparo real | `scripts/observability-alerts-demo.sh` | Falhas reais, tempos na seção 5.1 |
| Configuração | `ObservabilityConfigurationFilesTest` (5), `promtool check rules`, `otelcol validate` | 17 regras válidas, cada uma com runbook existente; configuração do collector válida; as regras e os painéis de erro e latência deixam fora do total exatamente as páginas do catálogo da interface. Mutações: rótulo `tenant_id` num painel, runbook inexistente num alerta e página fora do filtro, todas reprovadas |
| Ponta a ponta | `scripts/observability-demo.sh` (36 verificações; cria a própria pessoa e a própria organização, sem depender de outro laboratório) | Métricas no Prometheus, `401` achado no Tempo pelo correlation id, linha de log achada no Loki pelo correlation id, nenhuma credencial, JWT ou e-mail na última hora de logs do Loki, nada do que os pagamentos da execução carregaram em rótulo, span ou linha de log, 5 dashboards e 3 fontes de dados provisionados, seis alvos no ar, contadores de recusa desde a subida, lock de migração livre, 17 regras com runbook, toda série da aplicação e do framework citada nos painéis e nas regras presente no Prometheus com aquele nome, e faixas em todo tempo de que um painel calcula percentil |
| Recusas por limite | [Vizinho barulhento](runbooks/noisy-neighbor.md), validação em runtime | Aumento da métrica igual ao número de recusas de cada cenário do laboratório de abuso; `NexusRateLimitRefusals` em `firing` |

**Memória medida** neste ambiente, com a pilha inteira em execução depois dos laboratórios:
1.382 MiB no total, sendo cerca de 430 MiB nos cinco serviços de observabilidade (limites: 1.248 MiB
depois do ajuste do Tempo; eram 1.120 MiB). **Não** é a medição no notebook de 4 GB (`FND-10`).

## 8. Limites

- **O Prometheus não vigia a si mesmo por fora.** Se ele cair, nenhum alerta dispara, nem sobre ele.
  Um vigia externo exige um canal de notificação, que não existe.
- **A pilha já ficou cega sem avisar.** A medição de carga (`VAL-02`) encontrou o
  Tempo em ciclo de reinício: 66 mortes por memória, sem nenhum alerta, e a única pista era o
  collector registrando "Exporting failed. Dropping data". A causa eram os blocos padrão do
  ingester, que ficam em memória por até 30 min. Cortar e compactar um bloco grande passava dos
  256 MiB do contêiner, e cada reinício reproduzia o mesmo bloco do WAL. Correção: blocos de até 5
  min ou 16 MiB, `GOMEMLIMIT` de 300 MiB e o limite do contêiner em 384 MiB
  (`infra/observability/tempo/tempo.yaml`, `compose.yaml`).
  Validada numa carga de 11 min sem reinício ([performance](../testing/PERFORMANCE.md)). Hoje
  essa falha dispara `NexusObservabilityTargetDown` e `NexusTelemetryDataLost`.
- **`NexusTelemetryDataLost` continua por até 10 min** depois da última perda: compara com o total de
  dez minutos antes.
- Sem Alertmanager: alertas não notificam.
- Retenção de 2 dias em Prometheus, Tempo e Loki: é um laboratório, não produção.
- O collector lê só a partir do início dele (`start_at: end`): linhas anteriores não vão ao Loki.
- O que os operadores registram não aparece em `nexus_audit_events_total`: quem grava esses eventos é o banco, e não a
  aplicação que conta. O tratamento é visto pelo indicador que volta a zero e pelo histórico de cada pagamento.
- Métricas de outbox, Redis e RabbitMQ entram com as respectivas capacidades.
- Runbooks ainda não escritos, porque dependem de capacidades futuras: [lista](runbooks/README.md).
