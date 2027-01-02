# Cadeias de segurança HTTP e revisão de CSRF

> **Summary (EN):** Inventory of the six Spring Security filter chains and the review of the
> CodeQL alerts "Disabled Spring CSRF protection" (`EXT-07`). The chain added with the
> web interface (`WEB-01`) serves the public pages and their files on `GET` and `HEAD` only,
> reads no credential and does not turn CSRF protection off. The chain of the payment provider's
> notifications (`PAY-05`) serves a single `POST` address and exempts only that operation. The three
> stateless chains that do turn the protection off accept no credential the browser sends on its own (cookie, cached Basic or Negotiate credentials,
> client certificate), create no session, and read the bearer token from the `Authorization` header
> only, which a page on another site cannot set without a CORS preflight that is never granted.
> CSRF protection would protect nothing there, and enabling it would create an HTTP session for
> every anonymous state-changing request. The browser chain of the backend-for-frontend (`IAM-02`)
> is the opposite case: it authenticates with a session cookie, so it requires a CSRF token on every
> state-changing request, proven against a real signed-in session. A tripwire fails the build if
> any chain gains a browser credential without CSRF protection. Dismissing the alerts is the
> repository owner's decision.

Código: [`HttpSecurityConfiguration`](../../backend/src/main/java/com/guilhermedosantoss/nexus/bootstrap/security/HttpSecurityConfiguration.java).
Visão gráfica: [diagrama 31](../architecture/diagrams/README.md) e, para o login, [diagrama
38](../architecture/diagrams/README.md). Revisão executada em 2026-12-20 sobre `main` em
`5683e33`; cadeia do navegador acrescentada em 2026-12-21 (`IAM-02`); cadeia das páginas da
interface acrescentada em 2026-12-27 (`WEB-01`, seção 5.3); formato das recusas revisto em
2026-12-29 (`WEB-10`, seção 5.4); cadeia das notificações do provedor acrescentada em 2026-12-30
(`PAY-05`, seção 5.5).

## 1. Inventário das cadeias

