# ADR-004 — OAuth2/OIDC com BFF de sessão e Resource Server

- **Status:** Proposto
- **Data:** 2026-12-20
- **Capacidades afetadas:** Identity and Access Management, Web Frontend, API de integração
- **Prioridade:** P0

## Contexto

Dois tipos de cliente consomem o Nexus: pessoas em um navegador e sistemas externos. Tokens
acessíveis ao JavaScript são exfiltráveis por XSS. A plataforma não deve implementar
autenticação própria: senhas, MFA e recuperação de conta pertencem ao provedor de identidade.

## Decisão

Keycloak 26 como provedor de identidade (OIDC). A aplicação expõe duas superfícies com cadeias de
segurança independentes que **delegam aos mesmos use cases**.

*Atualização (`API-07`, 2026-12-26):* a API de integração tem use cases próprios de leitura, porque a
autorização é outra (scope e vínculo do service principal, sem pessoa nem papel). O domínio e a
persistência continuam únicos.

### Browser — BFF em `/app/api/v1`

- Fluxo Authorization Code **com PKCE**, conduzido pelo backend (`oauth2Login`). O client do BFF
  no Keycloak é confidencial; o segredo vem de variável de ambiente.
- Após o login, o navegador mantém apenas um cookie de sessão: `HttpOnly`, `SameSite=Lax` e
  `Secure`. Tokens ficam no servidor, dentro da sessão.
- Rotação do identificador de sessão na autenticação (proteção contra session fixation).
- CSRF obrigatório em toda mutação: o frontend obtém o token e o devolve em header. A forma de
  entrega foi definida no `IAM-02` (seção "Decisões de implementação"). O token CSRF não é
  credencial de autenticação.
- Logout: invalidação da sessão local e logout iniciado pelo RP no Keycloak.

### Integrações — Resource Server em `/api/v1`

- JWT Bearer obtido por Client Credentials. Sem sessão e sem CSRF.
- Validação de assinatura (JWKS do issuer), `exp`, `iss`, `aud` e scopes.
- O **service principal** (client) precisa de vínculo explícito com o tenant, persistido no
  Nexus. Uma claim de tenant no token nunca é suficiente por si só.

### Identidade e autorização

- A identidade global é o par (`iss`, `sub`), registrado em `identities` no primeiro acesso.
- **Papéis e permissões não vêm do token.** A cada requisição, a membership ativa é consultada no
  PostgreSQL. Revogar uma membership tem efeito na requisição seguinte, independentemente da
  duração da sessão ou do token.

### Sessão no P0

Sessão em memória do servlet container, com uma única instância da aplicação.

## Decisões de implementação (`IAM-02`, 2026-12-21)

Pontos que esta decisão deixava em aberto, fechados na implementação com Spring Security 7.1.4 e
provados em teste ([cadeias HTTP](../security/HTTP_SECURITY_CHAINS.md)):

