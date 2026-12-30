# Modelo de dados

> **Summary (EN):** Data views of Nexus SaaS — the conceptual model (entities, aggregates and
> cardinalities), the relational model with its tenant-isolation rules, and the state machines of
> the stateful aggregates. The P0 tables exist; the Liquibase changesets are the source of truth.

Status: implementado para os módulos P0 — conciliado com o Blueprint v3.1 em 2026-12-20. As tabelas de
`integrations` (P1) ainda não existem.

| Arquivo | Conteúdo |
|---|---|
| [conceptual-model.md](conceptual-model.md) | Entidades, relacionamentos, cardinalidades e fronteiras de aggregates por módulo |
| [relational-model.md](relational-model.md) | Tabelas, RLS, foreign keys compostas, constraints e índices |
| [state-machines.md](state-machines.md) | Máquinas de estado de Task, Payment, Organization, Invitation e Membership |

## Princípios

1. **Tenant = organização.** `tenants.id` é o tenant ID (UUID v4). Toda tabela tenant-scoped
   carrega `tenant_id`. "Organização" é o termo de produto e da API (`/organizations`); "tenant"
   é o termo de dados e de isolamento.
2. **Isolamento no banco.** Tabelas tenant-scoped têm `ENABLE` e `FORCE ROW LEVEL SECURITY`,
   com policies `USING` e `WITH CHECK`.
3. **Integridade entre tabelas inclui o tenant.** Foreign keys compostas impedem que uma linha
   de um tenant referencie uma linha de outro.
4. **Cada tabela tem um módulo dono.** Nenhum módulo executa SQL sobre tabelas de outro módulo.
5. **Invariantes no banco sempre que possível.** Unicidade, valores permitidos e limites são
   constraints; o código não é a única barreira.

## Fonte de verdade

As migrations (`backend/src/main/resources/db/changelog/`) são a fonte de verdade, e estes diagramas
devem ser atualizados na mesma entrega que as altera. Divergência entre diagrama e migration é defeito de
documentação.

## Documentos relacionados

- [`ARCHITECTURE.md`](../ARCHITECTURE.md) — módulos e tabelas por módulo
- [Fluxo de isolamento de tenant](../sequence/tenant-isolation-flow.md)
- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-003 — Spring JDBC em vez de JPA](../../adr/ADR-003-spring-jdbc-over-jpa.md)
