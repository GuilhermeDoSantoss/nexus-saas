# C4 — Container

> **Summary (EN):** One Spring Boot application serves the static frontend (same origin), the
> session-based BFF (`/app/api/v1`), the JWT-protected integration API (`/api/v1`) and the
> payment notification endpoint. Payments still run on a simulated provider. State lives in
> PostgreSQL 17 with Row-Level Security.
> RabbitMQ, Redis and the worker are P1 additions; the observability stack is an optional
> profile.

Status: implementado, exceto o worker, o RabbitMQ e o Redis (P1), os cartões pelo
PagBank e o SDK do provedor no navegador. O adaptador do Pix existe e ainda não fez nenhuma chamada ao PagBank.

```mermaid
flowchart TB
    user["Pessoa da organização<br/>OWNER, ADMIN, MANAGER, MEMBER, VIEWER"]
    integrator["Integrador empresarial<br/>sistema externo M2M"]
    pagbank["PagBank — sandbox"]
    keycloak["Keycloak 26<br/>realm nexus"]

    subgraph browser["Browser"]
        spa["Frontend estático<br/>HTML5, CSS3, JavaScript ES Modules,<br/>Bootstrap 5.3 — build Vite 7"]
    end

    subgraph nexus["Nexus SaaS"]
        subgraph app["Aplicação Spring Boot — Java 21, Tomcat 11 — artefato único"]
            static["Entrega dos assets<br/>mesmo origin"]
            bff["BFF<br/>/app/api/v1<br/>sessão + CSRF"]
            api["API de integração<br/>/api/v1<br/>JWT Bearer"]
            hook["Notificações financeiras<br/>/webhooks/payments/pagbank"]
            ops["Operação<br/>/actuator/health"]
            core["Módulos de negócio<br/>um domínio para todas as superfícies"]
        end

        db[("PostgreSQL 17<br/>RLS ENABLE + FORCE<br/>role runtime sem BYPASSRLS")]

        subgraph p1["P1 — evoluções operacionais"]
            worker["Worker<br/>mesmo artefato, outro profile"]
            rabbit[["RabbitMQ 4"]]
            redis[("Redis 8<br/>cache tenant-scoped")]
        end

        subgraph obs["Profile opcional — observability"]
            otel["OpenTelemetry Collector"]
            prom["Prometheus"]
            tempo["Tempo"]
            loki["Loki"]
            grafana["Grafana"]
        end
    end

    user --> spa
    spa -->|"GET assets"| static
    spa -->|"fetch same-origin<br/>cookie HttpOnly + header CSRF"| bff
    spa -.->|"Redirect de login e logout"| keycloak
    spa -.->|"SDK oficial: proteção dos<br/>dados de cartão e 3DS"| pagbank

    integrator -->|"Client Credentials"| keycloak
    integrator -->|"JWT Bearer"| api
    pagbank -->|"Notificação"| hook

    bff --> core
    api --> core
    hook --> core
    core -->|"JDBC, HikariCP<br/>set_config app.tenant_id por transação"| db
    core -->|"Code exchange, JWKS,<br/>RP-initiated logout"| keycloak
    core -->|"Cria cobrança e consulta status"| pagbank

    core -.->|"P1: grava outbox na mesma transação"| db
    worker -.->|"P1: relay lê outbox"| db
    worker -.->|"P1: publica e consome"| rabbit
    core -.->|"P1: leitura otimizada"| redis

    app -.->|"OTLP: métricas e traces<br/>logs: arquivo lido pelo collector"| otel
    prom -.->|"scrape do collector"| otel
    otel -.-> tempo
    otel -.-> loki
    grafana -.-> prom
    grafana -.-> tempo
    grafana -.-> loki
```

## Containers

| Container | Tecnologia | Responsabilidade | Prioridade |
|---|---|---|---|
| Frontend estático | HTML5, CSS3, JavaScript (ES Modules), Bootstrap 5.3, Vite 7 | Interface. Compilado pelo Vite e servido pela própria aplicação, no mesmo origin. | P0 |
| Aplicação | Java 21, Spring Boot, Spring MVC, Tomcat 11 | Único artefato implantável; expõe as quatro superfícies HTTP e contém todos os módulos. | P0 |
| PostgreSQL | PostgreSQL 17 | Fonte de verdade de dados, autorização, quota e confirmação financeira. RLS em todas as tabelas tenant-scoped. | P0 |
| Keycloak | Keycloak 26 | Identidade: Authorization Code + PKCE para pessoas, Client Credentials para M2M. | P0 |
| Worker | Mesmo artefato, profile de execução diferente | Relay da outbox e consumers assíncronos. | P1 |
| RabbitMQ | RabbitMQ 4 | Transporte de eventos, entrega at-least-once, DLQ. | P1 |
| Redis | Redis 8 | Cache de leitura com chaves tenant-scoped e TTL. Nunca decide autorização, quota ou pagamento. | P1 |
| Observabilidade | OTel Collector, Prometheus, Grafana, Tempo, Loki | Métricas, traces e logs. Profile opcional do Docker Compose. | P0 básico, ampliado em P1 |

