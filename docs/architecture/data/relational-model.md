# Modelo relacional

> **Summary (EN):** PostgreSQL 17 schema of the P0 modules, as created by the Liquibase
> changesets, which are the source of truth. Every tenant-scoped table carries `tenant_id`, has
> `ENABLE` + `FORCE ROW LEVEL SECURITY` with `USING` and `WITH CHECK` policies, and references
> other tenant-scoped tables through composite foreign keys that include `tenant_id`. Four tables
> are global (`identities`, `plans`, `provisioning_requests`, `platform_operators`) and are
> protected by minimal grants and narrow access paths.

Status: **implementado** — conciliado com o modelo de dados do Blueprint v3.1 em 2026-12-20. Todas as
tabelas abaixo existem, cada uma criada pela entrega citada na seção 3. A fonte de verdade são os
changesets em `backend/src/main/resources/db/changelog/`; se este documento divergir deles, o defeito
é do documento. A visão 17 dos [diagramas](../diagrams/README.md) desenha uma seleção destas tabelas.

O blueprint fixa: `tenants` e `identities` com UUID v4, slug único, ciclo `ACTIVE`/`SUSPENDED` e
`UNIQUE (issuer, subject)`; `memberships` com `PK (tenant_id, identity_id)`; convite com hash do
token, expiração e consumo único; `projects` e `tasks` com `PK (tenant_id, id)`, FK composta
para o pai e para o responsável e `version` para ETag; `plans`/`subscriptions`/`usage` com
FREE 5 e PRO 50, lock de linha na quota e assinatura `ACTIVE`/`SUSPENDED`; auditoria com
`tenant_id`, ator, ação, recurso, instante e `correlation_id`. As demais tabelas e colunas
(como `provisioning_requests`, `project_members`, `payments`, `payment_notifications`,
`service_principal_links` e o sufixo `_events`) são
**detalhamento acrescentado pelo projeto** para cumprir requisitos do próprio blueprint (idempotência, projetos
atribuídos, checkout, deduplicação).

## 1. Diagrama