| Atributo | `managementSecurityFilterChain` | `integrationApiSecurityFilterChain` | `browserSecurityFilterChain` | `staticPagesSecurityFilterChain` | `providerNotificationSecurityFilterChain` | `defaultSecurityFilterChain` |
|---|---|---|---|---|---|---|
| Ordem | 1 | 2 | 3 | 4 | 5 | 6 |
| Request matcher | `/actuator/**` | `/api/v1/**` | `/app/**`, `/oauth2/authorization/**`, `/login/oauth2/code/**` | `GET` e `HEAD` de cada página do catálogo (`StaticPage`), pelo endereço exato, e de `/assets/**` | Só `POST /webhooks/payments/pagbank` | Qualquer outra rota, inclusive o resto de `/webhooks/**` |
| Endpoints atendidos | `GET /actuator/health`, `/health/liveness`, `/health/readiness` | API de integração M2M: só as operações declaradas em `IntegrationRouteCatalog`, cada uma com um scope. Em produção, as quatro leituras `GET` de projetos e tarefas (`API-07`), cada uma com a organização tirada do vínculo ativo do service principal, conferido a cada requisição (`IAM-05`) | Início do login, retorno do provedor, `GET /app/api/v1/session`, `POST /app/logout` | As páginas da interface (`StaticPage`) e os arquivos que elas carregam (`WEB-01`). Documentos públicos e sem dados: tudo o que uma página mostra vem de `/app/api/v1` | `POST /webhooks/payments/pagbank` (`PAY-05`). Qualquer outro método ou endereço nem entra na cadeia | Nenhum. Reservado: documentação da API |
| Autenticação | Nenhuma | OAuth2 Resource Server: JWT Bearer validado por assinatura, `exp`/`nbf`, `iss` e `aud`; autorização por scope exato (`projects:read`, `tasks:read`) e negação por padrão (`IAM-03`) | OAuth2 Login (OIDC): Authorization Code com PKCE S256, `state` e `nonce`; ID token validado por assinatura, `iss`, `aud`, `azp`, expiração e `nonce`; identidade registrada antes de a sessão existir | Nenhuma; a cadeia não lê credencial alguma | Nenhuma na cadeia. Quem prova a origem é o endpoint, sobre os bytes do corpo, por um só dos dois mecanismos oficiais do provedor, o que a instalação escolheu ([pagamentos](../architecture/PAYMENTS.md), seção 4.8) | Nenhuma |
| Política de sessão | `STATELESS` | `STATELESS` | `IF_REQUIRED`; id trocado no login; inatividade de 30 min | `STATELESS`; uma página pedida não cria nem renova sessão | `STATELESS` | `STATELESS` |
| Credenciais aceitas | Nenhuma | Somente `Authorization: Bearer <JWT>` no cabeçalho. Token em corpo de formulário ou em query string é ignorado (padrão do Spring Security, provado por teste) | Somente o cookie `NEXUS_SESSION`; Bearer é ignorado | Nenhuma: o cookie de sessão que o navegador envia junto é ignorado, e a resposta é a mesma com ou sem ele | Nenhuma que um navegador guarde: só o cabeçalho do mecanismo em vigor (`x-authenticity-token` ou `x-payload-signature`), calculado sobre aquele corpo | Nenhuma |
| Cookies | Não emite, não lê | Não emite, não lê | `NEXUS_SESSION` (`HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/`) e `XSRF-TOKEN` (legível por script, `Secure`, `SameSite=Strict`) | Não emite, não lê | Não emite, não lê | Não emite, não lê |
| CSRF | `csrf(AbstractHttpConfigurer::disable)` | `csrf(AbstractHttpConfigurer::disable)` | **Habilitado** (`csrf.spa()`): token no header `X-XSRF-TOKEN` em toda mutação; ausente ou errado `403` `auth.csrf_rejected` | Padrão do framework, sem chamada de desligamento: a cadeia só recebe `GET` e `HEAD`, que o filtro nunca confere; nenhuma mutação chega a ela | Filtro ligado, com uma dispensa: `csrf.ignoringRequestMatchers` da única operação da cadeia (seção 5.5) | `csrf(AbstractHttpConfigurer::disable)` |
| Requisição anônima | Probes: `200`. Demais rotas e métodos: `401` `auth.authentication_required` | `401` `auth.authentication_required` com `WWW-Authenticate: Bearer` | `GET`: `401` `auth.authentication_required`, sem redirecionamento e sem sessão. Mutação: `403` `auth.csrf_rejected` | Página: `200` com `Cache-Control: no-cache` e `ETag`. Arquivo: `200` imutável por um ano. Arquivo inexistente: `404` `request.route_not_found`. Outros métodos nem entram na cadeia: caem na última e recebem `401` | Sem prova: `401` `auth.authentication_required`, igual ao de uma rota que não existe. Com prova: `204`. Evento posterior à venda: a mesma regra, e sem efeito nos dois casos | `401` `auth.authentication_required` |
| Requisição autenticada | Não se aplica | Token válido com o scope da operação declarada segue para o controller; sem o scope, ou operação não declarada: `403` `auth.access_denied` com `Bearer error="insufficient_scope"`; token inválido `401` `auth.invalid_token`; provedor sem chave utilizável `503` (`SEC-06`) | Sessão válida segue para o controller. Login recusado `401` `auth.login_failed`; provedor inacessível no login `503` | Igual à anônima, byte a byte | Não se aplica: Bearer e cookie são ignorados | Não se aplica: nenhuma credencial é reconhecida |
| Limitação de taxa (`SEC-02`, ADR-019) | Endereço antes da autenticação; anônimo por endereço depois | Endereço **antes** da validação do token (limita a verificação de tokens forjados); service principal depois | Endereço; pessoa por issuer e subject; início de login, criação de organização, criação e aceite de convite com limites próprios | Só o limite por endereço (100 req/s, rajada de 200); o orçamento de anônimos (120/min) não é cobrado, porque uma visita pede vários arquivos de uma vez | Endereço; anônimo por endereço | Endereço; anônimo por endereço |
| Headers (`SEC-02`) | CSP de API, `Referrer-Policy: no-referrer`, `Cross-Origin-Resource-Policy: same-origin`, além dos padrões | Idem | Idem | CSP de documento (`PageResponseHeaders`): `default-src 'none'`, scripts, estilos e fontes só da própria origem, sem inline; `/checkout` libera também o arquivo da biblioteca de cartões, quando o provedor em uso precisa dela (`GOV-20`), e com o débito ligado a política dessa página só relata (`PAY-09`, `GOV-22`); `Referrer-Policy` e `Cross-Origin-Resource-Policy` iguais às demais | Idem | Idem |
| Por que a escolha de CSRF está correta | Só há `GET` permitido, sem efeito colateral; nenhuma credencial | Nenhuma credencial automática; o cabeçalho `Authorization` exige preflight CORS, nunca concedido | O cookie de sessão é credencial automática: sem o token, um site terceiro poderia agir em nome da vítima | Só métodos seguros, nenhum efeito colateral e nenhuma credencial: não há o que forjar | O remetente é um servidor. O que a requisição precisa trazer é calculado com um segredo do provedor sobre o próprio corpo: um navegador não tem como anexá-lo, e quem o tem não precisa de um | Tudo é negado antes de qualquer handler |

