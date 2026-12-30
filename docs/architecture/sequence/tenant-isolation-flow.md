# Fluxo — Isolamento de tenant em camadas

> **Summary (EN):** Tenant isolation is enforced in layers: the route's `tenantId` is validated
> against the active membership, carried as a `TenantContext`, bound to the database
> transaction with `set_config('app.tenant_id', $1, true)` and finally enforced by PostgreSQL
> RLS policies (`USING` + `WITH CHECK`). The context dies with the transaction, so a pooled
> connection never carries one tenant's context into another request. Any missing or invalid
> context fails closed.

Status: **implementado** e provado com PostgreSQL real: contexto por transação (`ISO-01`), policies
(`ISO-02`), resolução do tenant (`ISO-06`) e suíte adversarial (`ISO-05`). Provas em
[garantia de isolamento](../ISOLATION_ASSURANCE.md).

## 1. Camadas de isolamento

```mermaid
flowchart TD
    req["Requisição com tenantId na rota"] --> authn{"Autenticado?"}
    authn -- "não" --> r401["401"]
    authn -- "sim" --> resolver["TenantAccessResolver<br/>lookup restrito das memberships da identidade"]
    resolver --> member{"Membership ativa<br/>no tenant da rota?"}
    member -- "não" --> r404["404 — não confirma existência"]
    member -- "sim" --> orgActive{"Organização ACTIVE?"}
    orgActive -- "não" --> rSusp["403 tenant.suspended"]
    orgActive -- "sim" --> ctx["TenantAccess<br/>TenantContext (tenantId, identityId) e papel"]
    ctx --> authz{"Matriz de permissões<br/>deny-by-default"}
    authz -- "negado" --> r403["403"]
    authz -- "permitido" --> runner["TenantTransactionRunner"]

    subgraph tx["Transação — uma conexão do pool"]
        begin["BEGIN"] --> setcfg["select set_config('app.tenant_id', $1, true)<br/>parametrizado, primeiro comando"]
        setcfg --> guard{"Repositório: há tenant<br/>vinculado à transação?"}
        guard -- "não" --> appFail["Erro na aplicação<br/>nenhum SQL é enviado"]
        guard -- "sim" --> sql["SQL de negócio com JdbcClient"]
        sql --> rls{"Policy RLS<br/>tenant_id = NULLIF(current_setting, '')::uuid"}
        rls -- "USING verdadeiro" --> visible["Linhas do tenant visíveis<br/>e alteráveis"]
        rls -- "USING falso" --> hidden["Linhas de outros tenants invisíveis:<br/>SELECT vazio, UPDATE e DELETE afetam 0 linhas"]
        rls -- "WITH CHECK falso" --> rejected["INSERT ou UPDATE com tenant_id<br/>de outro tenant é rejeitado"]
        visible --> fin["COMMIT ou ROLLBACK"]
        hidden --> fin
        rejected --> fin
    end

    runner --> begin
    fin --> reset["O contexto local expira com a transação"]
    reset --> pool["Conexão devolvida ao pool sem contexto de tenant"]
```

## 2. Contexto ausente, inválido e reutilização de conexão

```mermaid
flowchart TD
    start["Comando SQL chega ao PostgreSQL<br/>com a role de runtime"] --> state{"Valor de app.tenant_id<br/>nesta transação"}

    state -- "nunca definido: NULL" --> nullctx["NULLIF devolve NULL"]
    state -- "vazio: resto de transação anterior" --> nullctx
    nullctx --> deny["Comparação não é verdadeira"]
    deny --> noRows["SELECT, UPDATE, DELETE: nenhuma linha"]
    deny --> noInsert["INSERT: rejeitado pelo WITH CHECK"]

    state -- "texto que não é UUID" --> castErr["Erro de cast para uuid"]
    castErr --> abort["Comando falha e a transação é abortada"]

    state -- "UUID do tenant A" --> onlyA["Somente linhas do tenant A"]
    state -- "UUID inexistente" --> none["Nenhuma linha corresponde"]
```

```mermaid
sequenceDiagram
    autonumber
    participant RA as Requisição do tenant A
    participant RB as Requisição do tenant B
    participant Pool as HikariCP
    participant DB as PostgreSQL - conexão 1

    RA->>Pool: Obtém a conexão 1
    RA->>DB: BEGIN
    RA->>DB: set_config app.tenant_id = A, local à transação
    RA->>DB: SELECT projects
    DB-->>RA: Somente projetos de A
    RA->>DB: COMMIT
    Note over DB: O valor local expira no COMMIT.<br/>app.tenant_id volta a ser vazio.
    RA->>Pool: Devolve a conexão 1

    RB->>Pool: Obtém a mesma conexão 1
    RB->>DB: BEGIN
    RB->>DB: set_config app.tenant_id = B, local à transação
    RB->>DB: SELECT projects
    DB-->>RB: Somente projetos de B
    RB->>DB: ROLLBACK após um erro
    Note over DB: O valor local também expira no ROLLBACK
    RB->>Pool: Devolve a conexão 1

    Note over Pool,DB: Se um comando chegasse fora de transação com contexto,<br/>veria app.tenant_id vazio e nenhuma linha.
```

