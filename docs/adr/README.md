# Architecture Decision Records

> **Summary (EN):** Index of architectural decisions. The status column says which records were
> accepted by the project owner and which are still proposed; the acceptance of the records that
> remain proposed is tracked as `GOV-11`.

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
| [ADR-007](ADR-007-payment-integration-strategy.md) | Estratégia de integração de pagamentos | Proposto, conciliado em 2026-12-29 com `GOV-38` e `GOV-39`; sandbox pendente | P0 |
| [ADR-008](ADR-008-transactional-outbox-and-rabbitmq.md) | Transactional Outbox e RabbitMQ | **Aceito** em 2026-12-27 como direção; implementação só depois do aceite do P0 | P1 |
| [ADR-009](ADR-009-tenant-scoped-redis-cache.md) | Cache Redis tenant-scoped | **Aceito** em 2026-12-27, condicionado a necessidade medida; nunca como autoridade de autorização, quota ou confirmação financeira | P1 |
| [ADR-010](ADR-010-framework-free-frontend.md) | Frontend HTML/CSS/JavaScript sem framework | **Aceito** em 2026-12-27; fundação implementada no `WEB-01` e cliente HTTP no `WEB-02` ([interface web](../architecture/WEB_FRONTEND.md)) | P0 |
| [ADR-011](ADR-011-deployment-and-observability.md) | Deployment por profiles e observabilidade | Proposto | P0 |
| [ADR-012](ADR-012-subscription-expiration-and-reversals.md) | Expiração de assinatura, estornos e chargebacks | Aceito para o P0 (`GOV-14`), com a emenda de `GOV-38` e `GOV-39`; automação de estornos posterior ao P0 | P0 |
| [ADR-013](ADR-013-lookup-function-ownership.md) | Propriedade e privilégios das funções de lookup anteriores ao contexto de tenant | **Aceito** em 2026-12-21 (`GOV-23`). Mecanismo em `main` e validado com fixtures (`ISO-03`); funções em produção desde o `IAM-04`, com o Tenant Resolver sobre elas (`ISO-06`). Emenda do `PAY-06`, em 2026-12-29 (a primeira função que lista linhas de várias organizações), aguarda confirmação | P0 |
| [ADR-014](ADR-014-runtime-access-to-planned-global-tables.md) | Acesso da runtime às tabelas globais planejadas (`provisioning_requests` e `plans`) | **Aceito** em 2026-12-21 (`GOV-24`); as tabelas existem desde o `ORG-02` e o `ENT-01` | P0 |
| [ADR-015](ADR-015-display-name-writer.md) | Escrita restrita do nome de exibição (função `SECURITY DEFINER` de role própria, escopo dedicado no realm) | **Aceito** em 2026-12-23 (`GOV-27`, alternativa W1); implementado no PR que o introduz | P0 |
| [ADR-016](ADR-016-service-principal-links.md) | Vínculo do service principal com uma organização (tabela própria, um vínculo ativo por principal, leitura restrita, administração por runbook) | **Aceito** em 2026-12-23 (`GOV-32`, leitura literal do BP-SEC-06); implementado no PR 56 | P0 |
| [ADR-017](ADR-017-invitation-acceptance.md) | Aceite de convite: entrada no tenant pelo hash do token, prova do destinatário pelo e-mail verificado, autoridade de quem convidou conferida de novo | **Aceito** em 2026-12-23, com a revalidação da autoridade de quem convidou; implementado no PR que o introduz (`ACC-04`), com a emenda da autoridade recuperada (`GOV-33`, alternativa A) | P0 |
| [ADR-018](ADR-018-separate-migration-job.md) | Migrations num job separado: a aplicação não migra nem recebe a credencial de migrations e recusa subir com o schema atrasado | **Aceito** em 2026-12-26 (`GOV-36`); integrado na `main` (PR 87) | P0 |
| [ADR-019](ADR-019-http-rate-limiting.md) | Limitação de taxa na borda HTTP: token bucket por chamador (endereço, pessoa, service principal e fluxos sensíveis), em memória da instância, `429` com `Retry-After` | **Aceito** em 2026-12-26 para uma instância (`SEC-02`); revisão obrigatória antes de escalar horizontalmente | P0 |

## ADRs exigidos pelo Blueprint v3.1

| Tema exigido pelo blueprint | ADR |
|---|---|
| Baseline de versões e matriz de compatibilidade ("publicar matriz de compatibilidade e ADR-000") | [ADR-000](ADR-000-version-baseline.md) |
| Monólito vs. microsserviços | [ADR-001](ADR-001-modular-monolith.md) |
| Shared schema/RLS vs. schema ou banco dedicado | [ADR-002](ADR-002-shared-database-row-level-security.md) |
| Autorização RBAC/contextual | [ADR-005](ADR-005-contextual-rbac.md) |
| Quotas, cache e processamento assíncrono | [ADR-006](ADR-006-transactions-and-quota-enforcement.md) (quotas), [ADR-009](ADR-009-tenant-scoped-redis-cache.md) (cache), [ADR-008](ADR-008-transactional-outbox-and-rabbitmq.md) (assíncrono) |

Os demais ADRs (003, 004, 007 e 010 a 019) registram decisões que o blueprint já fixa ou
detalham pontos que ele deixa em aberto; nenhum troca stack, topologia, persistência, contrato
ou segurança definidos por ele. As divergências `GOV-15` (estado da organização e da assinatura,
[ADR-012](ADR-012-subscription-expiration-and-reversals.md)) e `GOV-16` (escopo dos papéis,
[ADR-005](ADR-005-contextual-rbac.md)) foram **decididas pelo responsável pelo projeto em
2026-12-20** e estão registradas nesses ADRs. Na mesma data foram decididas `GOV-19` (dados do
pagador, [ADR-007](ADR-007-payment-integration-strategy.md), seção 10) e `GOV-20` (política de
conteúdo do checkout, [ADR-010](ADR-010-framework-free-frontend.md) e ADR-007, seção 11). O
status dos ADRs não mudou com essas decisões; o aceite dos que continuam propostos segue em `GOV-11`,
em [`PROJECT_CHECKLIST.md`](../PROJECT_CHECKLIST.md#decisões-abertas). O ADR-013 foi escrito depois
dessa lista e tem decisão própria, `GOV-23`: ele corrige o padrão de função de lookup que o
ADR-002 e a guideline de banco descreviam, com provas reproduzíveis em PostgreSQL real.

## ADRs previstos (ainda não escritos)

Serão criados quando a capacidade correspondente for iniciada, antes de qualquer implementação:
SSO por tenant, ABAC avançado, armazenamento de arquivos em Amazon S3, infraestrutura como código
com Terraform e experimento de Kubernetes (todos P2); política de atomicidade da importação CSV e
segurança de webhooks de saída (P1).
