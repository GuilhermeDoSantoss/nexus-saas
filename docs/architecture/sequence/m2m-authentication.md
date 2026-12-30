# Sequência — Autenticação M2M (Client Credentials + JWT)

> **Summary (EN):** Enterprise integrators obtain a JWT from Keycloak with the Client
> Credentials grant and call `/api/v1`. The application validates signature, expiry, issuer,
> audience and scopes, then checks that the service principal is bound to the tenant in the
> route before delegating to read use cases of its own, over the same domain as the BFF.

Status: **implementado até o vínculo.** Validação de assinatura, expiração, `iss`, `aud` e scope
na borda, com negação por padrão (`IAM-03`), o catálogo de scopes no Keycloak (`IAM-01`) e o
vínculo do service principal com uma organização (`IAM-05`, [ADR-016](../../adr/ADR-016-service-principal-links.md)):
um handler de integração declara um `IntegrationAccess`, resolvido a cada requisição pela função
restrita `lookup.service_principal_link` com o `iss` e o `sub` do token e a organização da rota.
Sem vínculo ativo: `404 tenant.not_found`; organização suspensa: `403 tenant.suspended`. Provado
com rota de fixture (`IntegrationAccessHttpIntegrationTest`). **Operações de negócio (`API-07`):**
as quatro leituras de projetos e tarefas, cada uma com seu scope, em transação somente leitura da
organização vinculada ([API de integração](../INTEGRATION_API.md)). O resolvedor entrega um
`IntegrationAccess` (organização e principal, sem pessoa nem papel), não um `TenantContext`. Um
token de integração numa rota feita para pessoas recebe `403 tenant.service_principal_not_linked`.

```mermaid
sequenceDiagram
    autonumber
    participant I as Integrador empresarial
    participant K as Keycloak
    participant A as Nexus App - /api/v1
    participant R as TenantAccessResolver
    participant UC as Use Case
    participant DB as PostgreSQL

    I->>K: POST token endpoint<br/>grant client_credentials, client id, secret, scope
    K-->>I: Access token JWT de curta duração

    I->>A: Requisição em /api/v1/organizations/{tenantId}/...<br/>Authorization Bearer
    A->>A: Obtém a chave pública pelo JWKS em cache
    A->>A: Valida assinatura e algoritmo
    A->>A: Valida exp e nbf
    A->>A: Valida iss contra o issuer configurado
    A->>A: Valida aud contra a audience da API

    alt Token ausente, malformado ou inválido
        A-->>I: 401 Problem Details com WWW-Authenticate
    else Token válido
        A->>A: Verifica o scope exigido pela operação
        alt Scope insuficiente
            A-->>I: 403 Problem Details
        else Scope suficiente
            A->>R: Service principal + tenantId da rota
            R->>DB: Lookup restrito dos vínculos do principal
            DB-->>R: Vínculos autorizados
            alt Principal sem vínculo ativo com o tenant
                R-->>A: Negado
                A-->>I: 404 Problem Details
            else Vínculo ativo
                R-->>A: IntegrationAccess
                A->>UC: execute com IntegrationAccess
                UC->>DB: Transação somente leitura da organização
                DB-->>UC: Resultado
                UC-->>A: Output
                A-->>I: 2xx
            end
        end
    end
```

## Regras e invariantes representadas

- **Validação completa do JWT:** assinatura, expiração, `iss`, `aud` e scopes. Um token
  emitido para outro client ou outra audience é rejeitado mesmo com assinatura válida.
- **O tenant não vem do token.** O `tenantId` vem da rota e é confrontado com o vínculo
  persistido do service principal. Uma claim de tenant, se existir, nunca é a única fonte.
- **Scope não substitui vínculo.** O scope diz "o que" o client pode fazer; o vínculo diz "em
  qual organização".
- **Use cases próprios de leitura.** A superfície M2M tem controllers e use cases próprios
  (`*ForIntegrationUseCase`), porque a autorização é outra: scope e vínculo, sem pessoa nem papel. O
  domínio e a persistência são os mesmos do BFF.
- **Stateless:** sem sessão e sem cookie; por isso não há CSRF nesta superfície.
- **`404` para tenant sem vínculo**, para não confirmar a existência da organização.

## Caminhos de falha

| Situação | Resposta |
|---|---|
| Sem header `Authorization` | `401` |
| Assinatura inválida ou algoritmo inesperado | `401` |
| Token expirado | `401` |
| `iss` incorreto | `401` |
| `aud` incorreta | `401` |
| Scope insuficiente | `403` |
| Service principal sem vínculo com o tenant da rota | `404` |
| Organização `SUSPENDED` | `403` com `code` específico, na resolução do contexto, em leituras e mutações (`GOV-15`) |
| Chave do token fora do cache (`kid` desconhecido), provedor alcançável ou não | `401` `auth.invalid_token`. A aplicação busca as chaves no máximo uma vez a cada 30 s, com tentativa limitada a 5 s; fora disso responde com as chaves que tem (`SEC-06`) |
| Nenhuma chave utilizável (aplicação iniciada durante a queda, ou chaves sem confirmação há mais de 1 h) | `503` `platform.dependency_unavailable`, sem `WWW-Authenticate`, com erro registrado para operação; nunca aceitar token sem validar ([catálogo de erros](../../api/ERROR_CATALOG.md)) |

## Pontos a confirmar

- ~~Modelagem do vínculo do service principal com o tenant~~ **Decidido em 2026-12-23** (`GOV-32`,
  [ADR-016](../../adr/ADR-016-service-principal-links.md)): tabela dedicada
  (`service_principal_links`), no máximo um vínculo ativo por client, administrada pelo operador por
  runbook.
- ~~Catálogo de scopes~~ **Decidido:** `projects:read` e `tasks:read`, audiência `nexus-api`
  ([ADR-004](../../adr/ADR-004-oidc-bff-and-resource-server.md)). Escrita só com necessidade aprovada.
- ~~Rate limit por client~~ **Implementado** ([ADR-019](../../adr/ADR-019-http-rate-limiting.md)): cada
  service principal tem o próprio limite, e o excesso recebe `429`.

## ADRs relacionados

- [ADR-004 — OIDC, BFF e Resource Server](../../adr/ADR-004-oidc-bff-and-resource-server.md)
- [ADR-005 — RBAC contextual](../../adr/ADR-005-contextual-rbac.md)
