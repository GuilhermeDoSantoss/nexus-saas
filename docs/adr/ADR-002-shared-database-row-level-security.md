# ADR-002 — PostgreSQL compartilhado com Row-Level Security

- **Status:** Proposto
- **Data:** 2026-12-20
- **Capacidades afetadas:** Tenant Isolation, todas as capacidades com dados tenant-scoped
- **Prioridade:** P0

## Contexto

Empresas diferentes usam a mesma plataforma e nenhuma pode ler ou alterar dados de outra. Um
`WHERE tenant_id = ?` esquecido em uma única consulta não pode ser suficiente para causar
vazamento: o isolamento precisa de uma segunda barreira, independente do código da aplicação.

## Decisão

**Um banco, um schema, todas as tabelas de negócio com `tenant_id` e Row-Level Security**, como
segunda camada abaixo da validação de membership feita pela aplicação.

### Banco

1. Toda tabela tenant-scoped tem `tenant_id uuid NOT NULL`, `ENABLE ROW LEVEL SECURITY` **e**
   `FORCE ROW LEVEL SECURITY`.
2. Uma policy por tabela, com `USING` e `WITH CHECK` idênticos:

   ```sql
   tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
   ```

   - Contexto ausente → `NULL` → nenhuma linha visível, nenhuma escrita aceita.
   - Contexto malformado → erro de cast → a instrução falha.
   - `NULLIF` é necessário porque, depois que uma transação define o parâmetro com `SET LOCAL`,
     a sessão passa a devolver string vazia (e não `NULL`) nas transações seguintes.
3. Foreign keys **compostas por tenant** (`(tenant_id, project_id)` → `projects(tenant_id, id)`),
   de modo que uma referência cruzada entre tenants seja rejeitada pelo banco.
4. Unicidades de negócio tenant-scoped (`UNIQUE (tenant_id, ...)`); índices iniciando por
   `tenant_id`.

### Roles

| Role | Login | Uso | Privilégios |
|---|---|---|---|
| `nexus_migrator` | Sim (somente Liquibase) | DDL, dona dos objetos | Dona das tabelas; sujeita ao RLS por causa do `FORCE` |
| `nexus_app` | Sim (runtime) | DML da aplicação | `NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE`; não é dona de nada; sem DDL; grants mínimos por tabela |
| `nexus_lookup` | Não | Dona das funções de lookup restrito | `NOBYPASSRLS`; `SELECT` apenas nas colunas necessárias |

`nexus_app` **nunca** é membro de `nexus_lookup` nem de `nexus_migrator`.

### Contexto por transação

Toda transação tenant-scoped executa, como primeiro comando e na mesma conexão:

```sql
SELECT set_config('app.tenant_id', $1, true);
```

O terceiro argumento `true` torna o valor local à transação. Não se usa `SET` de sessão nem
propriedade de conexão: o valor não pode sobreviver à devolução da conexão ao pool. A execução é
centralizada no `TenantTransactionRunner`; repositórios não definem contexto.

### Lookups anteriores ao contexto

Três consultas precisam ocorrer antes de existir um tenant validado:

| Necessidade | Entrada | Saída |
|---|---|---|
| Tenants autorizados da identidade autenticada | `issuer`, `subject` | `tenant_id`, role, status da membership, status da organização |
| Convite a aceitar | hash do token | `tenant_id`, id do convite |
| Cobrança notificada pelo provedor | provedor, referência do provedor | `tenant_id`, id do pagamento |

Cada uma é uma função `SECURITY DEFINER` dedicada, de propriedade de `nexus_lookup`, com
`search_path` fixo, `REVOKE ALL ... FROM PUBLIC` e `GRANT EXECUTE` apenas para `nexus_app`. A
visibilidade de `nexus_lookup` é concedida por policies `FOR SELECT TO nexus_lookup` nas tabelas
envolvidas. Não existe função genérica, não existe `BYPASSRLS` em nenhuma role e não existe
repositório cross-tenant.

Como a função passa a pertencer a `nexus_lookup`, em qual schema ela vive e qual é a forma segura
do `search_path` são definidos no [ADR-013](ADR-013-lookup-function-ownership.md), que reproduziu
em PostgreSQL real a falha da transferência de propriedade em `public` e comparou seis
alternativas.

### Tabelas globais

`identities`, `plans` e `provisioning_requests` não têm `tenant_id`. São protegidas por grants
mínimos e por policies próprias, declaradas uma a uma e exigidas no build. O desenho foi
detalhado no `ISO-04` ([classificação das tabelas sem `tenant_id`](../architecture/GLOBAL_TABLES.md)).
Em `identities`, implementada, a runtime só insere; a identidade autenticada é resolvida pela
função de lookup do [ADR-013](ADR-013-lookup-function-ownership.md), e não por uma policy de
leitura, porque a runtime não tem leitura nenhuma da tabela. Membros de um tenant continuam vistos
por meio de `memberships`, que é tenant-scoped. `tenants` não é global: é a raiz do tenant, com a
policy canônica sobre `id`.

