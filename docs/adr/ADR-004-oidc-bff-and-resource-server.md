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

### Browser — BFF em `/app/api/v1`

- Fluxo Authorization Code **com PKCE**, conduzido pelo backend (`oauth2Login`). O client do BFF
  no Keycloak é confidencial; o segredo vem de variável de ambiente.
- Após o login, o navegador mantém apenas um cookie de sessão: `HttpOnly`, `SameSite=Lax`,
  `Secure` quando servido por HTTPS. Tokens ficam no servidor, dentro da sessão.
- Rotação do identificador de sessão na autenticação (proteção contra session fixation).
- CSRF obrigatório em toda mutação: o frontend obtém o token e o devolve em header. A forma de
  entrega (cookie legível ou resposta do endpoint de sessão) é definida em `IAM-02`, seguindo o
  padrão recomendado pela versão do Spring Security em uso. O token CSRF não é credencial de
  autenticação.
- Logout: invalidação da sessão local e logout iniciado pelo RP no Keycloak.
- Exceção de desenvolvimento local: `http://localhost` sem `Secure`, restrita ao profile `dev` e
  documentada; nenhum outro profile aceita a exceção.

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
| Expor a exceção HTTP fora do profile `dev` | Cookie de sessão trafega sem `Secure` | Teste de configuração por profile |

## Itens não verificados

- Nomes exatos de APIs e padrões de configuração no Spring Security 7.1 (incluindo se PKCE é
  aplicado por padrão a clients confidenciais): confirmar na documentação da versão em uso. O
  teste de integração deve verificar a presença de `code_challenge` na requisição de autorização.
- Mapeamento de audience e scopes no Keycloak 26.8: definir e testar na exportação do realm
  (`IAM-01`).
- Modelo de dados do vínculo service principal ↔ tenant: detalhar em `IAM-05`.
