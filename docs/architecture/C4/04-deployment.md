# C4 — Deployment

> **Summary (EN):** Three execution environments: local Docker Compose sized for a 4 GB RAM
> laptop (default core services plus an optional `observability` profile in a single
> `compose.yaml`; the `integration` profile is planned for P1), GitHub Actions for the heavy
> suites, and a reference production topology that is documented but **not provisioned**.

Status: o ambiente local (core e `observability`) e o pipeline existem; o profile `integration` (P1)
e a produção de referência, não.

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
            migrate["migrate<br/>job: aplica as migrations e termina<br/>limite 384 MiB"]
            app["app<br/>Spring Boot, Java 21<br/>limite 512 MiB"]
            pg[("postgres 17<br/>limite 384 MiB<br/>volume nomeado")]
            kc["keycloak 26<br/>realm importado<br/>limite 768 MiB"]
        end

        subgraph obs["Profile observability — sob demanda"]
            otel["otel-collector<br/>160 MiB"]
            prom["prometheus<br/>256 MiB"]
            tempo["tempo<br/>384 MiB"]
            loki["loki<br/>256 MiB"]
            graf["grafana<br/>192 MiB"]
        end

        subgraph msg["Profile integration — P1, ainda não existe"]
            rabbit[["rabbitmq 4"]]
            redis[("redis 8<br/>maxmemory definido")]
        end
    end

    pagbank["PagBank — sandbox<br/>internet"]

    dev --> app
    dev -.-> vite
    vite -.->|"proxy same-origin"| app
    migrate -->|"Liquibase"| pg
    migrate -->|"a app só inicia depois que<br/>o job termina com sucesso"| app
    app --> pg
    app --> kc
    app -.->|"HTTPS, só com o provedor pagbank ligado<br/>ainda sem nenhuma chamada feita"| pagbank
    pagbank -.->|"notificação: exige URL pública<br/>túnel apenas em homologação"| app
    app -.-> otel
    prom -.->|"scrape"| otel
    otel -.-> tempo
    otel -.-> loki
    graf -.-> prom
    graf -.-> tempo
    graf -.-> loki
    app -.-> rabbit
    app -.-> redis
```

| Conjunto / profile do Compose | Serviços | Soma dos limites | Quando usar |
|---|---|---|---|
| Core (padrão, sem profile) | app, PostgreSQL, Keycloak; o job `migrate` ([ADR-018](../../adr/ADR-018-separate-migration-job.md)) roda antes da app e termina | 1.664 MiB (sem o `migrate`, que nunca roda junto com a app) | Desenvolvimento diário |
| `observability` | + OTel Collector, Prometheus, Tempo, Loki, Grafana | + 1.248 MiB | Sob demanda, de preferência sem o Gradle em execução |
| `integration` (P1, ainda não existe) | + RabbitMQ, Redis, worker | A definir | Sob demanda |

Tudo em um único `compose.yaml` na raiz. O profile `integration` do Compose não é o profile
`integration` do Spring (usado pelos testes de integração).

Os limites são os do `compose.yaml` (`mem_limit`); o uso medido de cada container está no
[`STACK.md`](../STACK.md), seção 7.5. O consumo no notebook de 4 GB ainda não foi medido (`FND-10`).
Subir o conjunto core e os profiles simultaneamente junto com o build não cabe em 4 GB; nesse caso a
evidência vem do CI.

## 2. Integração contínua — GitHub Actions

```mermaid
flowchart LR
    pr["Pull Request, push na branch principal<br/>ou execução manual"]

    subgraph runner["Runner GitHub Actions — efêmero"]
        build["Backend<br/>gradlew clean check<br/>unitários, ArchUnit, Spotless"]
        it["Integração<br/>Testcontainers: PostgreSQL real<br/>provedor de identidade de teste"]
        fe["Frontend<br/>npm ci, lint, testes JS, build Vite,<br/>Playwright desktop e mobile sobre o build"]
        sec["Segurança<br/>CodeQL, Gitleaks, Trivy,<br/>SBOM CycloneDX"]
        image["Imagem Docker<br/>identificada pelo SHA, não publicada<br/>scan e smoke test sobre o Compose"]
        e2e["Jornadas de navegador<br/>Playwright contra essa imagem,<br/>com o Keycloak real"]
    end

    evidence["Relatórios e evidências<br/>artefatos do workflow"]

    pr --> build
    pr --> fe
    pr --> sec
    build --> it
    it --> image
    fe --> image
    image --> e2e
    build --> evidence
    it --> evidence
    fe --> evidence
    e2e --> evidence
    sec --> evidence
```

Um check obrigatório vermelho bloqueia o merge (`EXT-06`); quais são obrigatórios, a lista dos jobs e o
que cada um exige estão na [estratégia de CI/CD](../../operations/CI_CD_STRATEGY.md). As suítes que não
cabem no notebook de referência (Testcontainers, Playwright completo, scanners) têm o CI como fonte de
evidência. As jornadas de navegador contra a aplicação real, com Keycloak (`npm run e2e:runtime`),
rodam no mesmo job que sobe o ambiente para o smoke test, sobre a imagem que ele construiu.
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

- **Sem `latest`:** toda imagem é fixada por versão e digest, registrados no
  [`versions.lock`](../../../versions.lock).
- **Roles de banco separadas:** a aplicação conecta com a role de runtime (sem `BYPASSRLS`,
  sem propriedade das tabelas); as migrations usam role distinta, só no job `migrate`.
- **Secrets fora do repositório:** variáveis de ambiente a partir de `.env` local não
  versionado; `.env.example` sem credenciais reais.
- **HTTPS:** cookie de sessão sempre `Secure`, sem exceção por profile: os navegadores tratam
  `http://localhost` como contexto seguro (ADR-004).
- **Ordem de subida:** o job `migrate` espera o PostgreSQL saudável, e a aplicação só inicia depois
  que o job termina com sucesso (ADR-018). Ela não espera o Keycloak: sobe com ele fora do ar, e só o
  login e a validação de tokens dependem dele. PostgreSQL, Keycloak, aplicação, Prometheus e Grafana
  têm healthcheck.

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