*Atualização:* o `ORG-04` acrescentou uma quarta tabela global, `platform_operators` (operadores que
podem suspender e reativar organizações), sobre a qual a runtime não tem nenhum privilégio.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Filtro por `tenant_id` apenas na aplicação | Simples | Uma consulta esquecida vaza dados; sem defesa em profundidade | Risco inaceitável para a capacidade mais crítica do produto |
| Schema por tenant | Isolamento visível; backup por tenant | Migrations multiplicadas por tenant; `search_path` por conexão é frágil com pool; catálogo cresce | Custo operacional alto para o porte atual |
| Banco por tenant | Isolamento máximo; noisy neighbor contido | Um pool por tenant; provisionamento lento; inviável em 4 GB | Desproporcional; reavaliar para clientes com exigência contratual |
| Policy com ramo adicional por identidade (`OR identity_id = current_setting('app.identity_id')`) em vez de funções `SECURITY DEFINER` | Sem funções privilegiadas | Policies de tabelas sensíveis deixam de ter um único predicado; um erro na definição do segundo parâmetro expõe linhas | Preferiu-se manter a policy de negócio trivial de auditar e concentrar a exceção em funções pequenas e testadas |
| `BYPASSRLS` em uma role de serviço | Simples | Um caminho de código com acesso irrestrito | Proibido pelos requisitos |

## Consequências

- Positivas: um bug de consulta na aplicação resulta em "nenhuma linha", não em vazamento;
  isolamento verificável por testes que conectam como `nexus_app`.
- Negativas: toda tabela nova exige policy, `FORCE`, grants e teste adversarial; migrations de
  dados que atravessam tenants precisam de estratégia explícita (execução por tenant ou policy
  temporária para `nexus_migrator`); depuração manual exige definir o contexto; as funções de
  lookup são superfície sensível e precisam de revisão dedicada.
- Risco residual: com SQL injection em `nexus_app`, um atacante poderia invocar as funções de
  lookup com argumentos escolhidos. O dano é limitado a metadados de vínculo (não a dados de
  negócio) e exige conhecer `issuer`+`subject`, um hash de token ou uma referência de cobrança.
  A mitigação primária continua sendo SQL sempre parametrizado.
- Noisy neighbor não é resolvido por RLS: exige `statement_timeout`, `lock_timeout`, limites de
  paginação e rate limiting (ver ADR-006 e ADR-011).

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Trocar `set_config(..., true)` por `false` ou por `SET` de sessão | O contexto do tenant A permanece na conexão e é herdado pelo tenant B | Teste de reutilização sequencial da mesma conexão |
| Remover `FORCE ROW LEVEL SECURITY` | A dona da tabela ignora as policies | Teste de catálogo que verifica `relforcerowsecurity` em todas as tabelas tenant-scoped |
| Conceder `BYPASSRLS` ou propriedade de tabela a `nexus_app` | RLS deixa de valer no runtime | Teste de catálogo sobre atributos da role |
| Remover `WITH CHECK` | Tenant A consegue inserir linhas atribuídas a B | Teste adversarial de `INSERT`/`UPDATE` cruzado |
| Remover `NULLIF` | Conexão reutilizada falha com erro de cast em vez de negar silenciosamente; comportamento passa a depender do histórico da conexão | Teste de ausência de contexto em conexão já utilizada |
| Criar tabela tenant-scoped sem policy | Dados visíveis a todos os tenants | Teste de catálogo: toda tabela com coluna `tenant_id` tem RLS habilitado, forçado e policy |

A forma obrigatória de cada tabela, a verificação de catálogo que a exige e as provas de
isolamento entre duas organizações estão em
[`TENANT_ROW_LEVEL_SECURITY.md`](../architecture/TENANT_ROW_LEVEL_SECURITY.md) (`ISO-02`).

## Itens não verificados

- ~~Custo de execução das policies (uso de índice com `current_setting`)~~: planos medidos com
  `EXPLAIN ANALYZE` e a policy incluída no `ISO-05`
  ([garantia de isolamento](../architecture/ISOLATION_ASSURANCE.md), seção 3).
- ~~Comportamento do Liquibase 5 ao criar objetos com dono diferente da role de conexão~~
  **Verificado em `ISO-03`** com Liquibase 5.0.5: criação e transferência para `nexus_lookup` no
  mesmo changeset, inclusive rollback completo em falha
  ([lookup restrito](../architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md), seção 6).

## Referências

- PostgreSQL 17 — Row Security Policies: https://www.postgresql.org/docs/17/ddl-rowsecurity.html
- OWASP Multi-Tenant Security Cheat Sheet:
  https://cheatsheetseries.owasp.org/cheatsheets/Multi_Tenant_Security_Cheat_Sheet.html
