# Architecture Decision Records

> **Summary (EN):** Index of architectural decisions. All records are currently *Proposed* and
> await approval by the project owner; none is backed by running code yet.

## Como usar

- Um ADR registra **uma** decisão relevante, com contexto, alternativas e consequências.
- Status possíveis: `Proposto` → `Aceito` → (`Substituído por ADR-NNN` | `Depreciado`).
- ADR aceito não é reescrito: uma mudança de decisão gera um novo ADR que o substitui.
- Numeração sequencial de três dígitos; nome do arquivo `ADR-NNN-titulo-em-kebab-case.md`.
- Novo ADR: copiar [`ADR-TEMPLATE.md`](ADR-TEMPLATE.md).
- Um ADR só pode afirmar o que foi verificado. Hipóteses e itens não verificados ficam
  explicitamente marcados.

## Índice

| ADR | Decisão | Status | Prioridade |
|---|---|---|---|
| [ADR-000](ADR-000-version-baseline.md) | Baseline de versões e política de atualização | Proposto | P0 |
| [ADR-001](ADR-001-modular-monolith.md) | Monólito modular em vez de microsserviços | Proposto | P0 |
| [ADR-002](ADR-002-shared-database-row-level-security.md) | PostgreSQL compartilhado com Row-Level Security | Proposto | P0 |
| [ADR-003](ADR-003-spring-jdbc-over-jpa.md) | Spring JDBC (`JdbcClient`) em vez de JPA | Proposto | P0 |
| [ADR-004](ADR-004-oidc-bff-and-resource-server.md) | OAuth2/OIDC com BFF de sessão e Resource Server | Proposto | P0 |
| [ADR-005](ADR-005-contextual-rbac.md) | RBAC contextual por tenant e por recurso | Proposto | P0 |
| [ADR-006](ADR-006-transactions-and-quota-enforcement.md) | Transações, concorrência e quota atômica | Proposto | P0 |
| [ADR-007](ADR-007-payment-integration-strategy.md) | Estratégia de integração de pagamentos | Proposto | P0 |
| [ADR-008](ADR-008-transactional-outbox-and-rabbitmq.md) | Transactional Outbox e RabbitMQ | Proposto | P1 |
| [ADR-009](ADR-009-tenant-scoped-redis-cache.md) | Cache Redis tenant-scoped | Proposto | P1 |
| [ADR-010](ADR-010-framework-free-frontend.md) | Frontend HTML/CSS/JavaScript sem framework | Proposto | P0 |
| [ADR-011](ADR-011-deployment-and-observability.md) | Deployment por profiles e observabilidade | Proposto | P0 |
| [ADR-012](ADR-012-subscription-expiration-and-reversals.md) | Expiração de assinatura, estornos e chargebacks | Proposto | P0 |

## ADRs previstos (ainda não escritos)

Serão criados quando a capacidade correspondente for iniciada, antes de qualquer implementação:
SSO por tenant, ABAC avançado, armazenamento de arquivos em Amazon S3, infraestrutura como código
com Terraform e experimento de Kubernetes (todos P2); política de atomicidade da importação CSV e
segurança de webhooks de saída (P1).
