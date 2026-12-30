# Sequência — Autenticação pelo browser (OIDC + PKCE via BFF)

> **Summary (EN):** The browser never handles tokens. The application acts as an OIDC
> confidential client: it runs Authorization Code + PKCE against Keycloak, registers the global
> identity before the session exists, keeps the tokens server-side and gives the browser only an
> `HttpOnly`, `Secure`, `SameSite=Lax` session cookie. Mutations require a CSRF token sent in a
> header. Logout ends the local session; ending the Keycloak session is a browser navigation
> without any token in the URL.

Status: **implementado** (`IAM-02`, com o registro de identidade do `IAM-04`). Visão gráfica:
[diagrama 08](../diagrams/README.md). Provas: `BrowserLoginIntegrationTest`,
`CrossSiteRequestExposureIntegrationTest` e a jornada real contra o Keycloak em
`scripts/smoke-test.sh`. A página de entrada (`/`) leva o navegador ao login e a página de início
(`/home`) o recebe de volta e o encaminha à tela que cabe a quem entrou: criar a primeira
organização, a organização única ou a lista ([interface web](../WEB_FRONTEND.md), seção 3.2,
`WEB-04`).

## 1. Login

```mermaid
sequenceDiagram
    autonumber
    actor U as Pessoa
    participant B as Browser
    participant A as Nexus App - BFF
    participant K as Keycloak
    participant D as PostgreSQL

    B->>A: GET /app/api/v1/session
    A-->>B: 401 Problem Details (auth.authentication_required), sem redirecionamento
    B->>A: GET /oauth2/authorization/keycloak
    Note over A: Gera state, nonce e code_verifier<br/>e guarda numa sessão nova
    A-->>B: 302 para o authorization endpoint (URL pública)<br/>state, nonce, code_challenge S256,<br/>scopes openid, nexus-display-name e nexus-verified-email
    B->>K: GET authorization endpoint
    K-->>U: Tela de login do provedor
    U->>K: Credenciais
    K-->>B: 302 para o redirect URI com code e state
    B->>A: GET /login/oauth2/code/keycloak
    A->>A: Valida state contra a sessão
    A->>K: POST token endpoint (rede interna, com timeouts)<br/>code + code_verifier + client_secret_basic
    K-->>A: ID token e access token
    A->>A: Valida o ID token: assinatura (chaves com limite, SEC-06),<br/>iss, aud, azp, exp e nonce
    A->>D: RegisterIdentityUseCase(iss, sub): INSERT sem leitura<br/>e lookup.identity_of_principal
    D-->>A: IdentityId e primeiro acesso
    Note over A: Só agora a sessão é autenticada:<br/>id de sessão trocado, tokens guardados na sessão
    A-->>B: 302 para /home (página de início)<br/>NEXUS_SESSION HttpOnly, Secure, SameSite=Lax
    B->>A: GET /home e, pela página, GET /app/api/v1/session
    A-->>B: 200 identityId, displayName, firstAccess e endereço de logout do provedor<br/>cookie XSRF-TOKEN legível por script
    B->>A: GET /app/api/v1/organizations
    A-->>B: 200 organizações da pessoa, com papel e situação
    Note over B: A página escolhe o destino, sem guardar nada:<br/>nenhuma organização: /new-organization<br/>uma, ativa: /overview?organization=id · senão: /organizations
```

## 2. Requisição autenticada com mutação

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser
    participant A as Nexus App - BFF

    B->>A: POST /app/... com cookie de sessão e header X-XSRF-TOKEN
    alt Token CSRF ausente ou inválido
        A-->>B: 403 Problem Details (auth.csrf_rejected)
    else Sessão ausente ou expirada
        A-->>B: 401 Problem Details (auth.authentication_required)
    else Sessão e CSRF válidos
        A->>A: Autorização e use case
        A-->>B: 2xx
    end
```

O filtro de CSRF roda antes da autorização: uma mutação sem token é recusada com `403` mesmo sem
sessão. Vale para o logout e para toda mutação de negócio do BFF.

## 3. Logout

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser
    participant A as Nexus App - BFF
    participant K as Keycloak

    B->>A: POST /app/logout com cookie de sessão e header X-XSRF-TOKEN
    A->>A: Invalida a sessão no servidor (e os tokens guardados nela)
    A-->>B: 204, cookie de sessão removido
    B->>K: Navega ao endereço de logout recebido em /session<br/>client_id e post_logout_redirect_uri, sem id_token_hint
    K-->>B: Confirmação ou 302 para o post logout redirect URI registrado
```

