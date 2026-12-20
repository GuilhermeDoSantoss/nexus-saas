# Cadeias de segurança HTTP e revisão de CSRF

> **Summary (EN):** Inventory of the three Spring Security filter chains and the review of the
> three CodeQL alerts "Disabled Spring CSRF protection" (`EXT-07`). No chain accepts a credential
> the browser sends on its own (cookie, cached Basic or Negotiate credentials, client certificate),
> no chain creates a session, and the bearer token is read from the `Authorization` header only,
> which a page on another site cannot set without a CORS preflight that is never granted. CSRF
> protection would therefore protect nothing, and enabling it would create an HTTP session for
> every anonymous state-changing request. The alerts are a deliberate design, proven by
> `CrossSiteRequestExposureIntegrationTest`; a tripwire in the same test fails the build if a chain
> gains a browser credential without CSRF protection. Dismissal is the repository owner's decision.

Código: [`HttpSecurityConfiguration`](../../backend/src/main/java/com/guilhermedosantoss/nexus/bootstrap/security/HttpSecurityConfiguration.java).
Visão gráfica: [diagrama 31](../architecture/diagrams/README.md). Revisão executada em 2026-12-20
sobre `main` em `5683e33`.

## 1. Inventário das cadeias

| Atributo | `managementSecurityFilterChain` | `integrationApiSecurityFilterChain` | `defaultSecurityFilterChain` |
|---|---|---|---|
| Ordem | 1 | 2 | 3 |
| Request matcher | `/actuator/**` | `/api/v1/**` | Qualquer outra rota |
| Endpoints atendidos | `GET /actuator/health`, `/health/liveness`, `/health/readiness` | API de integração M2M (nenhuma rota de negócio ainda) | Nenhum. Reservado: BFF e estáticos (`IAM-02`), notificações financeiras (`PAY-05`), documentação da API |
| Autenticação | Nenhuma | OAuth2 Resource Server: JWT Bearer validado por assinatura, `exp`/`nbf`, `iss` e `aud` | Nenhuma |
| Política de sessão | `STATELESS` | `STATELESS` | `STATELESS` |
| Credenciais aceitas | Nenhuma | Somente `Authorization: Bearer <JWT>` no cabeçalho. Token em corpo de formulário ou em query string é ignorado (padrão do Spring Security, provado por teste) | Nenhuma |
| Cookies | Não emite, não lê | Não emite, não lê | Não emite, não lê |
| CSRF | `csrf(AbstractHttpConfigurer::disable)` | `csrf(AbstractHttpConfigurer::disable)` | `csrf(AbstractHttpConfigurer::disable)` |
| Requisição anônima | Probes: `200`. Demais rotas e métodos: `401` `auth.authentication_required` | `401` `auth.authentication_required` com `WWW-Authenticate: Bearer` | `401` `auth.authentication_required` |
| Requisição autenticada | Não se aplica | Token válido segue para o controller; inválido `401` `auth.invalid_token`; provedor sem chave utilizável `503` (`SEC-06`) | Não se aplica: nenhuma credencial é reconhecida |
| Por que CSRF desabilitado não é falha | Só há `GET` permitido, sem efeito colateral; nenhuma credencial | Nenhuma credencial automática; o cabeçalho `Authorization` exige preflight CORS, nunca concedido | Tudo é negado antes de qualquer handler |

As notificações financeiras, quando existirem, terão cadeia própria **sem sessão e sem CSRF**, com
autenticidade verificada pelo mecanismo oficial do provedor
([`guidelines_springboot.md`](../../.junie/guidelines_springboot.md), seção 6). Endpoints
administrativos não existem e não têm cadeia.

## 2. O que uma falsificação entre sites precisaria

Uma requisição forjada parte do navegador da vítima, a partir de uma página de outro site. Ela só
autentica se carregar uma credencial que o **navegador** anexa sozinho:

| Ingrediente | Situação nas cadeias atuais | Prova |
|---|---|---|
| Cookie de sessão da aplicação | A aplicação nunca cria sessão nem cookie, nem em requisição autenticada | `anAuthenticatedRequestCreatesNoSession`; asserções de `Set-Cookie` em `HttpSecurityIntegrationTest` |
| Cookie de outro serviço do mesmo host | No ambiente local o Keycloak (porta 8081) define cookies que o navegador também envia para a porta 8080, porque cookies não são isolados por porta. Nenhuma cadeia os lê | `browserAttachedCredentialsAuthenticateNobody` com `JSESSIONID`, `SESSION`, `KEYCLOAK_SESSION` e `AUTH_SESSION_ID`, nas três cadeias |
| Credencial HTTP Basic ou Negotiate em cache | Nenhuma cadeia configura `httpBasic`, Digest ou Negotiate | Mesmo teste, com `Authorization: Basic` e `Authorization: Negotiate` |
| Certificado de cliente | Não há TLS na aplicação nem filtro de pré-autenticação | Tripwire (seção 4) |
| Token Bearer enviado por formulário | O token só é lido do cabeçalho | `aValidTokenOutsideTheAuthorizationHeaderIsIgnored`, com token **válido** em corpo e em query |
| Cabeçalho `Authorization` por script de outro site | Exige preflight; nenhuma origem é autorizada (sem configuração CORS) | `aCrossOriginPreflightIsNotGranted` |

