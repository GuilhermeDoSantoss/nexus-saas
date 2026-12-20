# C4 — Deployment

> **Summary (EN):** Three execution environments: local Docker Compose sized for a 4 GB RAM
> laptop (default core services, plus optional `observability` and `integration` profiles in a
> single `compose.yaml`), GitHub Actions for
> the heavy suites, and a reference production topology that is documented but **not
> provisioned**. Memory limits are initial proposals to be tuned with real measurements.

Status: Proposta inicial — sem código implementado.

## 1. Desenvolvimento local — Docker Compose (conjunto core e profiles opcionais)

```mermaid
flowchart TB
    dev["Desenvolvedor<br/>browser e IDE"]

    subgraph laptop["Notebook de referência — 4 GB RAM"]
        subgraph host["Processos no host"]
            gradle["Gradle Wrapper<br/>build e testes rápidos"]
            vite["Vite dev server<br/>opcional, proxy para a app"]
        end

        subgraph core["Conjunto core — padrão, sem profile"]
            app["nexus-app<br/>Spring Boot, Java 21<br/>limite proposto 512 MB"]
            pg[("postgres 17<br/>limite proposto 256 MB<br/>volume nomeado")]
            kc["keycloak 26<br/>realm importado<br/>limite proposto 768 MB"]
        end

        subgraph obs["Profile observability — sob demanda"]
            otel["otel-collector<br/>128 MB"]
            prom["prometheus<br/>256 MB"]
            tempo["tempo<br/>256 MB"]
            loki["loki<br/>256 MB"]
            graf["grafana<br/>256 MB"]
        end

        subgraph msg["Profile integration — P1, sob demanda"]
            rabbit[["rabbitmq 4<br/>384 MB"]]
            redis[("redis 8<br/>128 MB, maxmemory definido")]
        end
    end

    pagbank["PagBank — sandbox<br/>internet"]

    dev --> app
    dev -.-> vite
    vite -.->|"proxy same-origin"| app
    app --> pg
    app --> kc
    app -->|"saída HTTPS"| pagbank
    pagbank -.->|"notificação exige URL pública<br/>túnel apenas em homologação"| app
    app -.-> otel
    otel -.-> prom
    otel -.-> tempo
    otel -.-> loki
    graf -.-> prom
    graf -.-> tempo
    graf -.-> loki
    app -.-> rabbit
    app -.-> redis
```

| Conjunto / profile do Compose | Serviços | Soma dos limites propostos | Quando usar |
|---|---|---|---|
| Core (padrão, sem profile) | app, PostgreSQL, Keycloak | ~1,5 GB | Desenvolvimento diário |
| `observability` | + OTel Collector, Prometheus, Tempo, Loki, Grafana | + ~1,15 GB | Sob demanda, de preferência sem o Gradle em execução |
| `integration` (P1) | + RabbitMQ, Redis, worker | + ~0,5 GB (sem o worker) | Sob demanda |

Tudo em um único `compose.yaml` na raiz. O profile `integration` do Compose não é o profile
`integration` do Spring (usado pelos testes de integração).

Os valores de memória são **propostas iniciais não medidas**. Devem ser ajustados com medições
reais na microtarefa de bootstrap e registrados em [`STACK.md`](../STACK.md). Subir o conjunto
core e os dois profiles simultaneamente junto com o build não cabe em 4 GB; nesse caso a evidência
vem do CI.

## 2. Integração contínua — GitHub Actions

```mermaid
flowchart LR
    pr["Pull Request<br/>ou push na branch principal"]

    subgraph runner["Runner GitHub Actions — efêmero"]
        build["Backend<br/>gradlew clean check<br/>unitários, ArchUnit, Spotless"]
        it["Integração<br/>Testcontainers:<br/>PostgreSQL real, Keycloak"]
        fe["Frontend<br/>npm ci, lint, testes JS, build Vite"]
        e2e["E2E<br/>Playwright desktop e mobile<br/>contra o ambiente Compose"]
        sec["Segurança<br/>CodeQL, Gitleaks, Trivy,<br/>SBOM CycloneDX"]
        image["Imagem Docker<br/>identificada pelo SHA<br/>somente na branch principal"]
    end

    evidence["Relatórios e evidências<br/>artefatos do workflow"]

    pr --> build
    pr --> fe
    pr --> sec
    build --> it
    it --> e2e
    fe --> e2e
    e2e --> image
    sec --> image
    build --> evidence
    it --> evidence
    e2e --> evidence
    sec --> evidence
```