Endpoints administrativos não existem e não têm cadeia.

O limite de corpo (64 KB, `413`) vale antes de qualquer cadeia, num filtro do servlet
(`RequestBodyLimitFilter`). Limites, chaves e justificativas: [proteção da borda
HTTP](RATE_LIMITING.md).

## 2. O que uma falsificação entre sites precisaria

Uma requisição forjada parte do navegador da vítima, a partir de uma página de outro site. Ela só
autentica se carregar uma credencial que o **navegador** anexa sozinho:

| Ingrediente | Situação nas cadeias stateless | Prova |
|---|---|---|
| Cookie de sessão da aplicação | Só a cadeia do navegador cria sessão; as outras nunca criam sessão nem cookie, nem em requisição autenticada. Na cadeia do navegador, uma mutação com o cookie verdadeiro de uma pessoa autenticada e sem o token é recusada, e a sessão continua válida | `anAuthenticatedRequestCreatesNoSession`; `aSignedInSessionCannotBeRiddenByAForgedRequest`; asserções de `Set-Cookie` em `HttpSecurityIntegrationTest` |
| Cookie de outro serviço do mesmo host | No ambiente local o Keycloak (porta 8081) define cookies que o navegador também envia para a porta 8080, porque cookies não são isolados por porta. Nenhuma cadeia os lê | `browserAttachedCredentialsAuthenticateNobody` com `JSESSIONID`, `SESSION`, `KEYCLOAK_SESSION` e `AUTH_SESSION_ID`, nas três cadeias |
| Credencial HTTP Basic ou Negotiate em cache | Nenhuma cadeia configura `httpBasic`, Digest ou Negotiate | Mesmo teste, com `Authorization: Basic` e `Authorization: Negotiate` |
| Certificado de cliente | Não há TLS na aplicação nem filtro de pré-autenticação | Tripwire (seção 4) |
| Token Bearer enviado por formulário | O token só é lido do cabeçalho | `aValidTokenOutsideTheAuthorizationHeaderIsIgnored`, com token **válido** em corpo e em query |
| Cabeçalho `Authorization` por script de outro site | Exige preflight; nenhuma origem é autorizada (sem configuração CORS) | `aCrossOriginPreflightIsNotGranted` |

Conclusão: nas cadeias stateless, nada que um site terceiro consiga fazer o navegador enviar
autentica alguém, e a proteção CSRF não teria o que proteger. Na cadeia do navegador o cookie de
sessão é exatamente esse ingrediente, e por isso a proteção está ligada.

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
| Habilitar CSRF nas cadeias stateless | Sessão por `POST` anônimo e quebra dos clientes M2M (acima) e das notificações do provedor, que também não tem como obter o token |
| Atender um prefixo inteiro e dispensar só uma operação dele | Todo `POST` anônimo aos outros endereços do prefixo criaria uma sessão. Por isso a cadeia das notificações atende só a operação que dispensa (seção 5.5) |
| Habilitar CSRF só onde há cookie (`requireCsrfProtectionMatcher` por cabeçalho `Cookie`) | Nenhuma cadeia lê cookie; a regra mudaria o código só para silenciar o scanner, sem reduzir risco |
| Excluir a consulta do CodeQL ou suprimir no código | Esconderia o alerta também para a futura cadeia do BFF, onde ele seria legítimo |
| **Manter desabilitado, provar por teste e travar a regressão** | **Adotada** nas três cadeias em que nenhuma alteração existe ou em que o cliente é uma máquina com Bearer |

## 4. Tripwire e cadeia do BFF

O teste `everyChainThatAcceptsBrowserCredentialsHasCsrfProtection` percorre os filtros de cada
cadeia carregada e falha se alguma tiver um mecanismo de credencial do navegador sem `CsrfFilter`:
login por formulário ou redirecionamento (`AbstractAuthenticationProcessingFilter`: form login,
OAuth2 Login, SAML), Basic, Digest, remember-me ou pré-autenticação (certificado de cliente).

- Verificado por mutação em 2026-12-20: com `httpBasic` acrescentado de propósito à cadeia da API,
  o teste falhou; o arquivo foi restaurado byte a byte.
- `BrowserCredentialFiltersTest` prova que a detecção reconhece Basic e form login sem CSRF e
  aceita a mesma cadeia com `CsrfFilter`.

A cadeia do BFF entrou no `IAM-02` em cadeia própria, com CSRF habilitado, sem alterar as três
cadeias stateless. O tripwire passou a exigir também o lado positivo: exatamente uma cadeia tem
`OAuth2LoginAuthenticationFilter`, e ela tem `CsrfFilter`. Provas da cadeia do navegador:

