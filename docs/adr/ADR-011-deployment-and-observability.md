# ADR-011 — Deployment por profiles e observabilidade

- **Status:** Proposto
- **Data:** 2026-12-20
- **Capacidades afetadas:** Engineering Foundation, Observability & Operations
- **Prioridade:** P0 (essencial) · P1 (ampliada)

## Contexto

A máquina de desenvolvimento de referência tem 4 GB de RAM. O conjunto completo (aplicação,
PostgreSQL, Keycloak, frontend, coletor, Prometheus, Grafana, Tempo, Loki, RabbitMQ, Redis) não
cabe nela ao mesmo tempo. A qualidade dos testes não pode ser reduzida por causa disso, e a
observabilidade precisa existir desde o início sem ser pré-requisito para rodar o produto.

## Decisão

### Ambientes por profile do Docker Compose

Um único `compose.yaml` na raiz do repositório, como define o Blueprint v3.1 ("compose core com
recursos limitados; profiles integration e observability").

| Conjunto / profile | Serviços | Onde roda |
|---|---|---|
| Core (padrão, sem profile) | PostgreSQL, Keycloak, aplicação | Máquina de 4 GB |
| `observability` | OTel Collector, Prometheus, Grafana, Tempo, Loki | Sob demanda; CI |
| `integration` | Redis, RabbitMQ, worker | Sob demanda; CI (P1) |

- Profiles do Compose escolhem serviços. Profiles do Spring escolhem configuração: `dev` para
  execução local e `integration` para os testes de integração. O nome em comum não os liga.

- Todo serviço tem limite de memória e healthcheck. Os limites iniciais são proposta e serão
  ajustados com medição na máquina alvo.
- Imagens fixadas por tag e digest. `latest` é proibido.
- No desenvolvimento diário, a aplicação e o Vite podem rodar fora de container para economizar
  memória.
- JVM e Gradle com heap limitado e sem paralelismo agressivo na máquina de 4 GB.

### Artefato

- Dockerfile multi-stage, imagem final com JRE Temurin 21, usuário não-root, identificada pelo
  SHA do commit.
- Configuração por variáveis de ambiente; `.env.example` sem credenciais reais.
- Migrations executadas com a role de migrations, **antes** de a aplicação aceitar tráfego; o
  runtime conecta apenas com a role de runtime.

### Onde cada suíte roda

| Suíte | Máquina de 4 GB | CI |
|---|---|---|
| Unitários, ArchUnit, formatação | Sim | Sim |
| Integração com PostgreSQL (Testcontainers) | Sim, por classe ou módulo | Sim, completa |
| Integração com Keycloak real | Opcional | Sim |
| E2E com Playwright | Subconjunto | Sim, completa |
| Carga (k6), backup e restore | Não | Ambiente autorizado |

Toda entrega declara o que rodou em cada lugar e o que ficou pendente.

### Observabilidade

- **Essencial (P0):** Actuator (health com liveness e readiness, info, métricas), Micrometer,
  logs estruturados em JSON com `correlationId` e `traceId`, redação de dados sensíveis.
  Endpoints de gestão em porta separada, não expostos publicamente.
  *Nota de implementação:* não há porta de gestão separada. Só o endpoint `health` é exposto, a cadeia
  de segurança libera apenas as sondas de saúde, e as métricas saem por OTLP, sem endpoint HTTP.
- **Ampliada:** Micrometer e logs exportados por OTLP ao OpenTelemetry Collector, que encaminha
  para Prometheus (métricas), Tempo (traces) e Loki (logs); dashboards Grafana versionados no
  repositório.
  *Nota de implementação (2026-12-26, `OBS-03`):* métricas e traces saem por OTLP, como decidido.
  Os **logs** chegam ao Loki por outro caminho: o collector lê o arquivo JSON que a aplicação já
  escreve redigido, num volume compartilhado só para leitura, em vez de um appender OTLP. Assim a
  redação acontece num único ponto, que vale para o console e para o Loki, sem dependência *alpha*
  nova e sem caminho de host nem usuário root. O destino e a topologia não mudam. Detalhes em
  [observabilidade](../operations/OBSERVABILITY.md).
- **Cardinalidade:** nenhum label com identificador bruto de tenant, usuário ou recurso. Análise
  por tenant é feita por logs e traces, não por métricas.
- **Auditoria de negócio** (ADR e tabela próprios) é distinta de logs técnicos e de segurança.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Kubernetes local (kind, minikube) | Próximo de um cluster real | Não cabe em 4 GB; não é requisito do P0 | Experimento P2, com ADR próprio |
| Um único Compose com tudo | Um comando | Não sobe na máquina alvo | Inviável |
| Agente Java do OpenTelemetry | Instrumentação automática ampla | Custo de memória e de inicialização | Micrometer com exportação OTLP é suficiente; reavaliar se faltar cobertura |
| Somente logs, sem métricas | Simples | Sem RED, sem alertas | Insuficiente para operação |
| Serviço de observabilidade gerenciado | Sem operação | Custo e envio de dados a terceiros sem autorização | Fora do escopo |

## Consequências

- Positivas: o ambiente essencial cabe na máquina alvo; a observabilidade completa existe e é
  reproduzível, mas é opcional localmente.
- Negativas: o desenvolvedor não vê traces e dashboards no dia a dia; parte da evidência de
  qualidade só existe em CI; diferenças entre local e CI podem esconder problemas de ambiente.
- Mitigação: o CI é a fonte de verdade dos gates; o pipeline sobe o ambiente completo.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Conectar o runtime com a role de migrations | RLS deixa de ser prova de isolamento | Teste que verifica o usuário corrente da conexão do pool |
| Expor todos os endpoints do Actuator | Vazamento de configuração e de dados internos | Smoke HTTP que verifica quais endpoints respondem |
| Adicionar `tenant_id` como label de métrica | Explosão de cardinalidade; exposição de identificadores | Revisão; teste que inspeciona as métricas expostas |
| Registrar corpo de requisição em log | Tokens, dados pessoais e de cartão em log | Teste de redação |

## Itens não verificados

- Consumo real de memória do conjunto core na máquina de 4 GB: a medir.
- ~~Propriedades e starters de OpenTelemetry no Spring Boot 4.1~~: em uso desde o `OBS-02`
  (`spring-boot-starter-opentelemetry`; [observabilidade](../operations/OBSERVABILITY.md)).
- ~~Digests das imagens~~: registrados em `versions.lock` e conferidos no build.