A aplicação só garante o encerramento da **sessão local**. A sessão do Keycloak termina quando o
navegador completa a navegação do passo 4; o provedor pode pedir confirmação à pessoa, porque a
requisição não leva `id_token_hint`. Um `post_logout_redirect_uri` não registrado no client é
recusado pelo Keycloak (`400`, observado no ambiente local).

## Regras e invariantes representadas

- **Nenhum token chega ao JavaScript, a uma URL ou a uma resposta.** ID token e access token ficam
  na sessão do servidor e morrem com ela. Nenhuma resposta da superfície do navegador contém JWT.
- **Cookie de sessão:** `NEXUS_SESSION`, `HttpOnly`, `Secure` (sempre, também em
  `http://localhost`, que navegadores tratam como contexto seguro), `SameSite=Lax`, `Path=/`.
  Inatividade de 30 minutos (`NEXUS_SESSION_IDLE_TIMEOUT`).
- **PKCE (S256), `state` e `nonce`** protegem contra interceptação do código, CSRF no login e
  replay do ID token.
- **Session fixation:** o identificador de sessão muda no momento da autenticação.
- **Identidade antes da sessão:** se o registro da identidade falhar, nenhuma sessão é
  autenticada.
- **CSRF:** cookie `XSRF-TOKEN` (legível por script, `Secure`, `SameSite=Strict`) devolvido no
  header `X-XSRF-TOKEN` em toda mutação; o valor é mascarado a cada resposta.
- **Sem autenticação paralela:** o Nexus não armazena nem valida senhas.
- **A sessão autentica, não autoriza.** Nenhuma organização, membership, papel ou plano é
  atribuído no login; cada requisição tenant-scoped revalida a membership (`ISO-06`).

## Caminhos de falha

| Situação | Resposta |
|---|---|
| `state` divergente, `nonce` divergente, código reutilizado, PKCE errado, ID token de outro emissor ou de outro client, `error` devolvido pelo provedor, subject inválido | `401` `auth.login_failed`, sem o motivo; nenhuma sessão autenticada, nenhuma identidade registrada |
| Keycloak inacessível na troca do código ou nas chaves | `503` `platform.dependency_unavailable`; nenhuma sessão autenticada |
| Banco indisponível no registro da identidade | `503`; nenhuma sessão autenticada |
| Sessão expirada ou id de sessão antigo | `401` `auth.authentication_required` |
| Reutilização do cookie após o logout | `401`: a sessão foi invalidada no servidor |
| Mutação sem token CSRF ou com token de outra sessão | `403` `auth.csrf_rejected`; a sessão continua válida |
| Token Bearer na superfície do navegador, ou sessão na API de integração | `401`: cada superfície só aceita a própria credencial |

## Limites conhecidos

- Limites da sessão (`IAM-06`): 30 min de inatividade e 8 h desde o login, ambos com `401 auth.session_expired` ([sessão do navegador](../../security/BROWSER_SESSION.md)).
- Sessão na memória de uma instância: reiniciar a aplicação encerra as sessões (ADR-004).
- O destino depois do login é a página de início (`/home`): um caminho fixo do catálogo de páginas,
  nunca lido da requisição, então o login não serve de redirecionador aberto. O encaminhamento
  seguinte é feito pela página, no navegador, e só para três caminhos fixos da própria origem,
  escolhidos pelo que a API respondeu. Quem entra para aceitar um convite faz o login em outra
  aba e continua na página do convite, porque o servidor não devolve o navegador ao endereço de
  origem ([interface web](../WEB_FRONTEND.md), seção 3.2).
- Uma falha no retorno do provedor responde `401` ou `503` com uma página própria, que oferece um
  login novo e não diz o motivo ([interface web](../WEB_FRONTEND.md), seção 3.10).
- O realm local registra apenas `http://localhost:8080` como redirect URI.
- Refresh token: não é usado; a sessão da aplicação é a credencial depois do login.

## ADRs relacionados

- [ADR-004 — OIDC, BFF e Resource Server](../../adr/ADR-004-oidc-bff-and-resource-server.md)
  (seção "Decisões de implementação")
- [ADR-010 — Frontend sem framework](../../adr/ADR-010-framework-free-frontend.md)
- [ADR-013 — Funções de lookup](../../adr/ADR-013-lookup-function-ownership.md)
