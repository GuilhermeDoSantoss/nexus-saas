# Sequência — Autenticação pelo browser (OIDC + PKCE via BFF)

> **Summary (EN):** The browser never handles tokens. The application acts as an OIDC
> confidential client: it runs Authorization Code + PKCE against Keycloak, keeps the tokens
> server-side and gives the browser only an `HttpOnly`, `SameSite=Lax` session cookie.
> Mutations require a CSRF token; logout ends both the local session and the Keycloak session.

Status: Proposta — o BFF (`IAM-02`) não existe. O passo "Resolve ou cria a identidade por
issuer + subject" já tem implementação, `RegisterIdentityUseCase` (`IAM-04`,
[identidade global](../GLOBAL_IDENTITY.md)), que o callback do login chamará.

## 1. Login

```mermaid
sequenceDiagram
    autonumber
    actor U as Pessoa
    participant B as Browser
    participant A as Nexus App - BFF
    participant K as Keycloak

    U->>B: Acessa área autenticada
    B->>A: GET /app/api/v1/session
    A-->>B: 401 Problem Details
    B->>A: GET /oauth2/authorization/keycloak
    Note over A: Gera state, nonce e code_verifier<br/>e guarda na sessão pré-login
    A-->>B: 302 para o authorization endpoint<br/>com state, nonce e code_challenge S256
    B->>K: GET authorization endpoint
    K-->>U: Tela de login do provedor
    U->>K: Credenciais
    K-->>B: 302 para o redirect URI com code e state
    B->>A: GET /login/oauth2/code/keycloak
    A->>A: Valida state contra a sessão pré-login
    A->>K: POST token endpoint<br/>code + code_verifier + autenticação do client
    K-->>A: ID token, access token, refresh token
    A->>A: Valida ID token: assinatura, iss, aud, exp, nonce
    A->>A: Resolve ou cria a identidade por issuer + subject
    Note over A: Rotaciona o identificador de sessão<br/>proteção contra session fixation
    A-->>B: 302 para a aplicação<br/>Set-Cookie de sessão HttpOnly, SameSite=Lax, Secure em HTTPS
    B->>A: GET /app/api/v1/session
    A-->>B: 200 com perfil, organizações autorizadas e token CSRF
```

## 2. Requisição autenticada com mutação

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser
    participant A as Nexus App - BFF

    B->>A: POST /app/api/v1/... com cookie de sessão e header CSRF
    alt Sessão ausente ou expirada
        A-->>B: 401 Problem Details
    else Token CSRF ausente ou inválido
        A-->>B: 403 Problem Details
    else Sessão e CSRF válidos
        A->>A: Autorização e use case
        A-->>B: 2xx
    end
```

## 3. Logout

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser
    participant A as Nexus App - BFF
    participant K as Keycloak

    B->>A: POST /logout com cookie de sessão e header CSRF
    A->>A: Invalida a sessão no servidor e descarta os tokens
    A-->>B: 302 para o end session endpoint<br/>id_token_hint e post_logout_redirect_uri<br/>cookie de sessão removido
    B->>K: GET end session endpoint
    K->>K: Encerra a sessão SSO
    K-->>B: 302 para o post logout redirect URI
    B->>A: GET página pública
    A-->>B: 200 sem sessão
```

## Regras e invariantes representadas

- **Nenhum token chega ao JavaScript.** ID token, access token e refresh token ficam apenas no
  servidor, associados à sessão. Não há JWT em `localStorage`, `sessionStorage` ou cookie
  legível por script.
- **Cookie de sessão:** `HttpOnly`, `SameSite=Lax` e `Secure` em HTTPS. A exceção HTTP do
  desenvolvimento local é explícita, restrita ao profile de desenvolvimento e documentada.
- **PKCE (S256), `state` e `nonce`** protegem contra interceptação do código, CSRF no login e
  replay do ID token.
- **Session fixation:** o identificador de sessão é rotacionado no momento da autenticação.
- **CSRF:** toda mutação pelo BFF exige token CSRF; `GET` não altera estado.
- **Sem autenticação paralela:** o Nexus não armazena nem valida senhas.
- **A sessão autentica, não autoriza.** Organizações listadas em `/session` são informativas;
  cada requisição revalida a membership (ver [authorization](authorization.md)).

## Caminhos de falha

| Situação | Resposta |
|---|---|
| `state` divergente no callback | Autenticação rejeitada; nenhuma sessão criada |
| ID token com assinatura, `iss`, `aud` ou `nonce` inválidos | Autenticação rejeitada |
| Keycloak indisponível no login | Página de erro; nenhuma sessão criada |
| Sessão expirada | `401`; o frontend reinicia o fluxo de login |
| Reutilização de cookie após logout | `401`: a sessão foi invalidada no servidor |
| Mutação sem token CSRF (ataque cross-site) | `403` |

## Pontos a confirmar

- **Entrega do token CSRF ao frontend:** proposta de devolvê-lo em `GET /app/api/v1/session`.
  A alternativa é um cookie dedicado legível por script. A escolha é fixada no ADR-004.
- **Armazenamento da sessão:** memória da instância ou armazenamento compartilhado — decisão do
  ADR-004. Com sessão em memória, reiniciar a aplicação encerra as sessões.
- **Renovação:** política de uso do refresh token e duração da sessão em relação à sessão SSO.
- O `registrationId` `keycloak` nas rotas é o nome proposto para o client registration.

## ADRs relacionados

- [ADR-004 — OIDC, BFF e Resource Server](../../adr/ADR-004-oidc-bff-and-resource-server.md)
- [ADR-010 — Frontend sem framework](../../adr/ADR-010-framework-free-frontend.md)