| Garantia | Teste |
|---|---|
| Na cadeia das notificações, só a operação do provedor é dispensada da conferência | `onlyTheNotificationOfTheProviderIsExemptFromTheCsrfCheck` |
| Mutação forjada com cookies ambientes é recusada sem criar sessão | `aForgedStateChangingRequestToTheBrowserSurfaceIsRefusedWithoutCreatingASession` |
| Mutação com a sessão verdadeira da vítima, sem token ou com o token de outra sessão, é recusada e a sessão continua válida | `aSignedInSessionCannotBeRiddenByAForgedRequest` |
| Logout exige o token; com ele, encerra a sessão local e o id antigo não autentica mais | `logoutRequiresTheCsrfTokenAndEndsTheLocalSessionOnly` |
| Atributos dos cookies de sessão e de CSRF | `theSessionCookieIsHttpOnlySecureAndSameSiteLax`, `theCsrfCookieIsReadableByScriptsButSecureAndStrict` |
| Token Bearer não abre a superfície do navegador; sessão não abre a API de integração | `aBearerTokenDoesNotOpenTheBrowserSurface`, `aBrowserSessionDoesNotOpenTheIntegrationApi` |
| Jornada real com o Keycloak (login, sessão, CSRF, logout) | `scripts/smoke-test.sh`, seção "Browser login" |

Limites da sessão (`IAM-06`): 30 min de inatividade (`NEXUS_SESSION_IDLE_TIMEOUT`) e 8 h desde o
login (`NEXUS_SESSION_ABSOLUTE_TIMEOUT`, aprovado no `GOV-31`), aplicados por
`BrowserSessionLifetimeFilter` antes do CSRF ([sessão do navegador](BROWSER_SESSION.md)). A sessão
fica na memória de uma instância (ADR-004, "Sessão no P0").

## 5. Alertas do CodeQL

- **Origem:** check `CodeQL` do [PR 1](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/1),
  reprovado com 3 alertas altos "Disabled Spring CSRF protection" nas três chamadas
  `csrf(AbstractHttpConfigurer::disable)`, quando o arquivo ainda estava no pacote
  `io.github.guilhermedosantoss`. As três chamadas continuam presentes, hoje no pacote
  `com.guilhermedosantoss.nexus`; uma quarta entrou com a cadeia das notificações do provedor
  (`PAY-05`, seção 5.5).
- **Estado dos alertas:** não lido. A API de code scanning responde HTTP 403 para a integração
  desta sessão; não é possível afirmar quantos alertas existem nem em quais branches.
- **Tratamento aplicado:** nenhuma supressão, nenhuma alteração do scanner, nenhuma mudança de
  código para contornar a consulta. A justificativa técnica e os testes estão neste documento.
- **Revisão de 2026-12-21, com a cadeia do navegador:** as três chamadas
  `csrf(AbstractHttpConfigurer::disable)` continuam exatamente nas três cadeias stateless
  (`managementSecurityFilterChain`, `integrationApiSecurityFilterChain` e
  `defaultSecurityFilterChain`); a cadeia do BFF usa `csrf.spa()` e não gera o alerta. A conclusão
  da seção 2 continua valendo para as três: nenhuma aceita cookie, Basic, Negotiate ou certificado,
  e o tripwire e os testes de CSRF da sessão real (seção 4) passam. A API de code scanning responde
  `403` a esta integração: número, estado e commit de cada alerta não puderam ser lidos, e um
  workflow `CodeQL` verde não prova que não há alerta aberto. Texto recomendado para a triagem
  individual de cada um dos três: "Won't fix — cadeia stateless sem cookie nem credencial
  automática do navegador; a única cadeia com sessão (BFF) tem CSRF habilitado. Evidência:
  docs/security/HTTP_SECURITY_CHAINS.md e CrossSiteRequestExposureIntegrationTest"
- **Revisão de 2026-12-21, com os scopes da API de integração (`IAM-03`):** a cadeia
  `integrationApiSecurityFilterChain` passou a negar por padrão e a exigir scope exato; continua
  sem sessão, sem cookie e aceitando credencial só no cabeçalho `Authorization`. As três chamadas
  `csrf(AbstractHttpConfigurer::disable)` estão em `HttpSecurityConfiguration.java`, linhas 115
  (`managementSecurityFilterChain`), 164 (`integrationApiSecurityFilterChain`) e 264
  (`defaultSecurityFilterChain`). A cadeia do BFF segue com `csrf.spa()`, o tripwire
  (`everyChainThatAcceptsBrowserCredentialsHasCsrfProtection`) e os testes de CSRF da sessão real
  passam, e o smoke test prova contra o Keycloak real que um Bearer não autentica a superfície do
  navegador. A API de code scanning continua respondendo `403` a esta integração (consultado em
  2026-12-21): identificador, estado e severidade de cada alerta não puderam ser lidos.