```mermaid
erDiagram
    identities {
        uuid id PK
        text issuer "UK com subject"
        text subject "UK com issuer"
        text display_name "nullable"
        timestamptz created_at
    }
    tenants {
        uuid id PK "tenant id, UUID v4"
        text slug UK
        text name
        text status "ACTIVE ou SUSPENDED"
        timestamptz suspended_at "só na suspensa"
        text suspension_reason "só na suspensa"
        timestamptz created_at
        bigint version
    }
    platform_operators {
        uuid id PK
        text handle UK
        text status "ACTIVE ou DISABLED"
        text db_login UK "nullable"
        timestamptz created_at
    }
    organization_status_changes {
        uuid tenant_id PK, FK
        uuid id PK
        text from_status
        text to_status
        text reason
        uuid operator_id FK
        text reference "número da solicitação"
        timestamptz changed_at
    }
    provisioning_requests {
        uuid identity_id PK, FK
        text operation PK
        text idempotency_key PK
        text payload_hash
        uuid organization_id FK
        timestamptz created_at
    }
    memberships {
        uuid tenant_id PK, FK
        uuid identity_id PK, FK
        text role
        text status "ACTIVE ou REVOKED"
        timestamptz created_at
        timestamptz revoked_at
    }
    invitations {
        uuid tenant_id PK, FK
        uuid id PK
        text email
        text role
        bytea token_hash UK "SHA-256, 32 bytes"
        text status "PENDING, ACCEPTED, REVOKED, EXPIRED"
        timestamptz expires_at
        uuid invited_by FK "identity com membership"
        uuid accepted_by FK "identity"
        timestamptz created_at
    }
    service_principal_links {
        uuid tenant_id PK, FK
        text issuer PK
        text subject PK
        text status "ACTIVE ou REVOKED"
        timestamptz created_at
        timestamptz revoked_at
    }
    plans {
        text code PK "FREE ou PRO"
        int active_project_limit
        boolean requires_payment
        bigint price_cents "nulo sem pagamento"
        text currency "BRL, nulo sem pagamento"
        int period_days "nulo sem pagamento"
    }
    subscriptions {
        uuid tenant_id PK, FK
        uuid id PK
        text plan_code FK
        text status "ACTIVE ou SUSPENDED"
        timestamptz starts_at
        timestamptz ends_at
        uuid payment_id FK "nullable"
        timestamptz expiration_recorded_at "nullable"
    }
    usage {
        uuid tenant_id PK, FK
        int active_projects
        timestamptz updated_at
    }
    projects {
        uuid tenant_id PK, FK
        uuid id PK
        text name
        text description
        text status "ACTIVE ou ARCHIVED"
        uuid created_by FK "identity com membership"
        timestamptz created_at
        timestamptz updated_at
        timestamptz archived_at
        bigint version
    }
    project_members {
        uuid tenant_id PK, FK
        uuid project_id PK, FK
        uuid identity_id PK, FK
        timestamptz assigned_at
    }
    tasks {
        uuid tenant_id PK, FK
        uuid id PK
        uuid project_id FK
        text title
        text description
        text status
        uuid assignee_identity_id FK "nullable"
        date due_date "nullable"
        uuid created_by FK
        timestamptz created_at
        timestamptz updated_at
        bigint version
    }
    payments {
        uuid tenant_id PK, FK
        uuid id PK
        uuid requested_by FK "identity com membership OWNER"
        text plan_code FK
        int period_days
        bigint amount_cents
        text currency
        text method "PIX, DEBIT_CARD, CREDIT_CARD"
        text status
        text provider
        text provider_reference
        text idempotency_key "UK com tenant_id"
        text payload_hash
        text pix_code "só no Pix em aberto"
        timestamptz expires_at "só no Pix"
        timestamptz confirmed_at
        timestamptz created_at
        timestamptz updated_at
        bigint version
    }
    payment_status_changes {
        uuid tenant_id PK, FK
        uuid payment_id PK, FK
        bigint version PK
        text from_status "nulo na criação"
        text to_status
        timestamptz changed_at
    }
    payment_divergences {
        uuid tenant_id PK, FK
        uuid id PK
        uuid payment_id FK
        text provider_reference
        bigint amount_cents
        text currency
        text reason
        timestamptz detected_at
    }
    payment_checks {
        uuid tenant_id PK, FK
        uuid payment_id PK, FK
        timestamptz checked_at "nulo até a primeira consulta"
        timestamptz next_check_at "nulo quando não há o que descobrir"
        text located_charge "informada por um operador"
        timestamptz located_at "nulo sem located_charge"
    }
    payment_treatments {
        uuid tenant_id PK, FK
        uuid id PK
        uuid payment_id FK
        text kind
        uuid divergence_id FK "só quando trata uma divergência"
        text outcome "só quando trata uma divergência"
        uuid contradiction_id FK "só quando encerra uma contradição"
        text provider_reference "só quando informa a cobrança"
        uuid operator_id FK
        text reference "número da solicitação"
        timestamptz treated_at
    }
    payment_notifications {
        uuid tenant_id PK, FK
        uuid payment_id PK, FK
        text provider_reference PK "a cobrança anunciada"
        timestamptz received_at "a última vez"
        timestamptz answered_at "nulo enquanto falta perguntar"
    }
    payment_contradictions {
        uuid tenant_id PK, FK
        uuid id PK
        uuid payment_id FK
        text answer "o que o provedor passou a mostrar"
        timestamptz detected_at
    }
    audit_events {
        uuid tenant_id PK, FK
        uuid id PK
        text actor_kind
        uuid actor_identity_id "nulo só quando a plataforma age"
        text action
        text resource_type
        text resource_id
        timestamptz occurred_at
        text correlation_id
        text previous_role
        text new_role
    }

    identities ||--o{ memberships : "participa"
    identities ||--o{ provisioning_requests : "solicita"
    tenants ||--o| provisioning_requests : "resulta em"
    tenants ||--o{ organization_status_changes : "muda de estado"
    platform_operators ||--o{ organization_status_changes : "registra"
    platform_operators ||--o{ payment_treatments : "trata"
    tenants ||--o{ service_principal_links : "autoriza"
    tenants ||--|{ memberships : "possui"
    tenants ||--o{ invitations : "emite"
    memberships ||--o{ invitations : "convida"
    identities |o--o{ invitations : "aceita"
    tenants ||--|{ subscriptions : "contrata"
    plans ||--o{ subscriptions : "define"
    tenants ||--|| usage : "consome"
    tenants ||--o{ projects : "possui"
    memberships ||--o{ projects : "cria"
    projects ||--o{ project_members : "atribui"
    memberships ||--o{ project_members : "participa"
    projects ||--o{ tasks : "contem"
    project_members |o--o{ tasks : "responsavel"
    memberships ||--o{ tasks : "cria"
    tenants ||--o{ payments : "paga"
    memberships ||--o{ payments : "solicita"
    plans ||--o{ payments : "contratado"
    payments |o--o| subscriptions : "ativa"
    payments ||--|{ payment_status_changes : "muda de estado"
    payments ||--o{ payment_divergences : "diverge"
    payments ||--|| payment_checks : "é consultado"
    payments ||--o{ payment_treatments : "é tratado"
    payment_divergences |o--o| payment_treatments : "é resolvida por"
    payments ||--o{ payment_notifications : "é anunciado"
    payments ||--o{ payment_contradictions : "é contradito"
    payment_contradictions |o--o| payment_treatments : "é encerrada por"
    tenants ||--o{ audit_events : "registra"
```