| Ponto | Decisão | Alternativa descartada e por quê |
|---|---|---|
| Entrega do token CSRF | Modo SPA do framework (`csrf.spa()`): cookie `XSRF-TOKEN` legível pelo JavaScript, devolvido no header `X-XSRF-TOKEN`; o valor é mascarado a cada resposta (proteção contra BREACH). Cookie `Secure`, `SameSite=Strict` | Token no corpo do endpoint de sessão: exige que o frontend guarde o valor em memória e o renove manualmente; o cookie é o padrão documentado pelo framework para SPA |
| `Secure` no ambiente local | **Sempre `Secure`**, sem exceção por profile. Navegadores e o curl tratam `http://localhost` como contexto seguro, então o desenvolvimento local funciona; verificado no smoke test | Exceção restrita ao profile `dev`, como previsto antes: uma flag de segurança dependente de profile pode vazar para outro ambiente, e não era necessária |
| PKCE em cliente confidencial | `ClientSettings.requireProofKey(true)`; o framework não aplica PKCE por padrão a clientes confidenciais | Confiar só no segredo do client: um código interceptado seria trocável por quem tiver o segredo |
| Onde ficam os tokens | Na sessão HTTP (`HttpSessionOAuth2AuthorizedClientRepository`), e morrem com ela | Padrão do Spring Boot: mapa em memória indexado pelo nome do usuário, que mantinha os tokens depois do logout e entre sessões |
| Endpoints do provedor | Explícitos, sem descoberta na inicialização: o navegador usa a URL pública e a troca do código usa a rede interna; a aplicação sobe com o provedor fora do ar | Descoberta por `issuer-uri`: exige o provedor disponível na inicialização e não expressa dois endereços |
| Escopo e userinfo | Só `openid`; o endpoint de userinfo não é chamado. *Atualizado:* o login pede também `nexus-display-name` ([ADR-015](ADR-015-display-name-writer.md); o nome é guardado) e `nexus-verified-email` ([ADR-017](ADR-017-invitation-acceptance.md); o e-mail não é guardado) | `profile` e `email`: a plataforma não guarda nome nem e-mail |
| Chaves do ID token | A mesma fonte de chaves limitada da API de integração (`SEC-06`): um só limite de taxa e um só cache | Decoder padrão do framework, com cliente HTTP sem limites |
| Destino depois do login | Fixo (`/home`, a página de início; era `/app/api/v1/session` antes de existir interface), sem request cache | Voltar à URL pedida antes do login: abre redirecionamento aberto |
| Redirect URI | Montada da URL pública configurada (`NEXUS_PUBLIC_BASE_URL`) | `{baseUrl}` do framework, que vem do cabeçalho `Host` da requisição |
| Logout | `POST /app/logout` com CSRF encerra a sessão local e responde `204`. O endereço de logout do provedor, publicado pelo endpoint de sessão, leva `client_id` e `post_logout_redirect_uri` e **nenhum `id_token_hint`**; o navegador navega até ele | Redirecionar ao provedor com `id_token_hint` (padrão do framework): o ID token iria para a URL, o histórico do navegador e os logs de proxy |
| Falha de login | `401 auth.login_failed` para toda recusa, sem o motivo; `503` quando o provedor não pôde ser alcançado. A pessoa lê uma página da interface que oferece um login novo, também sem o motivo (`WEB-10`, [catálogo de erros](../api/ERROR_CATALOG.md), seção 1) | Página de login gerada pelo framework, com o motivo na query string |

## Decisões de implementação (`IAM-01`, `IAM-03`, 2026-12-21)

- **Catálogo de capacidades da API de integração:** `projects:read` e `tasks:read`, os únicos
  scopes de negócio do realm, declarados como *client scopes* opcionais do client de integração.
  Um token só carrega o scope que o client pediu; um scope não atribuído é recusado pelo
  provedor (`invalid_scope`). Nenhum scope de escrita, administração, pagamento ou plano existe:
  entra só com necessidade funcional aprovada e a rota que o usa. Não havia convenção de nome
  anterior; `recurso:ação` foi a convenção aprovada.
- **Realm com privilégio mínimo:** o import declara os *client scopes* do realm (`basic` e os dois
  de leitura), o que substitui o conjunto padrão do Keycloak (`profile`, `email`, `roles`,
  `web-origins`, `acr`, `service_account`). Os dois clients usam `fullScopeAllowed: false`.
  *Atualizado:* o realm declara também `nexus-display-name` e `nexus-verified-email`, só para o login.
  Medido no Keycloak real antes da mudança: o token M2M carregava a audiência `account` com os
  papéis `manage-account` e `view-profile`, papéis de realm e o IP do cliente. Depois: só `iss`,
  `sub`, `aud` (`nexus-api`), `azp`, `scope`, `typ`, `iat`, `exp` e `jti`.
- **Autorização na borda:** a cadeia `/api/v1/**` aplica uma lista fechada de operações
  (`IntegrationRouteCatalog`); cada uma exige exatamente um scope, e o que não está na lista é
  negado (`403`, `insufficient_scope`). O scope diz o que o client pode fazer, nunca em qual
  organização: esta vem do vínculo do service principal (`IAM-05`). Desde o `API-07` a produção
  declara as quatro leituras de projetos e tarefas (`projects:read`, `tasks:read`), todas `GET`,
  em transações somente leitura; um teste fixa a lista exata, então uma rota nova ou uma escrita
  exige revisão explícita ([API de integração](../architecture/INTEGRATION_API.md)).
- **Distinção entre tokens:** só clients com service account e sem fluxo de navegador podem pedir
  os scopes de integração (verificado no arquivo do realm por teste); o token do BFF não tem a
  audiência `nexus-api` e é recusado com `401`; o Bearer é ignorado pela superfície do navegador.
