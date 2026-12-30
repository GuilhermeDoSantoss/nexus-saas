# Sequência — Autorização de uma requisição

> **Summary (EN):** Every tenant-scoped request goes through the same chain: authentication,
> tenant resolution against the active membership, organization status check, the central
> deny-by-default permission matrix, a resource-level check and only then the use case.
> Resources of other tenants answer `404`; insufficient role inside one's own tenant answers
> `403`.

Status: a resolução do tenant (até `TenantAccess`, `ISO-06`,
[resolução do tenant](../TENANT_ACCESS_RESOLUTION.md)) e a matriz de permissões com as condições
sobre o recurso (`ACC-01`, [autorização por papel](../AUTHORIZATION.md)) estão implementadas, assim
como os use cases de negócio, que verificam os fatos do recurso e as invariantes. O diagrama mostra o
caminho de uma pessoa, pelo BFF; o de um service principal, que não tem papel, está em
[autenticação M2M](m2m-authentication.md).

```mermaid
sequenceDiagram
    autonumber
    participant Cl as Cliente - browser ou integrador
    participant F as Filtros de segurança
    participant C as Controller
    participant R as TenantAccessResolver
    participant UC as Use Case
    participant P as Matriz de permissões
    participant T as TenantTransactionRunner
    participant DB as PostgreSQL

    Cl->>F: Requisição em .../organizations/{tenantId}/...
    F->>F: Autentica: sessão + CSRF no BFF, JWT em /api/v1
    alt Não autenticado
        F-->>Cl: 401 Problem Details
    else Autenticado
        F->>C: Principal autenticado
        C->>R: Principal + tenantId da rota
        R->>DB: Lookup restrito das memberships da identidade
        DB-->>R: Memberships e status das organizações
        alt Sem membership ativa no tenant da rota
            R-->>C: Negado
            C-->>Cl: 404 Problem Details
        else Organização SUSPENDED
            R-->>C: Negado
            C-->>Cl: 403 Problem Details com code de suspensão
        else Membership ativa em organização ACTIVE
            R-->>C: TenantAccess: TenantContext e papel
            C->>UC: execute com TenantContext
            UC->>P: role permite a ação?
            alt Ação não listada para a role
                P-->>UC: Negado por padrão
                UC-->>C: Acesso negado
                C-->>Cl: 403 Problem Details
            else Ação permitida
                UC->>T: Transação tenant-scoped
                T->>DB: BEGIN e set_config app.tenant_id
                UC->>DB: Carrega o recurso
                alt Recurso inexistente ou de outro tenant
                    DB-->>UC: Nenhuma linha - filtrado por RLS
                    T->>DB: ROLLBACK
                    UC-->>C: Não encontrado
                    C-->>Cl: 404 Problem Details
                else Recurso do tenant
                    UC->>UC: Verificação por recurso<br/>ex.: atribuição ao projeto, responsável da tarefa
                    alt Sem acesso ao recurso
                        T->>DB: ROLLBACK
                        C-->>Cl: 404 ou 403 conforme a política do recurso
                    else Autorizado
                        UC->>DB: Operação de negócio + auditoria
                        T->>DB: COMMIT
                        UC-->>C: Output
                        C-->>Cl: 2xx
                    end
                end
            end
        end
    end
```

## Regras e invariantes representadas

- **Tenant validado, não informado.** O `tenantId` da rota só vale depois de confrontado com
  uma membership ativa do principal. Header, slug, claim, query parameter ou dado enviado pelo
  JavaScript nunca são suficientes.
- **Membership consultada a cada requisição.** Revogar uma membership tem efeito na requisição
  seguinte; nada é decidido por dado em cache de sessão ou por Redis.
- **Deny-by-default.** A matriz de permissões é centralizada; ação que não esteja
  explicitamente concedida à role é negada.
- **Duas camadas de decisão:** a matriz responde "esta role pode executar esta ação?"; a
  verificação por recurso responde "neste recurso específico?" (RBAC contextual).
- **`404` para o que é de outro tenant.** O RLS faz o recurso simplesmente não existir para a
  consulta; a API não distingue "não existe" de "é de outro tenant".
- **`403` dentro do próprio tenant**, quando a pessoa pertence à organização mas a role não
  permite a ação.
- **Organização suspensa bloqueia as operações de negócio** (decisão `GOV-15`, 2026-12-20):
  membership ativa em organização `SUSPENDED` recebe `403` com `code` específico, em leituras e
  em mutações, antes de o use case executar. Os dados ficam preservados e a assinatura não muda.
  Continua disponível só o que não opera sobre dados do tenant: a autenticação e a lista de
  organizações da própria identidade, que mostra o status
  ([máquinas de estado](../data/state-machines.md), seção 3).
- **A autorização é sempre no backend.** Ocultar botões no frontend é apenas usabilidade.

## Mapa de respostas

| Situação | Código |
|---|---|
| Sem autenticação válida | `401` |
| Mutação pelo BFF sem token CSRF | `403` |
| Sem membership ativa no tenant da rota | `404` `tenant.not_found` |
| Membership revogada | `404` `tenant.not_found` |
| Organização suspensa, em leitura ou mutação de negócio | `403` `tenant.suspended` |
| Role sem permissão para a ação | `403` `authorization.permission_denied` |
| Recurso de outro tenant (IDOR/BOLA) | `404` |
| Recurso do tenant fora do alcance do usuário (ex.: projeto não atribuído a um `MEMBER`) | `404` `project.not_found`, para não revelar a existência |

## Caminhos de falha a observar

| Risco | Tratamento |
|---|---|
| Revogação entre a resolução do contexto e a transação | Janela curta aceita para leituras; operações sensíveis (papéis, pagamentos) revalidam a membership dentro da transação |
| Lookup de memberships indisponível | Falha fechada: a requisição é negada |
| Endpoint novo sem verificação de permissão | Testes de autorização por endpoint e revisão obrigatória; ação sem entrada na matriz é negada |

## Pontos a confirmar

- **Código para organização suspensa:** decidido em 2026-12-20 (`GOV-15`) — `403` com `code`
  específico e estável; `404` foi descartado porque a membership existe. Fixado no `ISO-06`:
  `tenant.suspended` ([catálogo de erros](../../api/ERROR_CATALOG.md)).
- **Código para recurso do próprio tenant fora do alcance:** implementado como `404`
  (`project.not_found`), igual ao de um projeto que não existe; `403`, mais informativo, revelaria a
  existência.
- **Posição da verificação da matriz:** desenhada dentro do use case (camada de aplicação),
  conforme `ARCHITECTURE.md`; os controllers apenas resolvem o contexto.
- **Escopo de `MANAGER`:** decidido em 2026-12-20 (`GOV-16`) — cria projetos e administra os
  projetos que gerencia (aqueles a que está atribuído; quem cria é atribuído automaticamente) e
  as tarefas deles. Registrado no ADR-005.

## ADRs relacionados

- [ADR-002 — Banco compartilhado com RLS](../../adr/ADR-002-shared-database-row-level-security.md)
- [ADR-004 — OIDC, BFF e Resource Server](../../adr/ADR-004-oidc-bff-and-resource-server.md)
- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