## 2. Regras gerais de isolamento

Forma das policies em **todas** as tabelas tenant-scoped (a coluna é `id` em `tenants` e
`tenant_id` nas demais):

```sql
ALTER TABLE projects ENABLE ROW LEVEL SECURITY;
ALTER TABLE projects FORCE ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON projects
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);
```

| Situação | Resultado |
|---|---|
| Contexto ausente (`NULL` ou string vazia após o fim de uma transação anterior) | `NULLIF` devolve `NULL`; a comparação não é verdadeira; nenhuma linha é visível e nenhum `INSERT`/`UPDATE` passa no `WITH CHECK` |
| Contexto malformado (não é UUID) | Erro de cast; o comando falha e a transação é abortada |
| Contexto de outro tenant | Somente as linhas daquele tenant; `WITH CHECK` rejeita escrita com `tenant_id` diferente |

Roles (detalhes no ADR-002):

- **Role de migrations:** dona das tabelas; usada apenas pelo Liquibase.
- **Role de runtime:** sem `BYPASSRLS`, sem `SUPERUSER`, sem propriedade de tabelas; recebe
  somente os `GRANT`s necessários por tabela.
- **Role de lookup restrito:** `NOLOGIN`, sem `BYPASSRLS`; dona de funções `SECURITY DEFINER`
  de escopo mínimo para as leituras que não podem depender do contexto de tenant (por exemplo,
  memberships de uma identidade, convite por hash do token, pagamento pela cobrança anunciada). A
  role de runtime recebe apenas `EXECUTE` nessas funções, cuja lista fechada é conferida por teste
  ([ADR-013](../../adr/ADR-013-lookup-function-ownership.md)).

## 3. Detalhamento por relação

### 3.1 Tabelas globais (sem `tenant_id`)

| Tabela | Módulo | Por que é global | Constraints | Proteção |
|---|---|---|---|---|
| `identities` | `organizations` | Uma pessoa pode participar de várias organizações | PK `id` (UUID v4, `CHECK`); `UNIQUE (issuer, subject)`; `CHECK` de formato de emissor e sujeito | **Implementada** ([identidade global](../GLOBAL_IDENTITY.md)). Sem e-mail. `display_name` opcional (`GOV-27`, [ADR-015](../../adr/ADR-015-display-name-writer.md)), gravado só por `identity_profile.record_display_name` e lido por `lookup.display_names`. Runtime só com `INSERT (id, issuer, subject)`, sem leitura; resolve o identificador por `lookup.identity_of_principal`. Sem `UPDATE`/`DELETE` |
| `plans` | `entitlements` | Catálogo único controlado pelo backend | PK `code`; `CHECK (code IN ('FREE','PRO'))`; `CHECK (active_project_limit > 0)`; desde o `PAY-01`, `price_cents`, `currency` e `period_days`: positivos, `BRL`, e todos preenchidos se e somente se `requires_payment` (`plans_paid_terms_complete`) | Runtime com `SELECT` das colunas do catálogo apenas, exceção nominal à regra das tabelas globais ([ADR-014](../../adr/ADR-014-runtime-access-to-planned-global-tables.md)); alterações somente por migration |
| `provisioning_requests` | `organizations` | A chave de idempotência existe antes de existir o tenant | PK `(identity_id, operation, idempotency_key)`; FK `identity_id → identities(id)`; FK `organization_id → tenants(id)` **adiada para o commit** (o registro é a primeira escrita da transação); único em `organization_id`; `CHECK` de operação, formato da chave e hash | Runtime só com `INSERT`, com `organization_id` igual ao tenant da transação; sem `SELECT`, `UPDATE` ou `DELETE`; o resultado anterior da própria identidade é lido por `lookup.provisioning_result` ([ADR-014](../../adr/ADR-014-runtime-access-to-planned-global-tables.md)). Coluna `organization_id` em vez de `tenant_id`: é referência, não chave de isolamento (`ORG-02`) |
| `platform_operators` | `organizations` | O operador da plataforma não pertence a nenhuma organização | PK `id` (UUID v4, `CHECK`); `UNIQUE (handle)`; `UNIQUE (db_login)`; `CHECK` de formato dos dois e de `status` (`ACTIVE`, `DISABLED`) | **Implementada** (`ORG-04`, `GOV-35`). Runtime sem nenhum privilégio; escrita só pelo administrador do banco, por runbook; lida pelas funções de operação ([suspensão](../ORGANIZATION_SUSPENSION.md)) |

