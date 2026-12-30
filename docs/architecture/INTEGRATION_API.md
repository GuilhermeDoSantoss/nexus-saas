# API de integração: leitura de projetos e tarefas (`API-07`)

> **English summary.** Partner systems read the projects and tasks of the one organization their
> client is linked to, at `/api/v1`, with Client Credentials tokens. Each of the four `GET` routes
> requires exactly one scope (`projects:read` or `tasks:read`) from a closed catalog; the
> organization comes from the service principal's link, checked in PostgreSQL at every request;
> the work runs in a read-only transaction under Row-Level Security. Nothing can be written through
> this surface, by construction. Same bodies, cursors and filters as the browser API.

**Estado:** implementado, testado e integrado na `main` (decisão `D-A`); aceito pelo responsável em
2026-12-26.

## 1. O que existe

| Rota | Scope | Resposta |
|---|---|---|
| `GET /api/v1/organizations/{tenantId}/projects` | `projects:read` | Página de projetos (ativos e arquivados), mais recentes primeiro |
| `GET /api/v1/organizations/{tenantId}/projects/{projectId}` | `projects:read` | O projeto |
| `GET /api/v1/organizations/{tenantId}/projects/{projectId}/tasks` | `tasks:read` | Página de tarefas, filtros `status` e `assigneeId` |
| `GET /api/v1/organizations/{tenantId}/projects/{projectId}/tasks/{taskId}` | `tasks:read` | A tarefa |

Corpos, cursores, filtros e limites (`limit` 1 a 100, padrão 50) são os da API do navegador. Não há
`ETag`: nada se altera por aqui.

## 2. Três camadas de controle, nesta ordem

```mermaid
flowchart LR
    T[Token Client Credentials] --> RS{Resource Server<br/>assinatura, validade,<br/>emissor, audiência}
    RS -- recusado --> E401[401 auth.invalid_token]
    RS --> SC{Catálogo fechado<br/>método + rota + scope}
    SC -- fora do catálogo<br/>ou scope errado --> E403[403 auth.access_denied]
    SC --> LK{Vínculo ativo do client<br/>com a organização da rota<br/>lookup restrito no PostgreSQL}
    LK -- sem vínculo,<br/>revogado, outra org --> E404[404 tenant.not_found]
    LK -- organização suspensa --> E403S[403 tenant.suspended]
    LK --> TX[Transação somente leitura<br/>da organização, RLS]
    TX --> OK[200]
```

1. **O que o client pode fazer:** o scope. O catálogo (`IntegrationRouteCatalog`) lista as quatro
   rotas, cada uma com um único scope; qualquer outra rota ou método sob `/api/v1` é negado. Um
   teste fixa a lista exata.
2. **Em qual organização:** o vínculo do service principal (`IAM-05`, ADR-016), consultado a cada
   requisição pela função restrita `lookup.service_principal_link`. Nenhum claim do token conta.
3. **O que pode ver:** Row-Level Security da organização vinculada, numa transação que o próprio
   PostgreSQL trata como somente leitura.

## 3. Decisões

| Decisão | Escolha | Por quê |
|---|---|---|
| Escopo (`D-A`) | Só leitura de projetos e tarefas, com os scopes que o realm já emitia | Aprovado pelo responsável; escrita exige decisão e porta novas |
| O que a integração vê | A organização inteira, como OWNER e ADMIN | Uma integração age pela organização e não tem participações; filtrar por pessoa não faz sentido |
| Casos de uso | Quatro casos de uso próprios (`Default*ForIntegrationUseCase`) sobre as mesmas consultas do navegador | O `TenantContext` exige uma pessoa e só o módulo `access` o cria; a matriz de papéis não aceita máquina. Reaproveitar as consultas mantém ordem, cursor e isolamento idênticos |
| Transação | Porta própria, `IntegrationTransactionRunner`, só com leitura, implementada pela mesma classe que liga o tenant | Somente leitura garantida pelo tipo e pelo banco: um handler futuro com defeito não consegue escrever. Uma classe só liga organização a conexão |
| Tarefas de projeto de outra organização | `404 project.not_found`, como no navegador | O projeto é conferido na mesma transação antes das tarefas |
| Metadados de recurso protegido (`SEC-05`, RFC 9728) | Não publicados: `/.well-known/oauth-protected-resource` cai na negação padrão e o desafio é só `Bearer`, sem `resource_metadata` | Os clients são cadastrados por um administrador, com issuer e scopes do catálogo; a descoberta não ajuda nenhum passo. O desafio padrão do framework anunciava uma URL montada a partir do `Host` da requisição. Fixado por `ProtectedResourceMetadataIntegrationTest`; publicar depois é extensão, com URL de configuração |

## 4. Provas

| Prova | Onde | Resultado |
|---|---|---|
| Ponta a ponta com o catálogo de produção | `IntegrationProjectApiHttpIntegrationTest` (11) | Listagem paginada, leitura, filtros, scope por rota, escrita negada (16 combinações) sem alterar nada, vínculo decide a organização, revogação imediata, suspensão, claim ignorado, cursores e limites, sem token |
| Toda rota de produção resolve a organização pelo vínculo | Mesmo teste | Os quatro handlers declaram `IntegrationAccess` |
| Transação somente leitura no banco | `IntegrationTransactionIntegrationTest` (5) | Escrita recusada pelo PostgreSQL (`read-only transaction`), só linhas da organização, aninhamento de outra organização recusado |
| Lista exata de rotas | `IntegrationRouteCatalogTest` | Quatro `GET`, cada uma com seu scope |
| Contrato | `OpenApiContractIntegrationTest` | As quatro operações no contrato, com o token bearer e o scope exato, sem CSRF |
| Keycloak real | `scripts/integration-api-demo.sh` | 27 verificações com tokens emitidos pelo Keycloak |
| Mutações | Três, cada uma revertida | Transação de leitura e escrita, leitura de tarefas sem conferir o projeto, scope trocado na listagem de tarefas: 3 de 3 reprovadas |

## 5. Limites

- Sem escrita e sem webhooks. O limite de taxa é por service principal (`SEC-02`,
  [limitação de taxa](../security/RATE_LIMITING.md)).
- O vínculo é administrado pelo operador, por runbook ([vínculo de service
  principal](../operations/runbooks/service-principal-link.md)).
- Membros e auditoria não estão na API de integração.