- **Texto de triagem por alerta**, para o responsável aplicar na aba Security (motivo **Won't
  fix**), um por chamada:
  - `managementSecurityFilterChain` (linha 115): "Cadeia de /actuator/**: só GET dos probes de
    saúde é permitido, sem sessão, sem cookie e sem credencial; nenhuma mutação existe para
    proteger. Evidência: docs/security/HTTP_SECURITY_CHAINS.md, CrossSiteRequestExposureIntegrationTest."
  - `integrationApiSecurityFilterChain` (linha 164): "API M2M stateless: aceita só JWT no
    cabeçalho Authorization (Client Credentials), que nenhum navegador envia sozinho; sem sessão e
    sem cookie; CORS não concedido. Evidência: HTTP_SECURITY_CHAINS.md,
    CrossSiteRequestExposureIntegrationTest, IntegrationScopeAuthorizationIntegrationTest."
  - `defaultSecurityFilterChain` (linha 264): "Cadeia catch-all que nega toda requisição antes de
    qualquer handler; sem sessão e sem credencial. Evidência: HTTP_SECURITY_CHAINS.md,
    HttpSecurityIntegrationTest."
- **Decisão pendente do responsável (`EXT-07`):** dispensar os alertas na aba Security com o
  motivo **Won't fix** (o alerta é tecnicamente correto, mas a configuração é intencional) e um
  comentário como: "Cadeias stateless, sem cookie e sem credencial automática do navegador;
  evidência em docs/security/HTTP_SECURITY_CHAINS.md e CrossSiteRequestExposureIntegrationTest.
  Reavaliar quando a cadeia do BFF (IAM-02) existir." Depois que `main` virar o branch padrão,
  a análise de `main` pode reabrir os mesmos alertas no novo caminho; a dispensa vale por alerta.

### 5.3 Revisão de 2026-12-27, com a cadeia das páginas (`WEB-01`)

A interface entrou com uma cadeia própria, `staticPagesSecurityFilterChain`, de ordem 4; a cadeia
que nega tudo passou à ordem 5. O que foi conferido no código e por teste:

- **Nenhuma chamada nova de desligamento de CSRF.** As três continuam em
  `HttpSecurityConfiguration.java`, agora nas linhas 161 (`managementSecurityFilterChain`), 218
  (`integrationApiSecurityFilterChain`) e 416 (`defaultSecurityFilterChain`). A cadeia das páginas
  deixa o CSRF no padrão do framework: como o matcher só aceita `GET` e `HEAD`, o filtro nunca tem
  o que conferir, e nenhuma mutação chega a ela (`POST`, `PUT`, `PATCH`, `DELETE` e `OPTIONS` nos
  mesmos endereços respondem `401` pela última cadeia, `StaticPageDeliveryIntegrationTest`).
- **Nenhuma credencial.** A cadeia não configura login, Basic, remember-me nem certificado; o
  tripwire percorre as cinco cadeias e continua exigindo `CsrfFilter` onde houver credencial de
  navegador (`CrossSiteRequestExposureIntegrationTest`, que passou a esperar cinco cadeias).
- **A página não é uma porta lateral para a sessão.** Pedir uma página não cria sessão, não emite
  cookie e não renova a sessão existente: uma sessão com 29 minutos de inatividade expira aos 30
  mesmo que a pessoa tenha recarregado a página nesse intervalo
  (`aPageRequestDoesNotRenewASession`).
- **O catálogo é fechado.** Só os endereços de `StaticPage` e `/assets/**` entram na cadeia; nome de
  arquivo do build (`/index.html`), página fora do catálogo e sete grafias de travessia de
  diretório são recusados (`401` ou `400`), comprovado também por mutação: com o matcher aceitando
  qualquer caminho, 20 testes falham.

A conclusão das seções 5.1 e 5.2 sobre os três alertas não muda; só as linhas.

### 5.4 Páginas de erro para quem navega (`WEB-10`, 2026-12-29)

Quem abre no navegador um endereço que não pode ser atendido recebe uma página, e não o JSON
([catálogo de erros](../api/ERROR_CATALOG.md), seção 1). Nenhuma cadeia, matcher ou regra de
autorização mudou: a recusa já aconteceu quando o formato é escolhido. O que foi conferido por teste:

- **O status não muda.** Um endereço que não existe continua respondendo `401`, igual a um protegido,
  com a mesma página: o corpo não serve para descobrir rotas.