### 3.2 Tabelas tenant-scoped

Todas com `ENABLE` + `FORCE ROW LEVEL SECURITY` e policy `USING` + `WITH CHECK` na forma da
seção 2. A ligação com `tenants(id)` é uma FK direta ou, em `project_members`, `tasks` e nas tabelas
de pagamento, passa pela FK composta para a linha pai, que carrega o mesmo `tenant_id`. A tabela
`tenants` guarda a organização: "organização" é o termo de produto e da API; "tenant" é o termo de
dados.

| Tabela | Módulo | Chave primária | Foreign keys compostas | Unicidade e checks |
|---|---|---|---|---|
| `tenants` | `organizations` | `id` | — | **Implementada** (`ORG-01`). `UNIQUE (slug)` global; `CHECK` de UUID v4, formato do slug (3 a 63), nome (NFC, 1 a 150, sem controle nem direção de texto), `status IN ('ACTIVE','SUSPENDED')` e `version >= 0`; `suspended_at` e `suspension_reason` presentes se e só se suspensa, com o motivo num conjunto fechado (`ORG-04`). Policy usa `id`; runtime com `SELECT`, `INSERT (id, slug, name)` e `UPDATE (name, version)` (`ORG-03`, versão comparada e avançada no mesmo `UPDATE`); lookup lê `(id, status, name, slug)` ([organização](../ORGANIZATION.md), [espaço de trabalho](../ORGANIZATION_WORKSPACE.md)) |
| `memberships` | `organizations` | `(tenant_id, identity_id)` | `tenant_id → tenants(id)`; `identity_id → identities(id)` | **Implementada** (`ORG-06`, PR 34). `CHECK` de `role` (`OWNER`, `ADMIN`, `MANAGER`, `MEMBER`, `VIEWER`) e `status` (`ACTIVE`, `REVOKED`); `revoked_at` presente se e só se revogada, e não anterior a `created_at`; índice `(identity_id)` para o lookup. Runtime com `SELECT`, `INSERT (tenant_id, identity_id, role)` e `UPDATE (role, status)` (`ACC-02`); `revoked_at` carimbado pela trigger `memberships_stamp_revocation`; sem `DELETE` ([memberships](../MEMBERSHIPS.md), [administração de membros](../MEMBER_ADMINISTRATION.md)) |
| `invitations` | `organizations` | `(tenant_id, id)` | `tenant_id → tenants(id)`; `(tenant_id, invited_by) → memberships(tenant_id, identity_id)`; `accepted_by → identities(id)` | **Implementada** (`ACC-03`, `ACC-04`). `UNIQUE (token_hash)`, SHA-256 do token; `CHECK` de UUID v4, e-mail (já em minúsculas), papel, `status` e validade de exatamente 7 dias (`GOV-28`); `accepted_by` presente se e só se `ACCEPTED`; índice único parcial `invitations_one_pending_per_email (tenant_id, email) WHERE status = 'PENDING'`. Runtime: `SELECT` de tudo menos `token_hash`, `INSERT` sem estado, `UPDATE` só de `status` e `accepted_by`. Trigger `invitations_guard_transition`: só um convite pendente muda, e só para um estado final ([convites](../INVITATIONS.md)) |
| `service_principal_links` | `organizations` | `(tenant_id, issuer, subject)` | `tenant_id → tenants(id)` | **Implementada** (`IAM-05`, [ADR-016](../../adr/ADR-016-service-principal-links.md)). Um vínculo ativo por principal (`service_principal_links_one_active`, único parcial em `(issuer, subject) WHERE status = 'ACTIVE'`); `revoked_at` presente se e só se revogado. Runtime sem privilégio na tabela: lê por `lookup.service_principal_link`; escrita só pelo operador, por runbook |
| `organization_status_changes` | `organizations` | `(tenant_id, id)` | `tenant_id → tenants(id)`; `operator_id → platform_operators(id)` | **Implementada** (`ORG-04`). Histórico append-only de suspensões e reativações; `CHECK` da transição e do motivo de cada sentido; runtime sem privilégio ([suspensão](../ORGANIZATION_SUSPENSION.md)) |
| `subscriptions` | `entitlements` | `(tenant_id, id)` | `plan_code → plans(code)`; `(tenant_id, payment_id) → payments(tenant_id, id)` | **Implementada** (`ENT-01`, `PAY-04`, `PAY-06`). `CHECK (status IN ('ACTIVE','SUSPENDED'))`; um FREE por organização, sem fim (índice único parcial `(tenant_id) WHERE plan_code = 'FREE'`; ver ponto 7); todo período que não é FREE tem pagamento e fim; índice único parcial `(tenant_id, payment_id) WHERE payment_id IS NOT NULL`; `CHECK (ends_at IS NULL OR ends_at > starts_at)`; `expiration_recorded_at`, a hora em que o fim do período entrou na auditoria, nunca antes do fim (`CHECK`) e sem efeito sobre o plano |
| `usage` | `entitlements` | `tenant_id` | — | `CHECK (active_projects >= 0)` |
| `projects` | `projects` | `(tenant_id, id)` | `tenant_id → tenants(id)`; `(tenant_id, created_by) → memberships(tenant_id, identity_id)` | **Implementada** (`PRJ-01`). `CHECK` de UUID v4, nome (NFC, 1 a 150, sem controle nem direção de texto), descrição (NFC, 1 a 2000, só quebra de linha como controle), `status IN ('ACTIVE','ARCHIVED')`, `archived_at` coerente com o status, `version >= 0`, `updated_at >= created_at`. Índice `projects_listing (tenant_id, created_at desc, id desc)` para a lista (`PRJ-02`, medido). Runtime: `INSERT` sem status, versão nem datas; `SELECT` das colunas da representação e do criador; `UPDATE` só de `name`, `description` e `status`. O trigger `projects_stamp_revision` grava versão + 1 e `updated_at` em toda alteração; `projects_stamp_archive` grava `archived_at` ao arquivar e recusa voltar de `ARCHIVED` (`PRJ-04`) ([criação](../PROJECTS.md), [consulta e alteração](../PROJECT_ACCESS.md), [arquivamento](../PROJECT_ARCHIVING.md)) |
| `project_members` | `projects` | `(tenant_id, project_id, identity_id)` | `(tenant_id, project_id) → projects(tenant_id, id)`; `(tenant_id, identity_id) → memberships(tenant_id, identity_id)` | **Implementada** (`PRJ-01` e `PRJ-05`). A própria PK impede atribuição duplicada. Runtime: `INSERT`, `SELECT` (escopo da lista, fato de atribuição e lista de participantes com `assigned_at`) e `DELETE` (remoção de uma atribuição e de todas as de quem sai da organização); sem `UPDATE`. Índice `project_members_by_identity (tenant_id, identity_id)` para a saída ([participantes](../PROJECT_PARTICIPANTS.md)) |
| `tasks` | `projects` | `(tenant_id, id)` | `(tenant_id, project_id) → projects(tenant_id, id)`; `(tenant_id, created_by) → memberships(tenant_id, identity_id)`; `(tenant_id, project_id, assignee_identity_id) → project_members(tenant_id, project_id, identity_id)`, `NO ACTION` | **Implementada** (`TSK-01`). `CHECK` de UUID v4, título (regra do nome de projeto), descrição (regra da descrição de projeto), `status` nos cinco estados do `GOV-05`, `version >= 0`, `updated_at >= created_at`; `due_date` opcional (`GOV-13`). Runtime: `INSERT` sem status, versão nem datas; `UPDATE` só de título, descrição, status, responsável e prazo; sem `DELETE`. Trigger `tasks_stamp_revision`. Índices `tasks_listing` e `tasks_by_assignee` (parcial) ([tarefas](../TASKS.md)) |
| `payments` | `payments` | `(tenant_id, id)` | `(tenant_id, requested_by) → memberships(tenant_id, identity_id)`; `plan_code → plans(code)` | **Implementada** (`PAY-02`). Únicos `(tenant_id, idempotency_key)`, `(tenant_id)` parcial sobre os três estados em aberto e `(provider, provider_reference)` parcial; `CHECK` de cada invariante do domínio. Runtime: `SELECT`; `INSERT` sem estado, referência, versão nem datas; `UPDATE` só de estado, referência, Copia e Cola, prazo e confirmação; sem `DELETE`. Índice `payments_history (tenant_id, created_at desc, id desc)` para o histórico (`PAY-10`, medido). Trigger `payments_guard_change`: desfecho e referência definitivos, só transições que existem, versão e data do banco ([pagamentos](../PAYMENTS.md)) |
| `payment_status_changes` | `payments` | `(tenant_id, payment_id, version)` | `(tenant_id, payment_id) → payments(tenant_id, id)` | **Implementada** (`PAY-02`). Append-only, escrita só pelo trigger de `payments`; runtime sem leitura |
| `payment_divergences` | `payments` | `(tenant_id, id)` | `(tenant_id, payment_id) → payments(tenant_id, id)` | **Implementada** (`PAY-02`). Append-only; única por pagamento, referência, valor e moeda; `CHECK` do motivo; runtime com `INSERT` e `SELECT` do que o Proprietário vê, sem a referência da cobrança (`PAY-10`) |
| `payment_checks` | `payments` | `(tenant_id, payment_id)` | `(tenant_id, payment_id) → payments(tenant_id, id)` | **Implementada** (`PAY-06`). Fila da reconciliação: quando perguntar de novo ao provedor. A linha nasce por trigger de `payments`; índice parcial `payment_checks_due (next_check_at)`; runtime sem `DELETE` e sem escolher a primeira hora. `located_charge` e `located_at`: a cobrança que um operador informou, que a runtime lê e não escreve |
| `payment_treatments` | `payments` | `(tenant_id, id)` | `(tenant_id, payment_id) → payments(tenant_id, id)`; `(tenant_id, payment_id, divergence_id) → payment_divergences(tenant_id, payment_id, id)`; `(tenant_id, payment_id, contradiction_id) → payment_contradictions(tenant_id, payment_id, id)`; `operator_id → platform_operators(id)` | **Implementada** (`PAY-06`). O que uma pessoa registrou sobre um pagamento. Append-only; uma divergência é tratada uma vez, uma contradição é desmentida uma vez, e um pagamento é devolvido, contestado ou fechado como não cobrado uma vez cada (índices únicos parciais); `CHECK` do que cada tipo diz; sem texto livre; runtime só com `SELECT` do que o Proprietário vê, sem o operador nem o chamado (`PAY-10`) |
| `payment_notifications` | `payments` | `(tenant_id, payment_id, provider_reference)` | `(tenant_id, payment_id) → payments(tenant_id, id)` | **Implementada** (`PAY-05`). As cobranças que o provedor anunciou e a última resposta dele sobre cada uma. Substitui a `payment_events` planejada, que dependia de um identificador de evento que a mensagem oficial não traz. Runtime: `SELECT`; `INSERT` sem escolher a hora; `UPDATE` só das duas horas; sem `DELETE` ([pagamentos](../PAYMENTS.md), seção 5.6) |
| `payment_contradictions` | `payments` | `(tenant_id, id)` | `(tenant_id, payment_id) → payments(tenant_id, id)` | **Implementada** (`PAY-06`, 2026-12-31). As vezes em que o provedor passou a mostrar recusado ou cancelado (`CHECK` de `answer`) um pagamento confirmado aqui. Append-only; no máximo uma à espera por pagamento, garantida pelo lock do pagamento e não por uma constraint; fica encerrada pelo tratamento `STILL_PAID`, pela devolução, pela contestação ou, num pagamento em duplicidade, pelo tratamento da divergência dele. Runtime: `INSERT` sem escolher a hora; `SELECT` só dos três identificadores ([pagamentos](../PAYMENTS.md), seção 5.7) |
| `audit_events` | `audit` | `(tenant_id, id)` | `tenant_id → tenants(id)`; ator referenciado por valor, para a trilha sobreviver a mudanças de membership | Append-only: runtime com `INSERT` das colunas gravadas e `SELECT` só das exibidas pela consulta, nunca de `correlation_id` (`AUD-03`); sem `UPDATE`/`DELETE`/`TRUNCATE`; trigger de rejeição até para o dono; `CHECK` de formato em `action`, `resource_type`, `resource_id` e `correlation_id`; sem `metadata` livre (`AUD-01`). Troca de papel com `previous_role` e `new_role` tipados, ambos ou nenhum (`ACC-02`). `actor_identity_id` nulo só quando `actor_kind` é `SYSTEM`, que um trigger grava; a runtime não escreve `actor_kind` (`PAY-04`) |

