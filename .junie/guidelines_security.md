# Diretrizes de segurança

Controles obrigatórios de autenticação, autorização, isolamento multi-tenant, dados sensíveis
e superfícies de ataque.

## Quando consultar

Antes de qualquer trabalho que toque autenticação, autorização, contexto de tenant, SQL,
endpoints, frontend, pagamentos, webhooks, logs, secrets, dependências ou CI. Na dúvida, leia.

## 1. Princípios

1. **Fail-closed**: contexto ausente, inválido ou ambíguo resulta em negação.
2. **Deny-by-default**: o que não está explicitamente autorizado é negado.
3. **Defesa em profundidade**: aplicação valida, banco impõe (RLS, constraints). Nenhuma camada
   confia que a outra funcionou.
4. **Backend decide**: o frontend pode esconder botões; a autorização efetiva é sempre no
   servidor.
5. **Menor privilégio**: roles de banco, scopes, tokens e permissões de CI mínimos.
6. **Sem segurança por obscuridade**, mas sem vazar existência: recurso de outro tenant
   responde `404`.

## 2. Autenticação

### Browser (BFF, `/app/api/v1`)

- Authorization Code + PKCE contra o Keycloak. Os tokens ficam **no servidor**, associados à
  sessão. Nenhum JWT acessível ao JavaScript; nada em `localStorage`/`sessionStorage`.
- Cookie de sessão: `HttpOnly`, `SameSite=Lax`, `Secure` em HTTPS, sem `Domain` amplo.
- Novo ID de sessão no login (session fixation). Logout invalida a sessão local e encerra a
  sessão no provedor. Timeout de inatividade e duração máxima definidos.
- Sessão expirada em chamada de API responde `401` (não redireciona `fetch` para HTML).
- Exceção a `Secure`/HTTPS apenas no profile de desenvolvimento local, explícita e documentada.
- Não implementar autenticação paralela (senha própria, token caseiro) dentro do Nexus.

### Integração M2M (`/api/v1`)

- JWT Bearer obtido por Client Credentials. Validar **todos**: assinatura (JWKS do issuer),
  `exp`/`nbf`, `iss` exato, `aud` contendo a audience da API, scopes exigidos pela rota.
- O service principal precisa de vínculo persistido e autorizado com o tenant da rota; scope
  sozinho não concede acesso a tenant.
- Algoritmo fixado por allowlist; rejeitar `alg=none` e algoritmos simétricos.

### Notificações financeiras (`/webhooks/payments/pagbank`)

- Sem sessão. Dispensa de CSRF para essa operação exata, nunca para um prefixo. Autenticidade validada pelo **mecanismo oficial do provedor**, sobre os bytes
  que chegaram e antes de qualquer leitura (`PagBankAuthenticity`, `PAY-05`). Vale um só mecanismo, nomeado na
  configuração; sem ele, toda notificação é recusada. Sessão, cookie e Bearer não dão autoridade ali. É proibido inventar
  esquema de assinatura ou aceitar uma prova alternativa.
- A notificação é apenas um gatilho: o estado financeiro é confirmado por consulta autenticada
  ao provedor. Ver `guidelines_payments.md`.

## 3. Contexto de tenant

- O `tenantId` vem **da rota** e é validado contra a **membership ativa** do principal
  autenticado (ou o vínculo do service principal). O componente responsável é o
  `TenantAccessResolver`: contrato em `shared`, implementação em `access`, que consulta a
  membership por use case de `organizations` (dono da tabela).
- Nunca confiar apenas em: header `X-Tenant-ID`, slug, claim do token, query parameter, corpo
  da requisição ou qualquer dado vindo do JavaScript.
- Membership é consultada no banco **a cada operação relevante** — não cacheada em sessão como
  autoridade. Revogação tem efeito na próxima requisição.
- Organização `SUSPENDED` nega **toda** operação de negócio do tenant — leitura ou mutação, de
  qualquer papel e de service principals — na resolução do contexto de tenant, com `403` e `code`
  estável próprio; os dados são preservados e a assinatura não muda (`GOV-15`). O estado da
  organização e o estado da assinatura são independentes: assinatura suspensa ou vencida **não**
  bloqueia acesso, só devolve a organização ao limite FREE. Se a leitura permanece durante a
  suspensão é ponto aberto (`GOV-21`); até a decisão vale o bloqueio total.