Conclusão: nas cadeias atuais, nada que um site terceiro consiga fazer o navegador enviar
autentica alguém. A proteção CSRF não teria o que proteger.

## 3. Por que não habilitar CSRF mesmo assim

Habilitar CSRF "por precaução" foi testado durante a fundação e tem custo concreto: com
`SessionCreationPolicy.STATELESS`, o filtro de CSRF ainda cria uma sessão HTTP para guardar o
token em todo `POST` anônimo, respondendo `Set-Cookie: JSESSIONID`
([`STACK.md`](../architecture/STACK.md), seção 4.8). Isso cria estado no servidor para qualquer
chamador sem credencial (vetor de esgotamento de memória) e passaria a emitir exatamente o tipo de
credencial ambiente que torna CSRF possível. Também quebraria todo cliente M2M, que não tem como
obter um token CSRF.

Alternativas avaliadas:

| Alternativa | Por que não |
|---|---|
| Habilitar CSRF nas três cadeias | Sessão por `POST` anônimo e quebra dos clientes M2M (acima) |
| Habilitar CSRF só onde há cookie (`requireCsrfProtectionMatcher` por cabeçalho `Cookie`) | Nenhuma cadeia lê cookie; a regra mudaria o código só para silenciar o scanner, sem reduzir risco |
| Excluir a consulta do CodeQL ou suprimir no código | Esconderia o alerta também para a futura cadeia do BFF, onde ele seria legítimo |
| **Manter desabilitado, provar por teste e travar a regressão** | **Adotada** |

## 4. Tripwire para a cadeia do BFF

O teste `everyChainThatAcceptsBrowserCredentialsHasCsrfProtection` percorre os filtros de cada
cadeia carregada e falha se alguma tiver um mecanismo de credencial do navegador sem `CsrfFilter`:
login por formulário ou redirecionamento (`AbstractAuthenticationProcessingFilter`: form login,
OAuth2 Login, SAML), Basic, Digest, remember-me ou pré-autenticação (certificado de cliente).

- Verificado por mutação em 2026-12-20: com `httpBasic` acrescentado de propósito à cadeia da API,
  o teste falhou; o arquivo foi restaurado byte a byte.
- `BrowserCredentialFiltersTest` prova que a detecção reconhece Basic e form login sem CSRF e
  aceita a mesma cadeia com `CsrfFilter`.

Quando a cadeia do BFF entrar (`IAM-02`), ela **precisa** habilitar CSRF (token por mutação,
`SameSite=Lax`, nenhuma mutação por `GET`), em cadeia própria, sem alterar as três atuais. O
tripwire impede o caminho inverso: reaproveitar uma cadeia sem CSRF para login de navegador.

## 5. Alertas do CodeQL

- **Origem:** check `CodeQL` do [PR 1](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/1),
  reprovado com 3 alertas altos "Disabled Spring CSRF protection" nas três chamadas
  `csrf(AbstractHttpConfigurer::disable)`, quando o arquivo ainda estava no pacote
  `io.github.guilhermedosantoss`. As três chamadas continuam presentes, uma em cada método de
  cadeia da seção 1, hoje no pacote `com.guilhermedosantoss.nexus`.
- **Estado dos alertas:** não lido. A API de code scanning responde HTTP 403 para a integração
  desta sessão; não é possível afirmar quantos alertas existem nem em quais branches.
- **Tratamento aplicado:** nenhuma supressão, nenhuma alteração do scanner, nenhuma mudança de
  código para contornar a consulta. A justificativa técnica e os testes estão neste documento.
- **Decisão pendente do responsável (`EXT-07`):** dispensar os alertas na aba Security com o
  motivo **Won't fix** (o alerta é tecnicamente correto, mas a configuração é intencional) e um
  comentário como: "Cadeias stateless, sem cookie e sem credencial automática do navegador;
  evidência em docs/security/HTTP_SECURITY_CHAINS.md e CrossSiteRequestExposureIntegrationTest.
  Reavaliar quando a cadeia do BFF (IAM-02) existir." Depois que `main` virar o branch padrão,
  a análise de `main` pode reabrir os mesmos alertas no novo caminho; a dispensa vale por alerta.
