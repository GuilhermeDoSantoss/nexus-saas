# Nexus SaaS

Plataforma B2B multi-tenant para pequenas equipes organizarem empresas, equipes, projetos e
tarefas, com isolamento de dados entre organizações, controle de acesso por papel, auditoria e
contratação de planos.

> **English summary:** Nexus SaaS is a B2B multi-tenant platform for managing organizations,
> teams, projects and tasks. It is designed as a modular monolith (Java 21, Spring Boot,
> PostgreSQL with Row-Level Security, Keycloak, a framework-free HTML/CSS/JavaScript frontend)
> with plan subscriptions paid through a payment provider sandbox. **The repository currently
> contains governance, product discovery and architecture documentation only — no application
> code yet.**

## Estado atual

| Item | Situação |
|---|---|
| Código de aplicação | Não iniciado |
| Build, testes e pipelines | Não existem |
| Governança, produto e arquitetura | Documentados, aguardando revisão |
| Decisões arquiteturais | Propostas ([`docs/adr/`](docs/adr/README.md)), nenhuma aceita |
| Ambiente de produção | Não existe; projeto de laboratório |

O estado detalhado, as decisões abertas e as pendências estão em
[`docs/PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md).

## Por onde começar

| Quero entender | Leia |
|---|---|
| O produto e para quem ele é | [`docs/product/PRODUCT_VISION.md`](docs/product/PRODUCT_VISION.md), [`docs/product/PRD.md`](docs/product/PRD.md) |
| Como dois clientes fictícios seriam atendidos | [`docs/fde/README.md`](docs/fde/README.md) |
| A arquitetura | [`docs/architecture/ARCHITECTURE.md`](docs/architecture/ARCHITECTURE.md), [`docs/architecture/C4/`](docs/architecture/C4/README.md) |
| As decisões e seus trade-offs | [`docs/adr/README.md`](docs/adr/README.md) |
| Versões e compatibilidade | [`docs/architecture/STACK.md`](docs/architecture/STACK.md) |
| Como o isolamento entre empresas funciona | [ADR-002](docs/adr/ADR-002-shared-database-row-level-security.md), [fluxo de isolamento](docs/architecture/sequence/tenant-isolation-flow.md) |
| Segurança | [`docs/security/SECURITY_STRATEGY.md`](docs/security/SECURITY_STRATEGY.md), [modelo de ameaças](docs/security/threat-model/README.md) |
| Como a qualidade será comprovada | [`docs/testing/TEST_STRATEGY.md`](docs/testing/TEST_STRATEGY.md) |
| A ordem de construção | [`docs/DELIVERY_PLAN.md`](docs/DELIVERY_PLAN.md) |
| As regras de engenharia do projeto | [`CLAUDE.md`](CLAUDE.md), [`.junie/`](.junie/) |

## Avisos

- As empresas citadas na documentação (Agência Lume Digital e Vértice Serviços Empresariais) são
  **fictícias** e todos os dados são sintéticos.
- Metas de performance, métricas de produto e projeções financeiras presentes na documentação são
  **hipóteses**, não resultados.
- Nenhuma cobrança real é realizada; a integração de pagamentos prevista usa exclusivamente
  ambiente de sandbox.

Este README será substituído por uma versão completa (demonstração, quickstart, evidências) quando
houver produto executável.