- Principal sem membership ativa no tenant da rota → `404`.
- O `TenantContext` resolvido viaja no `Input` do use case; não há `ThreadLocal` de tenant como
  fonte de verdade. Ele carrega tenant e identidade; o papel vem ao lado, no `TenantAccess`
  devolvido pelo resolvedor, e é interpretado pela matriz de permissões (`ACC-01`).
- Toda ação de negócio pergunta ao `PermissionGuard` (contrato em `shared`) com uma `Permission` e
  os `ResourceFacts` verificados no banco. Proibido: `if (role == ...)` em use case ou controller,
  `@PreAuthorize`/`hasRole` como decisão de negócio, papel vindo de JSON, cabeçalho, claim ou
  navegador, e permissões no banco. Ação nova entra na matriz com as cinco células explícitas e no
  teste que a fixa ([autorização por papel](../docs/architecture/AUTHORIZATION.md)).
- Controllers não leem o tenant: declaram um parâmetro `TenantAccess` numa rota com `{tenantId}`, e
  a borda HTTP de `access` o resolve com a pessoa da sessão e a organização da rota. Somente
  `access` pode criar `AuthenticatedIdentity` (regra ArchUnit): emissor e sujeito são os argumentos
  do lookup e nunca vêm da requisição.
- **Ter um `TenantContext` não é prova de autorização para a operação.** Ele prova apenas que o
  resolvedor validou a membership ativa naquele tenant. A permissão para a ação é verificada pelo
  use case, e o banco continua negando por RLS. Somente o módulo `access` pode criar um
  `TenantContext` (regra ArchUnit). O contexto **sem pessoa** de uma rotina da plataforma
  (`SystemTenantAccess`, `PAY-06`) é exceção nomeada: só as rotinas citadas na regra o pedem, e cada uma só
  é chamada pelo próprio agendador (regras ArchUnit), para uma organização que veio do banco e nunca de uma
  requisição.
  `TenantId.parse` valida a forma de um identificador e nada mais.

## 4. Isolamento no banco

Regras completas em `guidelines_database.md`. Resumo inegociável:

- `set_config('app.tenant_id', ?, true)` como primeiro comando de cada transação tenant-scoped,
  parametrizado, mesma conexão.
- `ENABLE` + `FORCE ROW LEVEL SECURITY`, policies com `USING` e `WITH CHECK`.
- Role de runtime sem `BYPASSRLS`, sem `SUPERUSER`, não dona das tabelas. Role de migrations
  separada.
- Foreign keys compostas com `tenant_id`.
- Lookups pré-contexto apenas por funções `SECURITY DEFINER` de propósito único, de propriedade
  de uma role dedicada sem `BYPASSRLS`, em schema dedicado, com `search_path = pg_catalog,
  pg_temp` e nomes qualificados por schema (modelo proposto no
  [ADR-013](../docs/adr/ADR-013-lookup-function-ownership.md); detalhe em
  `guidelines_database.md`). **Nenhum repositório genérico cross-tenant.**
- `app.tenant_id` e `set_config` só aparecem em `JdbcTenantTransactionRunner`; um teste varre o
  bytecode e falha o build se outra classe de produção os contiver.
- Qualquer alteração em policy, role, grant, função de lookup ou no `TenantTransactionRunner`
  exige reexecutar a suíte adversarial de RLS completa.

## 5. Autorização (RBAC contextual)

- Matriz **única** `Role → Permission` no domínio do módulo `access`. Use cases perguntam
  "esta role tem esta permissão?"; não comparam role com `if` espalhado.
- Roles: `OWNER`, `ADMIN`, `MANAGER`, `MEMBER`, `VIEWER`.
- **Operador sem acesso implícito**: não existe papel de plataforma com visão sobre dados de
  tenants. Quem opera só acessa uma organização por membership, como qualquer identidade.
- Além da permissão da role, checagem **por recurso** quando aplicável (membro atribuído ao
  projeto, responsável pela tarefa).