## Camadas e o que cada uma garante

| Camada | Mecanismo | Falha que cobre |
|---|---|---|
| Rota | `tenantId` explícito no caminho | Ambiguidade sobre qual organização está em uso |
| Aplicação — resolução | `TenantAccessResolver` valida membership ativa e organização `ACTIVE` | Tenant forjado em rota, header, claim ou payload; membership revogada |
| Aplicação — autorização | Matriz de permissões deny-by-default + verificação por recurso | Escalada de privilégios, IDOR dentro do tenant |
| Aplicação — persistência | `TenantTransactionRunner` define o contexto; repositórios recusam operar sem tenant vinculado | Consulta esquecida fora de transação tenant-scoped |
| Banco — RLS | `ENABLE` + `FORCE`, `USING` + `WITH CHECK` | Bug de aplicação, `WHERE` esquecido, SQL injection que altere o filtro |
| Banco — integridade | Foreign keys compostas com `tenant_id` | Referência cruzada entre tenants |
| Banco — roles | Runtime sem `BYPASSRLS` e sem propriedade das tabelas; migrations em role separada | Policies contornadas pelo dono da tabela ou por privilégio excessivo |

## Regras e invariantes representadas

- **Contexto estritamente transacional.** O terceiro argumento `true` de `set_config` equivale
  a `SET LOCAL`: o valor termina no `COMMIT` ou no `ROLLBACK` e não acompanha a conexão ao
  pool. Usar `false` (escopo de sessão) quebraria o isolamento entre requisições.
- **Parâmetro, nunca concatenação.** O tenant é passado como parâmetro de `set_config`.
- **Primeiro comando da transação.** Nenhum SQL de negócio precede a definição do contexto.
- **`NULLIF` é obrigatório na policy.** Depois de uma transação que definiu o contexto, a
  mesma sessão passa a devolver string vazia em `current_setting('app.tenant_id', true)`;
  sem `NULLIF`, o cast de `''` para `uuid` geraria erro em vez de negação limpa. Nos dois
  casos o acesso é negado, mas o comportamento precisa ser previsível e testado.
- **Fail-closed em todas as camadas.** Contexto ausente não devolve dados; contexto inválido
  gera erro; nenhuma camada "assume" um tenant padrão.
- **Sem repositório cross-tenant.** Os únicos acessos sem contexto são as funções
  `SECURITY DEFINER` de escopo mínimo, numa lista fechada conferida por teste (por exemplo,
  memberships de uma identidade e convite por hash), descritas no
  [ADR-013](../../adr/ADR-013-lookup-function-ownership.md).

## Testes adversariais que este fluxo exige

Todos com PostgreSQL real (Testcontainers) e a role de runtime — H2 não é evidência:

1. Tenant A tenta ler, atualizar, inserir e excluir dados de B.
2. Comando sem contexto e com contexto inválido.
3. Foreign key cruzada entre tenants.
4. Verificação de que a role de runtime não tem `BYPASSRLS` nem é dona das tabelas.
5. Reutilização sequencial da mesma conexão entre A e B, inclusive após `ROLLBACK`.
6. Operações concorrentes de A e B.
7. Revogação de membership seguida de nova requisição.
8. Manipulação do tenant pelo browser (rota, header, payload).

Critério de aceite: nenhuma tentativa obtém ou modifica dados não autorizados. Os cenários são
exercitados por `BusinessTablesIsolationIntegrationTest` (o que o banco recusa) e
`MultiOrganizationIsolationScenarioIntegrationTest` (o que uma pessoa alcança pela aplicação), entre
outros, no gate completo; cenário a cenário em [garantia de isolamento](../ISOLATION_ASSURANCE.md).

## Pontos a confirmar

- **Comportamento do `UPDATE`/`DELETE` sobre linha invisível:** zero linhas afetadas; a API
  traduz isso em `404`.
- ~~Policies por comando~~: implementado com uma policy única por tabela para a runtime, e o alcance
  por comando e por coluna limitado pelos privilégios (por exemplo, `audit_events` só com `SELECT` e
  `INSERT`).
- ~~Timeouts de statement e de lock~~: `lock_timeout` local nos adapters com contenção esperada e
  `statement_timeout` como padrão do pool (`R-17`, [STACK](../STACK.md), seção 7.8).

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-003 — Spring JDBC em vez de JPA](../../adr/ADR-003-spring-jdbc-over-jpa.md)
- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
- [ADR-006 — Transações e quota](../../adr/ADR-006-transactions-and-quota-enforcement.md)