Por que as foreign keys são compostas: com `(tenant_id, project_id) → projects(tenant_id, id)`
o próprio banco rejeita uma tarefa do tenant A apontando para um projeto do tenant B, mesmo que
o código da aplicação esteja errado. Verificações de FK não passam pelo RLS, por isso a
presença de `tenant_id` na chave é o que impede a referência cruzada.

### 3.3 Índices

| Índice | Justificativa |
|---|---|
| `memberships_identity_id_idx`: `memberships (identity_id)` | Lookup restrito das organizações de uma identidade (bootstrap do contexto de tenant) |
| `invitations_listing`: `invitations (tenant_id, created_at, id)` | Listagem paginada de convites |
| `organization_status_changes_tenant_changed_idx`: `organization_status_changes (tenant_id, changed_at, id)` | Histórico de suspensões e reativações de uma organização |
| `projects_listing`: `projects (tenant_id, created_at desc, id desc)` | Paginação por cursor com ordenação determinística |
| `project_members_by_identity`: `project_members (tenant_id, identity_id)` | Atribuições de quem sai da organização |
| `tasks_listing`: `tasks (tenant_id, project_id, created_at desc, id desc)` | Listagem paginada de tarefas de um projeto |
| `tasks_by_assignee`: `tasks (tenant_id, assignee_identity_id, project_id) WHERE assignee_identity_id IS NOT NULL` | Tarefas sob responsabilidade de um membro; desatribuição e verificação da FK ao remover uma participação |
| `subscriptions_plan_code_idx`: `subscriptions (plan_code)` | Verificação da FK para `plans` |
| `subscriptions_expiration_to_record`: `subscriptions (ends_at)`, parcial | Períodos PRO acabados cujo fim ainda não está na auditoria (`PAY-06`) |
| `payments_history`: `payments (tenant_id, created_at desc, id desc)` | Histórico de pagamentos paginado (`PAY-10`) |
| `payments_identifier_once`: `payments (id)`, único | Achar o pagamento de uma notificação pelo nosso identificador, sem conhecer a organização (`PAY-05`, medido) |
| `payment_checks_due`: `payment_checks (next_check_at)`, parcial | Próximas consultas da reconciliação (`PAY-06`) |
| `audit_events (tenant_id, occurred_at, id)` | Consulta paginada da auditoria, mais recentes primeiro, e filtro por período |
| `audit_events (tenant_id, resource_type, resource_id, occurred_at, id)` | Histórico de um recurso (`AUD-03`); medido: 546 → 5 buffers em 20 mil eventos |
| `audit_events (tenant_id, action, occurred_at, id)` | Filtro por ação (`AUD-03`); medido: pior caso 546 → 3 buffers |