Gates vermelhos bloqueiam merge. As suítes que não cabem no notebook de referência
(Testcontainers com Keycloak, Playwright completo, scanners) têm o CI como fonte de evidência.
Nenhuma suíte automatizada chama o sandbox do provedor de pagamentos.

## 3. Produção de referência — não provisionada

```mermaid
flowchart TB
    users["Pessoas e integradores<br/>internet"]
    pagbank["PagBank"]

    subgraph prod["Topologia de referência — não provisionada"]
        proxy["Proxy reverso / load balancer<br/>terminação TLS"]
        subgraph appTier["Aplicação — instâncias do mesmo artefato"]
            app1["nexus-app<br/>profile web"]
            worker["nexus-app<br/>profile worker — P1"]
        end
        pg[("PostgreSQL 17 gerenciado<br/>backup e restore testados")]
        kc["Keycloak dedicado<br/>com banco próprio"]
        rabbit[["RabbitMQ — P1"]]
        redis[("Redis — P1")]
        obs["Stack de observabilidade<br/>OTel, Prometheus, Tempo, Loki, Grafana"]
        secrets["Gerenciador de secrets"]
    end

    users -->|"HTTPS"| proxy
    pagbank -->|"notificação HTTPS"| proxy
    proxy --> app1
    proxy --> kc
    app1 --> pg
    app1 --> kc
    worker -.-> pg
    worker -.-> rabbit
    app1 -.-> redis
    app1 -.-> obs
    worker -.-> obs
    secrets -.-> app1
    secrets -.-> worker
```

Esta topologia é apenas referência de arquitetura. Nenhum recurso foi criado e nada aqui
descreve um ambiente existente. Terraform e Kubernetes são evoluções P2 condicionadas a ADRs
específicos.

## Regras e invariantes representadas

- **Sem `latest`:** toda imagem é fixada por versão (e digest, registrado em `STACK.md`).
- **Roles de banco separadas:** a aplicação conecta com a role de runtime (sem `BYPASSRLS`,
  sem propriedade das tabelas); migrations usam role distinta.
- **Secrets fora do repositório:** variáveis de ambiente a partir de `.env` local não
  versionado; `.env.example` sem credenciais reais.
- **HTTPS:** cookie de sessão `Secure` fora do desenvolvimento local. A exceção HTTP local é
  explícita, restrita ao profile de desenvolvimento e documentada.
- **Healthchecks:** cada serviço declara healthcheck e a aplicação só inicia depois de
  PostgreSQL e Keycloak estarem saudáveis.

## Caminhos de falha relevantes

| Falha | Efeito | Mitigação prevista |
|---|---|---|
| Memória insuficiente no notebook | Containers encerrados por OOM, testes instáveis | Limites por serviço, profiles sob demanda, suítes pesadas no CI |
| Notificação financeira não alcança `localhost` | Pagamento não confirma por notificação | Reconciliação por consulta autenticada; túnel apenas em homologação autorizada |
| Sessão em memória com mais de uma instância | Perda de sessão ao trocar de instância | Afinidade ou armazenamento compartilhado — decisão do ADR-004 |
| Volume do PostgreSQL removido | Perda dos dados locais | Backup e restore documentados nos runbooks |

## ADRs relacionados

- [ADR-001 — Monólito modular](../../adr/ADR-001-modular-monolith.md)
- [ADR-008 — Transactional Outbox e RabbitMQ](../../adr/ADR-008-transactional-outbox-and-rabbitmq.md)
- [ADR-009 — Cache Redis tenant-scoped](../../adr/ADR-009-tenant-scoped-redis-cache.md)
- [ADR-011 — Deployment e observabilidade](../../adr/ADR-011-deployment-and-observability.md)
