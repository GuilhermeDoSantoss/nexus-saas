# Suspensão e reativação de organizações (`ORG-04`)

> **English summary.** A registered platform operator suspends or reactivates an organization
> through a runbook, as the database administrator, by calling the versioned procedure
> `public.change_organization_status`: state, history row and audit event in one transaction, or
> nothing. The application gains no privilege and no route. While suspended, every business
> operation of people and integrations answers `403 tenant.suspended`; nothing is deleted, no
> membership is touched, the PRO period keeps running, and the reactivation gives back exactly the
> access each person had.

**Estado:** implementado e testado (decisão `GOV-21`, aprovada pelo responsável em 2026-12-26);
aguarda integração.

## 1. Decisão `GOV-21`

| Ponto | Decisão |
|---|---|
| O que bloqueia | Toda operação de negócio, de pessoas e de integrações (M2M), leitura ou escrita |
| O que continua visível | A organização na lista "minhas organizações" de cada membro, com `status` `SUSPENDED` (`ORG-03`) |
| Quem suspende e reativa | Somente um operador da plataforma cadastrado, por runbook controlado e testado; nenhuma rota HTTP administrativa no P0 |
| Vigência do PRO | Continua correndo pelo calendário durante a suspensão |
| Dados | Nada é apagado; nenhuma membership é removida ou alterada |
| Reativação | Não concede permissão revogada: cada pessoa volta com o acesso que tinha |
| Auditoria | Obrigatória, na mesma transação da mudança |

## 2. Fluxo

```mermaid
sequenceDiagram
    autonumber
    participant O as Operador (psql, administrador)
    participant F as change_organization_status
    participant DB as PostgreSQL
    participant App as Aplicação
    O->>F: operador, organização, alvo, motivo, referência
    F->>DB: operador ativo? (platform_operators)
    F->>DB: SELECT tenants ... FOR UPDATE
    F->>F: transição válida? motivo da direção?
    F->>DB: UPDATE tenants (status, suspended_at, motivo, version + 1)
    F->>DB: INSERT organization_status_changes
    F->>DB: INSERT audit_events (ator = operador, correlation_id = referência)
    F-->>O: organização, status, versão, instante
    Note over F,DB: Uma transação: qualquer falha desfaz tudo
    App->>DB: próxima requisição: lookup da membership devolve SUSPENDED
    App-->>App: 403 tenant.suspended
```

## 3. Modelo de dados (migração `organizations/organization-suspension.sql`)

| Objeto | O que guarda | Privilégios |
|---|---|---|
| `platform_operators` (global) | Identificador e `handle` de cada operador; `ACTIVE` ou `DISABLED` | Nenhum para a runtime; só o administrador |
| `tenants.suspended_at`, `tenants.suspension_reason` | A suspensão atual; uma regra exige os dois juntos com `SUSPENDED` e nenhum com `ACTIVE` | Leitura pela runtime (já tinha `SELECT`); nenhuma escrita |
| `organization_status_changes` | Histórico só de inserção: de, para, motivo, operador, referência, instante | Nenhum para a runtime; RLS forçada com a política canônica |
| `audit_events` | `organization.suspended` e `organization.reactivated`, ator = operador | Inserido pelo procedimento |
| `change_organization_status(...)` | O procedimento atômico | `EXECUTE` revogado de todos; `SECURITY INVOKER` |

**Motivos (conjunto fechado, proposto e implementado nesta entrega):** suspensão
`TERMS_VIOLATION`, `SECURITY_INCIDENT`, `LEGAL_REQUEST`, `CUSTOMER_REQUEST`; reativação
`ISSUE_RESOLVED`, `CUSTOMER_REQUEST`, `SUSPENDED_IN_ERROR`. `UNRECORDED` existe só para uma
organização que já estivesse suspensa antes da migração (upgrade); o procedimento nunca o grava.

## 4. Concorrência e requisições em andamento

- O procedimento trava só a linha de `tenants`, a última da ordem global do ADR-006, e nenhuma outra:
  não pode formar ciclo com o trabalho de negócio.
- A suspensão vale para toda requisição cujo acesso é resolvido depois do commit dela. Uma requisição
  que já tinha passado pela resolução pode terminar; cada instrução dela está limitada a 8 s
  (`R-17`). A alteração das configurações da organização, que trava a mesma linha, é serializada com
  a suspensão.
- Criações de projeto em corrida com a suspensão terminam como criação, limite do plano ou suspensão,
  e o contador de uso continua igual aos projetos ativos (prova abaixo).

## 5. Provas

| Prova | Onde | Resultado |
|---|---|---|
| Procedimento no PostgreSQL real, blocos do runbook executados literalmente | `OrganizationSuspensionIntegrationTest` (8) | `ACTIVE`→`SUSPENDED`→`ACTIVE` com histórico e auditoria; repetição, organização ou operador inexistente, operador desativado, motivo errado e referência inválida não mudam nada; falha na auditoria desfaz tudo; nenhum outro dado muda; runtime sem nenhum poder; outra organização intacta; serialização com quem trava a linha |
| Efeito em HTTP | `OrganizationSuspensionHttpIntegrationTest` (5) | Sessões abertas antes e integração recebem `403 tenant.suspended` em 16 operações; organização listada como `SUSPENDED`; nada gravado; B intacta; convite só aceito depois da reativação; reativação devolve o mesmo acesso e mantém fora a membership revogada; PRO vencido durante a suspensão volta no FREE; corrida de criações com a suspensão mantém a quota consistente |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest` | A organização suspensa da suíte é suspensa pelo procedimento real |
| Recuperação | `recovery-lab.sh`, `verify-restored-database.sh` | Organização suspensa volta suspensa, com motivo, histórico e auditoria; o procedimento funciona no banco restaurado e a runtime não o executa |

## 6. Limites

- Sem notificação aos membros ou ao cliente no P0.
- O motivo é um código fechado; a justificativa por extenso fica no sistema de chamados, ligada pela
  referência.
- O operador é identificado por um registro próprio (`platform_operators`), não por uma identidade
  do Keycloak; autenticação forte do operador é responsabilidade do acesso ao banco.