- **As APIs respondem só JSON**, a qualquer `Accept` (`/app`, `/api`, `/actuator` e tudo abaixo), e
  toda alteração recusada também, seja por uma cadeia, seja pelo firewall. No segundo caso o container
  apresenta a requisição como `GET` ao montar o erro; o método considerado é o que o cliente enviou
  (`OriginalRequest`).
- **A página sai com uma política de conteúdo só, a dos documentos.** Duas seriam aplicadas juntas, e
  a das respostas JSON impediria o estilo. A página não tem script.
- **Nada da requisição é escrito na página**, exceto o identificador de correlação, que tem alfabeto
  restrito na entrada (`CorrelationIdFilter`) e é escapado na saída.

**Defeito encontrado e corrigido.** Duas recusas saíam sem nenhum cabeçalho de segurança, em JSON
inclusive, embora o código afirmasse o contrário: a do firewall HTTP (um `;` no caminho, por exemplo)
e a do corpo declarado acima do limite (`413`). As duas acontecem antes de haver cadeia escolhida, e é
a cadeia que escreve os cabeçalhos. Agora os dois pontos em que um erro começa a ser montado
(`ContainerErrorController` e `ProblemTranslationFilter`) escrevem os que faltam, sem tocar nos que
uma cadeia já escreveu, então um filtro novo que recuse antes das cadeias também fica coberto
(`ContainerLevelRejectionIntegrationTest`, `RequestBodyLimitHttpIntegrationTest`). O corpo era o
documento de erro, sem dado algum da requisição além do caminho.

### 5.5 Cadeia das notificações do provedor (`PAY-05`, 2026-12-30)

`providerNotificationSecurityFilterChain` entrou com a ordem 5; a que nega tudo passou à 6. Na primeira versão ela repetia
o desligamento de CSRF das outras cadeias sem sessão, e o CodeQL abriu um quarto alerta, o de número 13.

**O alerta não foi tomado por falso positivo.** As duas revisões dele, pedidas pelo responsável, mudaram o código três vezes:

| Achado | Correção |
|---|---|
| **A exceção de CSRF era maior do que o necessário.** Valia para a cadeia inteira, `/webhooks/**` em qualquer método, quando só um `POST` de um endereço precisa dela | A cadeia atende só essa operação, e o filtro de CSRF fica ligado nela com essa única dispensa (`ignoringRequestMatchers`, o mecanismo do framework para isso). O resto de `/webhooks` cai na cadeia que nega tudo |
| **A prova era permissiva.** Valia qualquer um dos dois mecanismos cuja credencial existisse. O token da conta, que o adapter vai precisar para chamar o provedor, ligaria sozinho o mais fraco | A instalação nomeia um, e o outro não prova nada (`PagBankAuthenticityTest`, `PaymentProviderSelectionTest`) |
| **A mensagem posterior à venda recebia `204` sem prova.** Não tinha efeito, mas era uma exceção à regra | Recebe `401` como as outras (`PagBankNotificationControllerTest`) |

**O que a redução do alcance muda, e o que não muda.** Não é ela que protege o endpoint: uma requisição forjada de outro site
continua chegando a ele sem token de CSRF, e continua recusada porque não traz a prova. O que ela evita é o próximo erro:
uma operação acrescentada a esta cadeia por engano nasce negada e com a conferência de CSRF, e não aberta. As duas partes
andam juntas. Com o filtro ligado em `/webhooks/**`, cada `POST` anônimo a um endereço vizinho criaria uma sessão HTTP, o
custo descrito na seção 3.

O CodeQL aponta a chamada que desliga a proteção, e essa chamada deixou de existir aqui. Na análise do commit corrigido
(`23cc1b9`, 2026-12-30) o resultado foi "No new alerts in code changed by this pull request", sem supressão, exclusão de
consulta ou mudança no scanner. **Isso não quer dizer que a dispensa acabou:** ela continua para uma operação, e a
justificativa dela é esta seção.

O que foi conferido no código e por teste:

- **Só uma operação é dispensada.** O teste acha a cadeia que atende a notificação, confere que ela não atende nenhum dos
  sete vizinhos e entrega ao filtro de CSRF dela as mesmas requisições: a notificação passa sem criar sessão, e as outras
  param com `403` (`onlyTheNotificationOfTheProviderIsExemptFromTheCsrfCheck`). Cinco mutações, todas detectadas: cadeia de
  volta a `/webhooks/**`, CSRF desligado de novo, dispensa para `/webhooks/**`, nenhuma dispensa e qualquer método.
- **Nada que um navegador anexe sozinho autentica.** A cadeia não lê cookie, Basic, Negotiate, certificado nem Bearer. O
  tripwire percorre as seis cadeias (`CrossSiteRequestExposureIntegrationTest`).