Índices implícitos de PK e `UNIQUE` não foram repetidos, nem os únicos parciais, que estão na seção
3.2 com a regra que garantem. Cada índice deve ser confirmado com
`EXPLAIN ANALYZE` sobre dados representativos antes de ser mantido; índice sem uso comprovado
é removido.

Três índices propostos no início não foram criados: `memberships (tenant_id, role) WHERE status =
'ACTIVE'`, `invitations (tenant_id, status, created_at, id)` e `projects (tenant_id, status,
created_at, id)`. `tasks (tenant_id, status)`, proposto para os indicadores do
dashboard, foi medido no `WEB-05` e **não foi criado**: os índices existentes bastam
([resumo da organização](../ORGANIZATION_SUMMARY.md), seção 6).

## Regras e invariantes representadas

| Invariante | Mecanismo no banco |
|---|---|
| Nenhum acesso cruzado entre tenants | RLS `ENABLE` + `FORCE`, `USING` + `WITH CHECK`, role runtime sem `BYPASSRLS` |
| Nenhuma referência cruzada entre tenants | Foreign keys compostas com `tenant_id` |
| Uma membership por identidade em cada organização | `PRIMARY KEY (tenant_id, identity_id)` |
| Um convite de uso único | `UNIQUE (token_hash)` + transição de estado sob lock de linha |
| Um período FREE permanente por organização | Índice único parcial em `subscriptions` |
| Nenhum PRO começa enquanto outro está em vigor | Lock do plano (`usage`) e a verificação de `ActivateSubscriptionUseCase` sob ele; não há constraint de sobreposição |
| Um pagamento ativa o PRO uma única vez | Índice único parcial `(tenant_id, payment_id)` em `subscriptions`; `CHECK` que exige pagamento e fim em todo período que não é FREE (`PAY-04`, implementado) |
| O fim de um período entra na auditoria uma vez, e só depois de acontecer | `UPDATE` que só encontra períodos já acabados pelo relógio do banco e com `expiration_recorded_at` vazia, na transação do evento. O `CHECK` recusa uma marca anterior a `ends_at`, sem conferir o relógio |
| Uma cobrança sem desfecho por organização | Índice único parcial `payments_one_open_per_organization` |
| Toda cobrança é consultada até ter desfecho, e duas instâncias nunca pegam a mesma consulta | Trigger `payments_schedule_first_check`; lock da linha de `payment_checks` com `SKIP LOCKED` |
| Toda divergência é tratada no máximo uma vez, e quem a tratou fica registrado | Índice único parcial `payment_treatments_one_per_divergence`; `operator_id` obrigatório, lido do login da sessão |
| Toda contradição é desmentida no máximo uma vez, e quem a desmentiu fica registrado | Índice único parcial `payment_treatments_one_per_contradiction`; `CHECK` que só aceita `contradiction_id` em `STILL_PAID` |
| Uma pessoa nunca confirma um pagamento nem ativa um período | Policies de `nexus_payment_operations`: só gravam `CANCELED` e `SUSPENDED` |
| Desfecho de um pagamento não volta atrás, e o histórico não é reescrito | Triggers `payments_guard_change` e `payments_protect_records` |
| Idempotência de provisionamento e de pagamento | PK `(identity_id, operation, idempotency_key)` e `UNIQUE (tenant_id, idempotency_key)` + `payload_hash` |
| Notificação repetida não é outra cobrança a consultar | PK `(tenant_id, payment_id, provider_reference)` de `payment_notifications`; a mensagem não traz identificador de evento, e o efeito é único porque a confirmação é idempotente |
| Consumo nunca negativo | `CHECK (active_projects >= 0)` |
| Valor monetário exato | `bigint` em centavos; nunca `float`/`double` |
| Auditoria imutável | Ausência de `UPDATE`/`DELETE` para a role de runtime + trigger |

