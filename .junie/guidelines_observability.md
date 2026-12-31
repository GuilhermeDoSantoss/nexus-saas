# Diretrizes de observabilidade

Regras de métricas, logs, tracing, dashboards, auditoria e runbooks.

## Quando consultar

Antes de adicionar métrica, log, span, endpoint do Actuator, dashboard, alerta ou runbook — e
sempre que um fluxo novo precisar ser diagnosticável em operação.

## 1. Stack

Spring Boot Actuator · Micrometer · OpenTelemetry (SDK/Collector) · Prometheus · Grafana ·
Tempo · Loki. A stack de observabilidade roda no profile `observability` do Docker Compose, com
limites de memória; não faz parte do conjunto core, que sobe por padrão (máquina de referência
com 4 GB).

Observabilidade é incremental: cada capacidade entrega suas métricas, logs e spans junto com o
código. Dashboards e runbooks são consolidados depois, mas a instrumentação não é adiada.

## 2. Três trilhas distintas

| Trilha | Pergunta que responde | Destino | Regras |
|---|---|---|---|
| **Auditoria de negócio** | Quem fez o quê, em qual organização, quando? | Tabela `audit_events` (PostgreSQL, RLS, append-only) | Módulo `audit`; visível ao cliente autorizado |
| **Log de segurança** | Houve tentativa negada, falha de autenticação, webhook inválido? | Logs estruturados (Loki) | Operação/segurança; não vai para a tabela de auditoria |
| **Telemetria técnica** | O sistema está saudável e rápido? | Métricas (Prometheus), traces (Tempo), logs | Operação |

Não misturar: nem todo evento técnico é evento de auditoria, e auditoria não substitui log.

## 3. Logs

- Estruturados (JSON) em stdout. Campos fixos: `timestamp`, `level`, `logger`, `message`,
  `correlationId`, `traceId`, `spanId`, `module`, e — quando houver — `event` (nome estável).
- **Correlation ID**: header `X-Correlation-Id`. Aceito da entrada somente se bem formado
  (8 a 64 caracteres, letras, dígitos, `.`, `_` e `-`, começando por letra ou dígito); caso
  contrário, substituído por um UUID gerado, sem erro. Devolvido no header de resposta e na
  extensão `correlationId` do Problem Details. Propagado por MDC (chave `correlationId`) e
  removido em `finally` ao fim da requisição, inclusive no dispatch de erro
  (`CorrelationIdFilter`). O valor aceito do cliente é só um rótulo de diagnóstico: nunca é
  usado para autorizar, identificar tenant ou deduplicar.
- Cada resposta de erro gera **uma** linha `HTTP problem status=… code=… method=… route=…`, com
  o padrão da rota e nunca o caminho bruto: `5xx` em `ERROR` com stack trace, `403` em `WARN`,
  `401` em `DEBUG`, demais `4xx` em `INFO`. Entrada de erro vinda do logger do container
  (`org.apache.catalina`) indica falha que escapou da aplicação e deve ser investigada: ela não
  tem correlation id.
- Níveis: `ERROR` = falha que exige ação; `WARN` = anomalia tolerada (negação de acesso
  suspeita, retry, webhook rejeitado); `INFO` = evento de negócio relevante; `DEBUG` =
  diagnóstico, desligado por padrão.
- Mensagens parametrizadas, em inglês, com chave=valor estável.
- `tenantId` **pode** aparecer em log (é necessário para investigar incidente), mas **não** em
  label de métrica.

### Redação obrigatória

Nunca registrar: senha, token, cookie, header `Authorization`, secret, token ou hash de
convite, CVV, número completo de cartão, CPF ou CNPJ, código Pix, linha digitável, payload de
pagamento, corpo de request/response de provedor, dado pessoal desnecessário. E-mail mascarado
(`j***@dominio`). Um dado novo desta lista ganha o padrão em `SensitiveDataRedactor` e a amostra no
teste dele, na mesma mudança.

- Não logar objetos inteiros de request/DTO; logar campos escolhidos.
- Exceção inesperada: stack trace no log, nunca na resposta HTTP.

## 4. Métricas

### Técnicas (RED + saturação)

| Métrica | Fonte |
|---|---|
| Taxa, erros e duração por rota (p50, p95, p99) | `http.server.requests` (Micrometer) |
| Pool de conexões (ativas, ociosas, pendentes, tempo de aquisição) | HikariCP |
| JVM (heap, GC, threads) e processo (CPU) | Micrometer |
| Espera por lock / duração de transação crítica | Timer próprio |
| Erros de autenticação e autorização | Counter próprio por motivo |
| Chamadas a provedores externos (taxa, erro, duração, timeout) | Timer por provedor e operação |
| Backlog do outbox, retries, DLQ (P1) | Gauges/counters |

### De negócio

Organizações provisionadas · convites enviados e aceitos · projetos criados · criações
rejeitadas por quota · tarefas concluídas · pagamentos iniciados, confirmados, recusados e
expirados por método · ativações do PRO.

### Regras

- Nomes em `snake_case` com prefixo `nexus_` e unidade no nome quando aplicável
  (`nexus_payments_confirmed_total`).