- **Sem decoder próprio:** a validação continua sendo a do Spring Security Resource Server, com as
  chaves limitadas do `SEC-06`; os scopes viram autoridades `SCOPE_*` pelo conversor padrão.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| SPA como client público, token no navegador | Backend stateless | Token exposto a XSS; proibido pelos requisitos | Descartada |
| Autenticação própria (usuário e senha no Nexus) | Sem dependência externa | Reimplementa um problema resolvido; superfície de ataque enorme | Descartada |
| Somente Resource Server, com um gateway externo fazendo o papel de BFF | Aplicação stateless | Mais um componente para operar em 4 GB | Sem benefício no porte atual |
| Sessão persistida (Spring Session JDBC) já no P0 | Sobrevive a restart; permite mais de uma instância | Dependência e tabelas adicionais antes de haver necessidade | Adiada: candidata natural quando houver segunda instância; Redis não é opção para P0 |
| Papéis do Keycloak como fonte de autorização | Menos consultas | Papel é por organização, não global; revogação só valeria na expiração do token | Viola RBAC contextual e revogação imediata |

## Consequências

- Positivas: nenhum token ao alcance do JavaScript; revogação imediata; uma única implementação
  de regra de negócio para as duas superfícies.
- Negativas e trade-offs aceitos:
  - Reiniciar a aplicação encerra as sessões (os dados persistem; os usuários autenticam de
    novo). Escalar para duas instâncias exige sessão compartilhada ou afinidade.
  - Uma consulta de membership por requisição. Aceito no P0; cache só com justificativa medida e
    nunca como autoridade (ADR-009).
  - Keycloak é dependência crítica de login e consome memória relevante no ambiente local.
- Front-channel × back-channel logout: o P0 usa logout iniciado pelo RP. Encerramento de sessão
  iniciado pelo provedor (back-channel) fica como evolução.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Desabilitar CSRF na cadeia do BFF | Qualquer site consegue disparar mutações com o cookie da vítima | Testes de mutação sem token e com token inválido |
| Aceitar Bearer na cadeia do BFF ou sessão na cadeia da API | Mistura de modelos de ameaça (CSRF em API, token em browser) | Testes que enviam a credencial errada em cada superfície |
| Derivar tenant ou papel de claim do token | Um token emitido antes da revogação continua autorizando | Teste de membership revogada com sessão e token ainda válidos |
| Remover validação de `aud` | Token emitido para outro client do mesmo realm é aceito | Teste com audience incorreta |
| Tirar `Secure`, `HttpOnly` ou `SameSite=Lax` do cookie de sessão | Sessão roubável por script ou enviada em requisições de outros sites | Teste dos atributos do `Set-Cookie` (`BrowserLoginIntegrationTest`) |
| Voltar a guardar tokens no repositório padrão do Spring Boot | Tokens sobrevivem ao logout | Revisão; o repositório é fixado na cadeia do BFF |

## Itens não verificados

- ~~PKCE em cliente confidencial no Spring Security 7.1~~ **Verificado no `IAM-02`**: não é aplicado
  por padrão; `requireProofKey` o liga, e o teste confere `code_challenge` S256 e o verificador na
  troca do código.
- ~~Mapeamento de scopes no Keycloak 26.8 para a API de integração~~ **Verificado no `IAM-01`/`IAM-03`** (seção "Decisões de implementação (`IAM-01`, `IAM-03`)").
- ~~Tempo máximo absoluto de sessão~~ **Implementado no `IAM-06`**: 30 min de inatividade e 8 h desde o login, aplicados por um filtro da cadeia do navegador com relógio injetado; os dois valores foram aprovados no `GOV-31`. Detalhes em [sessão do navegador](../security/BROWSER_SESSION.md).
- Página de confirmação de logout do Keycloak com sessão SSO ativa: o redirecionamento direto sem
  sessão e a recusa de `post_logout_redirect_uri` não registrado foram observados; a confirmação
  com sessão ativa não foi exercitada.
- ~~Modelo de dados do vínculo service principal ↔ tenant~~: definido no `IAM-05` pelo
  [ADR-016](ADR-016-service-principal-links.md) (`GOV-32`, 2026-12-23).
