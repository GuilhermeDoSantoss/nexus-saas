# C4 — System Context

> **Summary (EN):** Nexus SaaS serves five human roles per organization (OWNER, ADMIN, MANAGER,
> MEMBER, VIEWER) through a browser, and enterprise integrators through a machine-to-machine
> API. It delegates authentication to Keycloak and payment processing to PagBank (sandbox).

Status: implementado. O adaptador do PagBank existe para o Pix e os cartões, com o débito desligado, mas
nenhuma chamada ao PagBank foi feita: até a homologação, os pagamentos usam um provedor simulado.

```mermaid
flowchart TB
    subgraph people["Pessoas de uma organização (tenant)"]
        owner["OWNER<br/>Administra organização, membros,<br/>plano e pagamentos"]
        admin["ADMIN<br/>Convites, membros não-owner,<br/>projetos e auditoria"]
        manager["MANAGER<br/>Cria e gerencia projetos<br/>e tarefas autorizados"]
        member["MEMBER<br/>Acompanha projetos atribuídos<br/>e atualiza suas tarefas"]
        viewer["VIEWER<br/>Leitura dos projetos autorizados"]
    end

    integrator["Integrador empresarial<br/>Sistema externo do cliente (M2M)"]

    nexus["Nexus SaaS<br/>Plataforma B2B multi-tenant para<br/>organizações, equipes, projetos e tarefas"]

    keycloak["Keycloak 26<br/>Provedor de identidade OIDC / OAuth2"]
    pagbank["PagBank — sandbox<br/>Processamento de pagamentos<br/>Pix, débito e crédito"]

    owner -->|"HTTPS, browser"| nexus
    admin -->|"HTTPS, browser"| nexus
    manager -->|"HTTPS, browser"| nexus
    member -->|"HTTPS, browser"| nexus
    viewer -->|"HTTPS, browser"| nexus

    integrator -->|"HTTPS /api/v1<br/>JWT Bearer"| nexus
    integrator -->|"Client Credentials"| keycloak

    nexus -->|"OIDC Authorization Code + PKCE<br/>validação de JWT via JWKS"| keycloak
    people -.->|"Login na tela do provedor"| keycloak

    nexus -->|"Cria cobrança e consulta status<br/>chamada autenticada"| pagbank
    pagbank -->|"Notificação financeira"| nexus
    owner -.->|"Dados de cartão protegidos pelo<br/>SDK oficial do provedor"| pagbank
```

## Leitura do diagrama

| Elemento | Tipo | Papel |
|---|---|---|
| OWNER, ADMIN, MANAGER, MEMBER, VIEWER | Pessoa | Papéis de uma membership ativa em uma organização. A mesma identidade pode ter papéis diferentes em organizações diferentes. |
| Integrador empresarial | Sistema externo | Sistema do cliente que consome `/api/v1` com token obtido por Client Credentials. |
| Nexus SaaS | Sistema em foco | Uma aplicação implantável e um PostgreSQL compartilhado protegido por RLS. |
| Keycloak | Sistema externo | Autentica pessoas e service principals. O Nexus não armazena senhas. |
| PagBank (sandbox) | Sistema externo | Processa Pix, débito e crédito. A confirmação financeira vem dele, nunca do browser. |

## Regras e invariantes representadas

- **Isolamento:** toda interação de uma pessoa ocorre dentro de um tenant validado contra sua
  membership ativa. Nada no diagrama dá a um sistema externo o poder de escolher o tenant.
- **Credenciais:** pessoas digitam credenciais somente na tela do Keycloak. Nenhum token chega
  ao JavaScript do browser.
- **Dados de cartão:** trafegam do browser para o provedor por meio do mecanismo oficial de
  proteção (linha tracejada). O Nexus não persiste nem registra número completo de cartão ou CVV.
- **Dados do pagador:** o checkout coleta somente o que o contrato do provedor exige para o meio
  de pagamento escolhido, repassa ao provedor e não persiste nem registra (decisão `GOV-19`,
  2026-12-20; [ADR-007](../../adr/ADR-007-payment-integration-strategy.md), seção 10).
- **Confirmação financeira:** a notificação do provedor é apenas um gatilho; o plano PRO só é
  ativado depois de uma consulta autenticada ao provedor.

## Caminhos de falha relevantes

| Falha | Efeito esperado |
|---|---|
| Keycloak indisponível | Novos logins e validações que dependam de JWKS não cacheado falham; nenhuma autenticação alternativa é oferecida. |
| PagBank indisponível ou lento | Checkout responde com estado pendente de reconciliação; nenhum plano é ativado sem evidência. |
| Notificação financeira não chega | Reconciliação por consulta autenticada cobre o caso (ver [payment-confirmation](../sequence/payment-confirmation.md)). |

## Limitações desta visão

Os detalhes da integração com o PagBank (endpoints, cabeçalhos, estados e mecanismo de
autenticidade das notificações) foram conferidos na documentação oficial
([ADR-007](../../adr/ADR-007-payment-integration-strategy.md)) e **não foram provados em sandbox**. Cielo é
considerada apenas como adapter alternativo futuro e por isso não aparece no contexto.

## ADRs relacionados

- [ADR-001 — Monólito modular](../../adr/ADR-001-modular-monolith.md)
- [ADR-004 — OIDC, BFF e Resource Server](../../adr/ADR-004-oidc-bff-and-resource-server.md)
- [ADR-007 — Estratégia de integração de pagamentos](../../adr/ADR-007-payment-integration-strategy.md)