## Superfícies HTTP da aplicação

| Superfície | Autenticação | Proteções específicas |
|---|---|---|
| `/app/api/v1` (BFF) | Sessão em cookie `HttpOnly`, `SameSite=Lax`, sempre `Secure` | CSRF em mutações, proteção contra session fixation |
| `/api/v1` (integração) | JWT Bearer | Assinatura, `exp`, `iss`, `aud`, scopes, vínculo do service principal com o tenant |
| `/webhooks/payments/pagbank` | Mecanismo oficial do provedor; nada da mensagem vale sem a consulta autenticada, que a rotina de reconciliação faz depois | Sem sessão, dispensa de CSRF só para esta operação, corpo limitado, rate limit |
| `/actuator/**` | Nenhuma nos três probes de saúde; todo o resto é negado | Só o endpoint `health` é exposto, sem detalhes; não há porta de gestão separada |

## Regras e invariantes representadas

- **Mesmo origin:** frontend e BFF compartilham origin, o que dispensa CORS e permite cookie
  `SameSite=Lax`. O JavaScript nunca recebe JWT.
- **Um só domínio:** BFF, API de integração e endpoint de notificações convergem para os mesmos
  módulos de negócio. A API de integração tem use cases próprios de leitura
  (`*ForIntegrationUseCase`), sobre o mesmo domínio e a mesma persistência.
- **Contexto de tenant por transação:** toda transação tenant-scoped define
  `app.tenant_id` como primeiro comando, na mesma conexão.
- **Redis não é autoridade:** a seta para o Redis é apenas de leitura otimizada; PostgreSQL
  permanece a fonte de verdade.
- **Worker não é um segundo sistema:** é o mesmo código com outro profile, preservando o
  monólito modular.

## Caminhos de falha relevantes

| Falha | Comportamento esperado |
|---|---|
| PostgreSQL indisponível | Readiness falha; requisições de negócio respondem `503`. |
| Redis indisponível (P1) | Fallback para leitura direta no PostgreSQL. |
| RabbitMQ indisponível (P1) | Eventos permanecem na outbox e são publicados quando o broker voltar. |
| Stack de observabilidade desligada | A aplicação continua funcionando; a exportação de telemetria não pode derrubar requisições. |

## Limitações desta visão

- As interações do browser com o SDK do provedor (proteção de cartão e 3DS) e o formato da
  notificação financeira foram conferidos na documentação oficial do PagBank; falta a prova em
  sandbox.
- A página de checkout é a única que carrega script de terceiro (o SDK do provedor). A política
  de conteúdo dedicada e mínima dessa rota (`GOV-20`) está implementada para o Pix e o cartão de
  crédito: libera só o arquivo do SDK, e só quando o provedor em uso precisa dele. As origens de
  conexão e de quadros do desafio 3DS, do débito, serão observadas em sandbox: onde ele é ligado, e
  ele vem desligado, a política só relata o que recusaria
  ([ADR-007](../../adr/ADR-007-payment-integration-strategy.md), seção 11).
- A sessão do BFF fica na memória da instância, com uma única instância no P0 (decidido no
  ADR-004); assim a aplicação não escala horizontalmente sem afinidade.

## ADRs relacionados

- [ADR-001 — Monólito modular](../../adr/ADR-001-modular-monolith.md)
- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-004 — OIDC, BFF e Resource Server](../../adr/ADR-004-oidc-bff-and-resource-server.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
- [ADR-008 — Transactional Outbox e RabbitMQ](../../adr/ADR-008-transactional-outbox-and-rabbitmq.md)
- [ADR-009 — Cache Redis tenant-scoped](../../adr/ADR-009-tenant-scoped-redis-cache.md)
- [ADR-010 — Frontend sem framework](../../adr/ADR-010-framework-free-frontend.md)
- [ADR-011 — Deployment e observabilidade](../../adr/ADR-011-deployment-and-observability.md)