- Invariantes obrigatórias:
  - nunca remover ou rebaixar o último `OWNER`;
  - ninguém concede role igual ou superior à que não pode administrar (sem escalada);
  - `ADMIN` gerencia apenas membros não-owner (inclui outro `ADMIN`); nunca atua sobre um
    `OWNER`, nunca concede `OWNER`, não contrata plano e não executa operação financeira
    (`GOV-16`);
  - `MANAGER` cria projetos e administra somente os que gerencia e as tarefas deles; sem
    administração da organização e sem operação financeira (`GOV-16`);
  - somente `OWNER` inicia contratação do PRO e consulta pagamentos;
  - convite só é aceito pela identidade/destinatário pretendido, no tenant correto.
- Toda nova permissão entra na matriz, na documentação e no teste parametrizado da matriz no
  mesmo PR.

### BOLA / IDOR

- Todo ID recebido (path, query, corpo) é resolvido **dentro do tenant validado**; nunca buscar
  por ID global e checar tenant depois.
- IDs aninhados são verificados em cadeia: a tarefa pertence ao projeto da rota, que pertence
  ao tenant da rota.
- Respostas e erros não diferenciam "não existe" de "existe em outro tenant".

## 6. Entrada, saída e injeção

| Ameaça | Controle |
|---|---|
| SQL Injection | `JdbcClient` com parâmetros; identificador dinâmico só por allowlist em código |
| XSS | Frontend escreve com `textContent`; sem `innerHTML` com dado não confiável; CSP |
| CSRF | Token CSRF em toda mutação do BFF; `SameSite=Lax`; sem mutação por `GET` |
| Mass assignment | DTOs `*Request` explícitos; propriedades desconhecidas rejeitadas |
| SSRF (webhooks de saída, P1) | Allowlist, bloqueio de IP privado/loopback/link-local/metadata, validação após resolução DNS e após cada redirecionamento, timeout |
| Formula injection (CSV, P1) | Prefixar células iniciadas por `=`, `+`, `-`, `@`, tab, CR |
| Upload | Limite de tamanho, tipo validado pelo conteúdo, nome não confiável |
| Resposta de erro | Problem Details sem stack trace, SQL, caminho interno ou dado de outro tenant. As páginas de erro trazem da requisição só o identificador de correlação, escapado, e não dizem o motivo da recusa |

Headers: `Content-Security-Policy` restritiva (sem `unsafe-inline`/`unsafe-eval`). A rota de
checkout é a única com política dedicada: cada origem do provedor de pagamento listada
explicitamente, por diretiva, a partir da documentação oficial; nenhuma fonte curinga, nem
esquema isolado como `https:` (`GOV-20`, ADR-007 seção 11). Demais headers:
`X-Content-Type-Options: nosniff`, `Referrer-Policy`, `frame-ancestors 'none'`, HSTS em HTTPS.

## 7. Secrets e dados sensíveis

- Nenhum secret no repositório: nem em código, YAML, teste, export de realm, Compose ou
  histórico Git. `.env.example` contém apenas nomes e valores fictícios evidentes.
- Secrets por variável de ambiente / secret store do CI. Rotação documentada.
- Gitleaks roda em todo PR; achado bloqueia merge. Secret commitado = rotacionar, não apenas
  remover.
- **Nunca** registrar em log, auditoria, métrica ou trace: senha, token, cookie, secret, hash
  de token de convite, CVV, número completo de cartão, payload de pagamento, cabeçalho
  `Authorization`.
- Token de convite: gerado com `SecureRandom` (≥ 256 bits), entregue uma única vez, armazenado
  apenas como hash, com expiração e uso único. Comparação em tempo constante.
- Dado pessoal: coletar o mínimo; mascarar e-mail em logs.

## 8. Pagamentos e cartões

- Dados de cartão são protegidos no browser pelo mecanismo oficial do provedor e **não**
  trafegam em claro pelo backend do Nexus, nem são persistidos ou logados.
- Valor, moeda, plano e período são definidos pelo backend. Parâmetro de preço vindo do browser
  é ignorado/rejeitado.
- O projeto **não** possui e não alega certificação PCI DSS; o escopo e as limitações ficam
  documentados em `docs/security/`.
