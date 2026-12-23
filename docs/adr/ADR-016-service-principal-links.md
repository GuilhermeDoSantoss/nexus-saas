# ADR-016 — Vínculo do service principal com uma organização (`IAM-05`, `GOV-32`)

- **Status:** **Proposto**, implementado no PR que o introduz. Segue a leitura literal do
  blueprint (BP-SEC-06: "service principal vinculado a **um** tenant"); aguarda a confirmação do
  responsável (`GOV-32`). Uma decisão diferente muda a migration e este ADR, não o contrato HTTP.
- **Data:** 2026-12-23
- **Capacidades afetadas:** Identity and Access Management; Tenant Isolation; Organizations
- **Prioridade:** P0

> **English summary.** An integration client (OAuth Client Credentials) must act for one
> organization, and a scope alone says what, never where. Decision: a tenant-scoped table
> `service_principal_links (tenant_id, issuer, subject, status)` with at most one active link per
> principal (partial unique index), written only by the operator through a tested runbook; the
> runtime role has no privilege on it and reads it only through the restricted function
> `lookup.service_principal_link(issuer, subject, tenant)`, which answers only about the organization
> asked for. Integration handlers declare an `IntegrationAccess` (organization + principal, no role,
> no person), resolved per request from the validated token's issuer and subject and the route's
> organization; token claims naming a tenant are never read. No production integration operation
> exists yet, so nothing changes for real clients until the first one is declared.

## Contexto

A API de integração (`/api/v1`) já valida o token (assinatura, expiração, emissor, audiência) e
exige um scope exato por operação (`IAM-01`, `IAM-03`). Faltava dizer **em qual organização** um
client age. O critério do `IAM-05`: "token sem vínculo registrado é negado, mesmo com claim de
tenant". O blueprint diz "service principal vinculado a um tenant" (BP-SEC-06); o PRD fala em
integrações no plural, o que trata de vários clients, não de um client em várias organizações.

Restrições já decididas: o tenant vem da rota e é conferido no banco; nenhum segredo de client no
banco da aplicação; nenhuma rota de produção artificial; um service principal nunca vira pessoa,
membro ou dono de papel (`OWNER`, `ADMIN`); nenhum verificador de catálogo é flexibilizado.

## Decisão

1. **Tabela própria, tenant-scoped:** `public.service_principal_links (tenant_id, issuer, subject,
   status, created_at, revoked_at)`, chave `(tenant_id, issuer, subject)`, RLS `ENABLE` e `FORCE`,
   policy canônica da runtime. A runtime não recebe **nenhum** privilégio na tabela.
2. **Cardinalidade 1:** índice único parcial `(issuer, subject) where status = 'ACTIVE'`. Um
   integrador que atende duas organizações recebe dois clients.
3. **Identidade do principal:** `iss` e `sub` do token validado, como para pessoas. No Keycloak, o
   `sub` de um token de client credentials é o *service account* do client.
4. **Leitura restrita (ADR-013):** `lookup.service_principal_link(issuer, subject, tenant)`, de
   `nexus_lookup`, `SECURITY DEFINER`, `STABLE`, `STRICT`, `search_path` fixo, `EXECUTE` só para a
   runtime. Devolve o status da organização se o vínculo estiver ativo; nada caso contrário. Não
   responde por outras organizações.
5. **Contrato de acesso:** `IntegrationAccess (tenantId, principal)` no núcleo compartilhado, sem
   papel e sem pessoa, resolvido por `IntegrationAccessResolver` (implementado em `access`, lendo o
   vínculo pelo caso de uso publicado por `organizations`, dono de tenants e memberships). Sem
   vínculo: `404 tenant.not_found`; organização suspensa: `403 tenant.suspended`.
6. **Administração no P0 por runbook**, executado pelo administrador do banco, com os blocos SQL
   testados literalmente ([runbook](../operations/runbooks/service-principal-link.md)).

## Fronteira de confiança

| Garantia | Quem garante |
|---|---|
| Um principal vê só a organização perguntada; nunca descobre a que está vinculado sondando | A função (filtro por emissor, sujeito, organização e status) |
| A runtime não lê, cria, altera nem apaga vínculos | Ausência de privilégio, provada pelo inventário efetivo e por teste com `42501` |
| No máximo um vínculo ativo por principal | Índice único parcial |
| Emissor e sujeito são os do token validado; a organização é a da rota | A aplicação (resolvedor de argumento), provado por HTTP e por mutação que lia a claim |
| Revogação vale na próxima requisição | Nenhum cache: a função é consultada a cada requisição |

## Alternativas

| Alternativa | Por que não |
|---|---|
| Representar o client como identidade com membership e papel | Faria de uma máquina um membro com papel (OWNER, ADMIN): proibido; misturaria pessoas e máquinas em listas, auditoria e na regra do último OWNER |
| Tenant pela claim do token (atributo no Keycloak) | O tenant nunca vem do token; quem administra o realm decidiria o acesso a dados de cliente sem registro no banco |
| Vários tenants por principal | Não há requisito; exigiria escolher a organização por requisição e ampliaria o impacto de um segredo vazado |
| Rotas HTTP de administração dos vínculos | Sem requisito no P0; exigiria permissão nova na matriz e decisão de quem administra (OWNER ou operador). Fica para quando houver interface de integrações |
| Ler a tabela diretamente com privilégio da runtime | A leitura acontece antes do contexto de tenant; uma consulta da runtime veria vínculos de todos os clientes |

## Consequências

- A primeira operação de integração (projetos, tarefas) declara um parâmetro `IntegrationAccess`;
  o teste-guarda do catálogo de rotas continua exigindo revisão nesse momento.
- Operações de escrita de integração precisarão de um contexto de transação e de um ator de
  auditoria para máquinas: o `TenantContext` atual exige uma identidade de pessoa. Não foi criado
  agora porque nenhuma operação o usa.
- Trocar a cardinalidade para N exige apenas remover o índice parcial e rever este ADR; o contrato
  HTTP e a função não mudam.
- O código `tenant.service_principal_not_linked` passou a significar "token de integração numa
  rota feita para pessoas"; o nome foi mantido por ser contrato publicado.
