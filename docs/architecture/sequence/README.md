# Diagramas de sequência e fluxos

> **Summary (EN):** Dynamic views of the critical Nexus SaaS flows: authentication (browser and
> machine-to-machine), tenant provisioning, invitations, authorization, quota-enforced project
> creation, checkout, payment confirmation and the layered tenant-isolation flow.

Status: todos os fluxos estão implementados, exceto o cartão de débito pelo PagBank. Os adapters do Pix e do cartão de
crédito existem e ainda não foram provados no sandbox. O estado de cada um está no próprio documento.

| Fluxo | Arquivo | Capacidade |
|---|---|---|
| Autenticação pelo browser (OIDC + PKCE via BFF) | [authentication.md](authentication.md) | Identity and Access Management |
| Autenticação M2M (Client Credentials + JWT) | [m2m-authentication.md](m2m-authentication.md) | Identity and Access Management |
| Provisionamento de organização | [tenant-provisioning.md](tenant-provisioning.md) | Tenant Provisioning |
| Convite e aceite | [invitation.md](invitation.md) | Memberships and Invitations |
| Autorização de uma requisição | [authorization.md](authorization.md) | RBAC contextual |
| Criação de projeto com quota | [project-creation-with-quota.md](project-creation-with-quota.md) | Project Management, Quotas |
| Checkout do plano PRO | [checkout.md](checkout.md) | Payment Processing |
| Confirmação financeira e ativação | [payment-confirmation.md](payment-confirmation.md) | Payment Processing, Subscription Management |
| Isolamento de tenant em camadas | [tenant-isolation-flow.md](tenant-isolation-flow.md) | Tenant Isolation |

## Convenções

- **Participantes** usam os nomes de [`ARCHITECTURE.md`](../ARCHITECTURE.md):
  `TenantAccessResolver`, `TenantTransactionRunner`, módulos e tabelas.
- **`TX`** delimita uma transação de banco. `set_config('app.tenant_id', $1, true)` é sempre o
  primeiro comando de uma transação tenant-scoped.
- **Lookup restrito** indica uma função `SECURITY DEFINER` de escopo mínimo, usada onde a leitura não
  pode depender do contexto de tenant (ADR-002, ADR-013).
- **Códigos HTTP e `code` de erro** são os do contrato OpenAPI (`openapi/nexus-api.yaml`) e do
  [catálogo de erros](../../api/ERROR_CATALOG.md), validados por testes de contrato.
- **Provedor de pagamentos:** os passos são descritos de forma genérica ("criar cobrança",
  "consulta autenticada de status", "verificação oficial de autenticidade"). Endpoints, cabeçalhos e
  nomes de estados do PagBank foram conferidos na documentação oficial
  ([ADR-007](../../adr/ADR-007-payment-integration-strategy.md)) e **não foram provados em sandbox**.

## Documentos relacionados

- Visões estruturais: [`../C4/`](../C4/README.md)
- Modelo de dados e máquinas de estado: [`../data/`](../data/README.md)
- Decisões: [`../../adr/`](../../adr/README.md)