- **Uma sessão autenticada não dá autoridade.** Com a sessão real de um Proprietário, que lê aquele pagamento, e com o token
  de CSRF dela, a notificação recebe `401` e nada é gravado; com um Bearer válido da API, também. A sessão continua
  válida depois (`PagBankNotificationHttpIntegrationTest`).
- **O navegador continua protegido.** As mutações sob `/app/**` exigem o token de CSRF, na cadeia de ordem 3, que esta
  entrega não tocou.
- **Uma requisição forjada de outro site chega ao endpoint e é recusada nele**, porque não tem como calcular a prova sobre
  o corpo. `401`, sem dizer o que faltou, e sem procurar pagamento algum
  (`PagBankNotificationHttpIntegrationTest`).
- **Só um endereço e um método.** As nove combinações vizinhas testadas por HTTP são recusadas como uma rota que não existe,
  sem criar sessão.
- **Nada é aceito sem prova.** A mensagem posterior à venda, que o provedor envia sem mecanismo documentado de
  autenticidade, é contada e registrada mesmo recusada, para uma pessoa olhar o painel. Não há outro efeito.
- **O corpo é limitado a 64 KB** antes de ser lido, de qualquer tipo, e nenhum dado dele nem o valor de um header vai para
  o log.

**Risco residual.** O mecanismo da API de Pedidos é um resumo com segredo compartilhado: quem obtiver o token da conta forja
uma notificação. O efeito é uma consulta a mais ao provedor, porque a mensagem nunca confirma um pagamento. Se um dia a
cadeia passar a ler cookie ou outra credencial do navegador, a dispensa deixa de se justificar.

As chamadas que desligam a proteção voltaram a ser três, nas linhas 176 (`managementSecurityFilterChain`), 234
(`integrationApiSecurityFilterChain`) e 479 (`defaultSecurityFilterChain`) de `HttpSecurityConfiguration.java`. A conclusão
sobre elas não muda. Nelas a mesma redução não cabe: nenhuma operação de alteração existe para continuar protegida, e o
filtro ligado criaria uma sessão a cada `POST` anônimo recusado.

### 5.2 Revisão de 2026-12-26 (`EXT-07`), sobre a `main` em `0c24a6f`

Revisão refeita no código atual, alerta por alerta, sem reaproveitar a conclusão anterior.

**As três chamadas, hoje.** `csrf(AbstractHttpConfigurer::disable)` está em
`HttpSecurityConfiguration.java` nas linhas 150 (`managementSecurityFilterChain`), 207
(`integrationApiSecurityFilterChain`) e 355 (`defaultSecurityFilterChain`). As três cadeias
continuam `STATELESS` e não configuram login por formulário, Basic, remember-me nem certificado. A
cadeia do BFF (linha 321) usa `csrf.spa()` com o cookie `XSRF-TOKEN` `Secure` e `SameSite=Strict`.

**O que mudou desde 2026-12-23, conferido:**

- As 15 operações de mutação do contrato estão todas sob `/app/**`, na cadeia do BFF com CSRF, sem
  exceção (consulta sobre `openapi/nexus-api.yaml`): projetos, participantes, tarefas e convites
  entraram depois e seguem a regra.
- A API de integração deixou de ter catálogo vazio. Hoje tem 4 operações, todas `GET` de leitura
  (`API-07`), nenhuma que altere estado.
- A [campanha adversarial](ADVERSARIAL_CAMPAIGN.md) provou contra a pilha real e o Keycloak:
  - o cookie de sessão não autentica a API de integração (ADV-19);
  - um Bearer não autentica o BFF (ADV-20);
  - mutação sem CSRF ou com o CSRF de outra sessão é recusada (ADV-24, ADV-25);
  - preflight de outra origem não recebe CORS (ADV-26).

**Conclusão por alerta:** os três continuam sem vulnerabilidade no contexto atual. O texto de
triagem da seção 5 vale, com as linhas novas:

| Alerta | Linha | Motivo na aba Security | Comentário |
|---|---|---|---|
| `managementSecurityFilterChain` | 150 | **Won't fix** | "Cadeia de /actuator/**: só GET dos probes, sem sessão, sem cookie e sem credencial; nenhuma mutação existe. Evidência: docs/security/HTTP_SECURITY_CHAINS.md, seção 5.2." |
| `integrationApiSecurityFilterChain` | 207 | **Won't fix** | "API M2M stateless: só JWT no cabeçalho Authorization; 4 operações GET; sem sessão, sem cookie, sem CORS. Evidência: HTTP_SECURITY_CHAINS.md 5.2, ADVERSARIAL_CAMPAIGN.md ADV-19/20." |
| `defaultSecurityFilterChain` | 355 | **Won't fix** | "Cadeia catch-all que nega toda requisição; sem sessão e sem credencial. Evidência: HTTP_SECURITY_CHAINS.md 5.2, HttpSecurityIntegrationTest." |