- **Cardinalidade**: labels só com conjuntos pequenos e fechados (`method`, `outcome`, `plan`,
  `payment_method`, `reason`). **Proibido** label com `tenant_id`, `user_id`, `project_id`,
  e-mail, path não normalizado ou mensagem de erro.
- Rota como template (`/organizations/{tenantId}/projects`), nunca com o ID real.
- Métrica de negócio é incrementada depois do commit da transação (ou derivada do banco), para
  não contar operação que sofreu rollback.
- Métrica nova entra no dashboard correspondente no mesmo PR ou gera item no checklist.

## 5. Tracing

- OpenTelemetry com propagação W3C Trace Context. Spans automáticos para HTTP server, JDBC e
  cliente HTTP; spans manuais apenas em passos de negócio relevantes (reserva de quota,
  confirmação de pagamento).
- Atributos de span seguem a mesma regra de redação dos logs. Sem SQL com valores, sem corpo
  de requisição.
- Chamadas a provedores externos carregam o trace; não enviar headers internos sensíveis ao
  provedor.
- Amostragem configurável por ambiente; em desenvolvimento pode ser 100%.

## 6. Actuator e health

- Liveness: o processo está vivo (sem dependências externas).
- Readiness: pronto para tráfego (inclui PostgreSQL; Keycloak não derruba readiness — degrada
  o login).
- Métricas e traces saem por OTLP para o collector do profile `observability` (`OBS-03`), e a
  aplicação não expõe `/actuator/prometheus`; logs saem do arquivo JSON já redigido, lido pelo
  collector. Detalhes em `docs/operations/OBSERVABILITY.md`.
- Público: apenas `health` sem detalhes e `info`. `prometheus` e demais em porta de gestão ou
  rede restrita. `env`, `heapdump`, `configprops`, `beans` não expostos.

## 7. Dashboards (Grafana, versionados em `infra/`)

Saúde da aplicação · RED por rota · rejeições de autenticação e autorização (contagem por
motivo, sem tenant ID bruto como label) · PostgreSQL · pool de conexões · pagamentos · quotas ·
Redis (P1) · RabbitMQ, backlog e DLQ (P1).

- Dashboards como código (JSON provisionado), sem edição manual não versionada.
- Todo painel tem uma pergunta operacional clara; painel sem dono/uso é removido.

## 8. Alertas

- Baseados em sintoma (taxa de erro, latência p95, saturação do pool, pagamentos presos em
  `PROCESSING`, backlog crescente), não em causa.
- Todo alerta aponta para um runbook. Alerta sem runbook não é criado.

## 9. Runbooks (`docs/operations/runbooks/`)

Lista obrigatória: suspeita de vazamento cross-tenant · problemas de autorização · noisy
neighbor · falha de quota · pagamento não confirmado · webhook indisponível · falha do
PostgreSQL · falha de migration · Redis indisponível · RabbitMQ indisponível · backlog elevado
· DLQ · backup · restore · rollback e recuperação.

Formato de cada runbook, nesta ordem: Sintoma → Impacto → Diagnóstico (comandos e consultas
concretas, com a saída observada) → Causas prováveis → Recuperação (começa pela mitigação
imediata, quando existir) → Verificação → Prevenção (inclui o que revisar depois do incidente) →
Validação em runtime → Não validado em runtime. Uma investigação de segurança, como a de suspeita
de vazamento cross-tenant, pode seguir um roteiro próprio em que a contenção e a preservação de
evidências vêm antes do diagnóstico.

- **Só entra como procedimento o que foi executado** em ambiente de teste. A seção "Validação em
  runtime" registra a data, a falha injetada, como foi injetada, o que foi observado e o tempo
  de recuperação quando medido. Tempo medido é uma medição, não meta nem garantia.
- **O que não foi exercitado fica na seção "Não validado em runtime"** e não deve ser seguido
  como procedimento.
- **Runbook de capacidade que ainda não existe não é escrito:** entra na mesma entrega da
  capacidade, com a necessidade registrada no checklist.
- Nenhum runbook contém senha, token, segredo ou valor do `.env`; variáveis são citadas pelo
  nome. Saídas de comando são reais e recortadas.

Índice e runbooks existentes: [`docs/operations/runbooks/`](../docs/operations/runbooks/README.md).

## 10. Evidências

- Número de performance ou confiabilidade só é publicado se medido, com ambiente, commit,
  dataset e configuração registrados em `evidence/` ou `benchmarks/`.
- Meta é hipótese até ser medida; rotular explicitamente.

## 11. Checklist rápido

- [ ] O fluxo novo é diagnosticável por `correlationId` de ponta a ponta?
- [ ] Nenhum dado sensível em log, span ou métrica?
- [ ] Nenhum label de alta cardinalidade (tenant, usuário, ID, path bruto)?
- [ ] Evento de negócio na auditoria; evento técnico/segurança no log — sem misturar?
- [ ] Métrica de negócio contada só após commit?
- [ ] Dashboard e runbook atualizados ou pendência registrada?