## Caminhos de falha relevantes

| Tentativa | Resultado esperado |
|---|---|
| `INSERT` com `tenant_id` diferente do contexto | Rejeitado pelo `WITH CHECK` |
| `UPDATE`/`DELETE` de linha de outro tenant | Zero linhas afetadas (invisíveis pelo `USING`) |
| Tarefa apontando para projeto de outro tenant | Violação de foreign key |
| Segunda requisição concorrente com a mesma chave de idempotência | Violação de unicidade; a aplicação relê e devolve o resultado original |
| Duas confirmações concorrentes do mesmo pagamento | Lock de linha em `payments` serializa; o índice único parcial em `subscriptions` é a barreira final |

## Pontos a confirmar com o responsável pelo projeto

1. **`payment_notifications` no lugar de `payment_events`:** a tabela planejada guardaria um evento por linha,
   com `UNIQUE (provider, provider_event_id)`. O contrato oficial não traz esse identificador, então a linha passou
   a ser a cobrança anunciada (`PAY-05`). Não se guarda quantas mensagens cada pagamento recebeu.
2. **`invitations.accepted_by`:** referencia `identities(id)`, e não uma membership, porque
   quem aceita ainda não tem membership no tenant no momento do aceite.
3. **Reativação de membership:** com a `PK (tenant_id, identity_id)` definida pelo blueprint,
   reconvidar alguém revogado **reativa a linha existente**; o histórico de revogações e
   reativações fica na trilha de auditoria, não em linhas separadas. Consequência: as tabelas que
   apontam para uma membership usam `(tenant_id, identity_id)` como chave estrangeira.