A API de code scanning continua respondendo `403` a esta integração (consultada em 2026-12-26).
Número, identificador e estado de cada alerta só são legíveis pelo responsável, na aba Security.

### 5.1 Revisão de 2026-12-23 (`EXT-07`), refeita do zero

Revisão sobre a `main` em `8a4881f`, sem reaproveitar a conclusão anterior: as cadeias foram
relidas no código e cada rota acrescentada desde a análise original foi conferida.

**Configuração atual.** As quatro cadeias continuam as da seção 1, na mesma ordem e com os mesmos
matchers. CORS não é configurado (nenhum `CorsFilter`, nenhuma origem liberada): uma página de outro
site não consegue um preflight concedido para enviar `Authorization` nem `X-XSRF-TOKEN`.
`RequestCache` desligado nas quatro. A API de integração tem catálogo de rotas vazio em produção
(`IntegrationRouteCatalog.production()`): todo token, com qualquer scope, recebe `403` até o `IAM-05`.

**Rotas de mutação acrescentadas depois da análise original**, todas na cadeia do BFF (`/app/**`),
com CSRF exigido e provado por teste de regressão:

| Rota | Capacidade | Prova de CSRF |
|---|---|---|
| `POST /app/api/v1/organizations` | Provisionamento (`ORG-02`) | `OrganizationProvisioningHttpIntegrationTest` (`auth.csrf_rejected`) |
| `PATCH /app/api/v1/organizations/{tenantId}` | Nome da organização (`ORG-03`) | `OrganizationWorkspaceHttpIntegrationTest` |
| `PATCH` e `DELETE /app/api/v1/organizations/{tenantId}/members/{identityId}` | Papel e remoção (`ACC-02`) | `MemberHttpIntegrationTest` |
| `POST /app/logout` | Encerramento da sessão (`IAM-02`) | `logoutRequiresTheCsrfTokenAndEndsTheLocalSessionOnly` |

Os convites (`ACC-03`) entrarão na mesma cadeia, com o mesmo tipo de prova.

**Separação de credenciais**, conferida: Bearer não autentica a superfície do navegador
(`aBearerTokenDoesNotOpenTheBrowserSurface`); a sessão do navegador não autentica a API de
integração (`aBrowserSessionDoesNotOpenTheIntegrationApi`); o tripwire
`everyChainThatAcceptsBrowserCredentialsHasCsrfProtection` continua no build. Nenhuma rota
administrativa existe; `/actuator/**` só responde aos três probes de saúde.

**API de code scanning:** `GET /repos/{owner}/{repo}/code-scanning/alerts` respondeu `403 Resource
not accessible by integration` em 2026-12-23. Identificador, estado e commit dos alertas **não foram
lidos**; a lista abaixo é a dos alertas conhecidos pela origem (PR 1) e não afirma que estejam
abertos, fechados ou que não existam outros.

| Alerta conhecido | Arquivo e linha (`8a4881f`) | Cadeia | Autenticação | Impacto de CSRF | Evidência | Recomendação |
|---|---|---|---|---|---|---|
| "Disabled Spring CSRF protection" | `HttpSecurityConfiguration.java`, linha 115 | `managementSecurityFilterChain` (`/actuator/**`) | Nenhuma | Nenhum: só `GET` dos probes; o resto é negado; sem sessão e sem cookie | `HttpSecurityIntegrationTest`, `CrossSiteRequestExposureIntegrationTest` | Encerrar como **Won't fix** |
| "Disabled Spring CSRF protection" | Mesma classe, linha 164 | `integrationApiSecurityFilterChain` (`/api/v1/**`) | JWT só no cabeçalho `Authorization` | Nenhum: o navegador não envia esse cabeçalho sozinho; sem sessão, sem cookie, sem CORS | `CrossSiteRequestExposureIntegrationTest`, `IntegrationScopeAuthorizationIntegrationTest`, smoke | Encerrar como **Won't fix**; reavaliar no `IAM-05` (continua stateless) |
| "Disabled Spring CSRF protection" | Mesma classe, linha 264 | `defaultSecurityFilterChain` (demais rotas) | Nenhuma | Nenhum: tudo é negado antes de qualquer handler | `HttpSecurityIntegrationTest` | Encerrar como **Won't fix** |

**Conclusão:** nenhuma vulnerabilidade encontrada; nenhuma correção de código necessária. O
encerramento dos alertas é decisão do responsável, alerta por alerta, com o texto da seção 5. Não
houve supressão, exclusão de consulta nem alteração do CodeQL.