- Nenhuma cobrança real ou operação em produção sem autorização explícita do responsável.

## 9. Abuso e disponibilidade

- Limites: tamanho de corpo, tamanho de página, profundidade de JSON, upload, tempo de query
  (`statement_timeout` de 8 s no pool de runtime, abaixo do qual ficam os `lock_timeout` locais;
  ver `docs/architecture/STACK.md`, seção 7.8), timeouts de cliente HTTP.
- Rate limit em login/callback, aceite de convite, criação de pagamento e endpoint de webhook.
  Implementado no `SEC-02` (ADR-019): token bucket por chamador (endereço antes da autenticação;
  pessoa, service principal ou anônimo depois) e limites próprios para início de login, criação de
  organização, criação e aceite de convite e contratação (`PAY-03`). A chave nunca é a organização da
  rota. As notificações do provedor gastam os limites por endereço, como qualquer anônimo. Limite de corpo: 64 KB
  (`413`), de qualquer tipo; a leitura de `multipart` pelo container fica desligada, e uma operação que receba arquivos
  precisa trazer o próprio limite antes de ligá-la. Detalhes em `docs/security/RATE_LIMITING.md`.
- Quota é verificada no banco sob lock; Redis nunca decide autorização, membership, quota ou
  confirmação financeira.
- Noisy neighbor: paginação obrigatória, pool limitado, métricas sem label de tenant bruto.

## 10. Cadeia de suprimentos e CI

- Versões fixas, Dependency Locking do Gradle e `package-lock.json`; sem `latest`, `SNAPSHOT` ou
  ranges dinâmicos. Imagens Docker por tag imutável + digest.
- Gates de PR: CodeQL, Gitleaks, Trivy (filesystem e imagem), SBOM CycloneDX.
- Actions de terceiros fixadas por SHA; `permissions:` mínimas por workflow; secrets nunca
  expostos a PR de fork.
- Vulnerabilidade `HIGH`/`CRITICAL` com correção disponível bloqueia merge; exceção só com
  registro de risco aceito, prazo e dono.

## 11. Modelo de ameaças

Mantido em `docs/security/threat-model/` (STRIDE por fluxo). Atualizar no mesmo PR quando a
entrega: cria superfície nova (endpoint, webhook, upload, integração), altera fronteira de
confiança, muda autenticação/autorização ou altera roles/policies do banco.

Classificação de vulnerabilidades: `BLOCKER`, `CRITICAL`, `HIGH`, `MEDIUM`, `LOW`, com correção,
risco residual e limitação documentados. Testes ofensivos somente em ambientes próprios e
autorizados.

## 12. Testes de segurança obrigatórios

Lista completa em `guidelines_testing.md`. Mínimo por tema:

- **Sessão/JWT**: sessão válida, expirada, logout, reutilização indevida, não autenticado; JWT
  inválido, expirado, issuer errado, audience errada, scope insuficiente.
- **CSRF**: mutação sem token e com token incorreto é rejeitada.
- **Tenant**: leitura, atualização, inserção e exclusão cruzadas; sem contexto; contexto
  inválido; FK cruzada; manipulação do tenant pelo browser; membership revogada.
- **RBAC**: matriz completa por role × permissão; último OWNER; escalada; IDOR horizontal e
  vertical.
- **Convites**: expirado, revogado, reutilizado, aceite concorrente, destinatário errado.
- **Pagamentos**: webhook inválido, repetido, fora de ordem; valor/moeda divergentes; cobrança
  de outro tenant; não-OWNER.

## 13. Checklist rápido

- [ ] Endpoint novo está negado por padrão e coberto pela cadeia de segurança correta?
- [ ] O tenant vem da rota e foi validado contra membership ativa?
- [ ] Todo ID é resolvido dentro do tenant? Outro tenant responde `404`?
- [ ] A permissão está na matriz central e no teste da matriz?
- [ ] Mutação do BFF exige CSRF?
- [ ] Nada sensível em log, auditoria, erro, métrica ou trace?
- [ ] Nenhum secret ou credencial real no diff (incluindo testes e exemplos)?
- [ ] Threat model atualizado se a superfície mudou?