4. ~~Responsável da tarefa~~: resolvido no `TSK-01` pela alternativa mais rígida, a FK
   `(tenant_id, project_id, assignee_identity_id) → project_members`. O banco garante que o
   responsável participa do projeto; `OWNER` e `ADMIN` também precisam ser atribuídos antes de
   assumir tarefas ([tarefas](../TASKS.md)).
5. **Nome de projeto único por organização:** não proposto. Se for requisito, entra como
   índice único parcial `(tenant_id, lower(name)) WHERE status = 'ACTIVE'`.
6. **Uma cobrança em aberto por organização:** o
   [ADR-007](../../adr/ADR-007-payment-integration-strategy.md) propõe um índice único parcial
   sobre estados não terminais, tornando a regra inviolável. Consequência aceita: trocar de
   método com uma cobrança em aberto exige saber antes, do provedor, que ela terminou sem
   dinheiro (`GOV-43`). O controle de uma
   cobrança aberta por organização foi pedido pelo responsável em 2026-12-27; o índice nasceu com a
   tabela, no `PAY-02`.
7. **Representação de `subscriptions`:** o blueprint define o status armazenado como
   `ACTIVE`/`SUSPENDED`. O vencimento do período não é um status: o plano vigente é calculado
   pela vigência ([ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)). O
   significado de `SUSPENDED` para a assinatura foi decidido em 2026-12-20 (`GOV-15`): bloqueio
   do benefício PRO por estorno ou chargeback confirmado, independente do estado da organização
   ([máquinas de estado](state-machines.md), seções 6 e 7). A representação do FREE foi implementada
   no `ENT-01` como período base permanente: uma linha sem fim por organização (índice único parcial
   `subscriptions_one_free_baseline`, `WHERE plan_code = 'FREE'`), e cada período PRO como outra
   linha; o índice `WHERE status = 'ACTIVE'`, previsto antes, não foi criado. Ela continua registrada
   como extensão proposta, pendente de aprovação ([planos](../ENTITLEMENTS.md), seção 4).
   `price_cents`, `currency` e `period_days` entraram em `plans` com o `PAY-01`, depois da decisão do preço (`GOV-38`).
8. **Particionamento de `audit_events`:** não proposto para o volume de laboratório.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-003 — Spring JDBC em vez de JPA](../../adr/ADR-003-spring-jdbc-over-jpa.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
