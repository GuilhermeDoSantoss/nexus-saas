# Modelo de ameaças

> **Summary (EN):** STRIDE-based threat model. It lists assets, trust boundaries, threats and
> controls. The "Status" column names the test that proves each implemented control. Threats of the
> payment module, the web pages and the P1 capabilities are not covered by any control yet.

Status: **revisado em 2026-12-26 contra o backend existente.** Até essa revisão a coluna de status
ainda dizia "Planejado" para controles já implementados. Revisar a cada capacidade entregue e sempre
que uma fronteira de confiança mudar. A T-09 foi revista em 2026-12-27, com a fundação da interface
(`WEB-01`); a T-08 e a T-09 foram revistas e a T-35 acrescentada na mesma data, com o cliente HTTP
da interface (`WEB-02`); a T-35 foi revista e a T-36 acrescentada, ainda na mesma data, com as
primeiras telas de produto (`WEB-04`); a T-35 foi revista e a T-37 acrescentada em 2026-12-28, com a
tela de membros e convites (`WEB-06`); na mesma data a T-35 foi revista e a T-38 acrescentada, com as
telas de projetos (primeira parte do `WEB-07`), e a T-38 foi revista com a de tarefas (segunda parte).
Em 2026-12-29 a T-14, a T-15 e a T-29 foram revistas e a T-39, a T-40 e a T-41 acrescentadas, com a
contratação sobre o provedor simulado (`PAY-03`).
Fora do que está coberto: a notificação e o checkout de pagamentos (T-13, T-28 e parte da T-29), as telas de produto que ainda não existem (parte da T-09 e da T-35) e P1 (T-24 a T-27).

## 1. Ativos

| Ativo | Por que importa |
|---|---|
| Dados de negócio de cada tenant | Confidencialidade e integridade entre empresas |
| Memberships e papéis | Determinam todo o acesso |
| Assinaturas e pagamentos | Receita e direito de uso |
| Sessões e tokens | Personificação |
| Dados do pagador informados no checkout | Dado pessoal em trânsito para o provedor; não é guardado (`GOV-19`) |
| Trilha de auditoria | Rastreabilidade e não repúdio |
| Segredos de integração | Acesso ao banco, ao Keycloak e ao provedor de pagamento |
| Disponibilidade da plataforma | Compartilhada por todos os tenants |

## 2. Fronteiras de confiança

```mermaid
flowchart LR
    subgraph Internet
        B["Browser"]
        I["Sistema integrador"]
        P["Provedor de pagamento"]
    end
    subgraph "Nexus (confiável)"
        APP["Aplicação"]
        DB[("PostgreSQL + RLS")]
    end
    KC["Keycloak"]
    B -- "sessão + CSRF" --> APP
    I -- "JWT Bearer" --> APP
    P -- "notificação" --> APP
    APP -- "consulta autenticada" --> P
    APP -- "role de runtime" --> DB
    OP["Operador da plataforma"] -- "login individual, só EXECUTE" --> DB
    MIG["Job de migração"] -- "role de migrations" --> DB
    B -- "login" --> KC
    APP -- "OIDC / JWKS" --> KC
```

Tudo o que cruza a borda da aplicação é não confiável: rota, headers, corpo, claims, payload de
notificação e qualquer valor vindo do JavaScript. A aplicação também não é plenamente confiável
para o banco: por isso existe RLS.

## 3. Ameaças (STRIDE)

| ID | Ameaça | STRIDE | Vetor | Controle | Decisão | Status |
|---|---|---|---|---|---|---|
| T-01 | Vazamento cross-tenant por consulta sem filtro | I | Bug de aplicação | RLS forçado; contexto transacional; testes adversariais | ADR-002 | **Implementado.** `TenantIsolationCatalogIntegrationTest`, `BusinessTablesIsolationIntegrationTest`, `RuntimeQueryPlansIntegrationTest`; tabelas de pagamento incluídas no `PAY-02` |
| T-02 | Contexto de tenant herdado de outra requisição | I, E | Conexão reutilizada do pool | `set_config(..., true)`; teste de reutilização de conexão | ADR-002 | **Implementado.** `JdbcTenantTransactionRunnerIntegrationTest` (pool de uma conexão), `TenantTransactionConcurrencyIntegrationTest` |
| T-03 | BOLA/IDOR entre tenants | I, T | Troca de identificador na rota | Tenant validado por membership; `404`; foreign keys compostas | ADR-005 | **Implementado.** `AuthorizationBoundaryHttpIntegrationTest`, `TenantAccessHttpIntegrationTest`; FKs compostas em `BusinessTablesIsolationIntegrationTest` |
| T-04 | IDOR dentro do tenant | I, T | Membro acessa projeto não atribuído | Política de escopo por recurso | ADR-005 | **Implementado.** `ProjectParticipantsHttpIntegrationTest`, `AuthorizationBoundaryHttpIntegrationTest` |
| T-05 | Escalada de privilégios | E | ADMIN concede OWNER ou atua sobre um OWNER; elevação do próprio papel | Regras de concessão (`GOV-16`: ADMIN gerencia membros não-owner e nunca concede OWNER); testes por papel | ADR-005 | **Implementado.** `RolePermissionMatrixTest`, `MemberAdministrationIntegrationTest.escalationAttemptsAreRefusedAndChangeNothing` |
| T-06 | Organização sem OWNER | T, D | Remoções concorrentes | Lock nas memberships OWNER | ADR-005 | **Implementado.** `OwnerContinuityTest`, `MemberAdministrationIntegrationTest.twoConcurrentChangesNeverLeaveTheOrganizationWithoutAnOwner` |
| T-07 | Falha de autenticação | S | Sessão fixada; token forjado | Rotação de sessão; validação de assinatura, `iss`, `aud`, `exp` | ADR-004 | **Implementado.** `HttpSecurityIntegrationTest` (assinatura, emissor, audiência, expiração), `BrowserLoginIntegrationTest` (PKCE, troca do id de sessão) |
| T-08 | CSRF | T | Site malicioso dispara mutação | Token CSRF; `SameSite=Lax` | ADR-004 | **Implementado.** `CrossSiteRequestExposureIntegrationTest`. No navegador (`WEB-02`): o cliente envia o token só em mutações e só para a própria origem, conferida pelo endereço que o navegador resolve (`//host`, `/\host` e caminhos com tabulação são recusados); a única repetição automática é a que segue `403 auth.csrf_rejected`, recusa dada antes de qualquer controller. Token aceito pela aplicação real em `api-client.spec.js` |
| T-09 | XSS | I, E | Nome de projeto ou tarefa com script | DOM seguro; CSP; nenhum token no navegador | ADR-010 | **Parcial.** CSP das respostas da API e nenhum token no navegador (`HttpSecurityIntegrationTest`, `BrowserLoginIntegrationTest`). Com o `WEB-01`: CSP das páginas sem inline, sem `eval` e sem origem externa (`StaticPageDeliveryIntegrationTest`, `PageContentSecurityPolicyTest`); o lint recusa `innerHTML` e equivalentes e o acesso a web storage, com teste que prova a recusa; um teste de navegador escreve um nome com marcação e confere que ele aparece como texto. Com o `WEB-02`: o texto que a pessoa lê é escolhido pela interface a partir de `code` e `status`, e `detail` e `details[].message` do servidor nunca são desenhados; o link de entrada em outra aba usa `rel="noopener"`. Falta exercitar cada tela de produto com dado hostil (`WEB-03` a `WEB-10`, revisão no `WEB-11`) |
| T-10 | SQL injection | T, I, E | Entrada concatenada em SQL | `JdbcClient` parametrizado; allowlist de ordenação; CodeQL | ADR-003 | **Implementado.** SQL parametrizado, cursores e filtros validados; CodeQL; campanha adversarial |
| T-11 | Abuso das funções de lookup | I | SQL injection + chamada direta | Escopo mínimo; grants restritos; T-10 | ADR-002 | **Implementado.** `RestrictedLookupPrivilegesIntegrationTest`, `RestrictedLookupCatalogIntegrationTest` |
| T-12 | Replay de token ou de sessão | S | Token ou cookie capturado | TLS; expiração curta; cookie `HttpOnly`/`Secure`; logout | ADR-004 | **Implementado na aplicação.** Cookie, inatividade de 30 min, limite de 8 h e logout (`BrowserSessionLifetimeIntegrationTest`). TLS é do proxy do ambiente alvo, que ainda não existe |
| T-13 | Notificação financeira forjada | S, T | POST direto ao endpoint | Autenticidade oficial + consulta autenticada ao provedor | ADR-007 | Não iniciado (`PAY`); mecanismo a validar em sandbox |
| T-14 | Manipulação de valor | T | Preço enviado pelo cliente | Catálogo no backend; comparação de valor e moeda | ADR-007 | **Implementado na criação** (`PAY-03`): o valor enviado é ignorado e o do catálogo é cobrado (`PaymentHttpIntegrationTest`). A comparação do valor recebido existe no domínio (`PAY-01`) e entra em uso com a confirmação (`PAY-04`) |
| T-15 | Cobrança ou ativação duplicada | T | Clique duplo; retry; notificação repetida | Idempotência; cobrança única em aberto; estados terminais; resposta perdida bloqueia outra cobrança | ADR-006, ADR-007 | **Implementado para a cobrança** (`PAY-02`, `PAY-03`), com concorrência real (`PaymentCreationIntegrationTest`). A ativação e a notificação repetida vêm com o `PAY-04` e o `PAY-05`; a idempotência do provedor não foi provada (`EXT-03`) |
| T-16 | Abuso de quota por concorrência | T | Requisições simultâneas | Lock de quota | ADR-006 | **Implementado.** `ProjectQuotaConcurrencyIntegrationTest` |
| T-17 | Noisy neighbor | D | Tenant com carga excessiva | Timeouts, paginação limitada, rate limiting por chamador (endereço, pessoa, service principal), limite de corpo | ADR-006, ADR-011, ADR-019 | Rate limiting implementado no `SEC-02`. Deliberadamente **não** por tenant: a chave por organização deixaria um estranho gastar o orçamento da vítima. Métricas por limite e runbook com o `OBS-02` |
| T-18 | Negação de serviço | D | Corpos grandes; listagens sem limite | Limites de corpo e de página; timeouts | ADR-011 | **Implementado.** `RequestBodyLimitHttpIntegrationTest`, `CursorPaginationHttpIntegrationTest`, `StatementTimeoutIntegrationTest`, `RateLimitHttpIntegrationTest` |
| T-19 | Aceite indevido de convite | S, E | Token vazado; destinatário errado; convite de quem já não pode convidar | Hash do token; expiração; uso único; verificação do destinatário pelo e-mail verificado; autoridade de quem convidou conferida no aceite; convites revogados quando o emissor perde a autoridade, sem reativação (`GOV-33`) | ADR-005, ADR-017 | Implementado (`ACC-03`, `ACC-04`, `GOV-33`) |
| T-20 | Adulteração da auditoria | T, R | `UPDATE`/`DELETE` nos registros | Sem grants de alteração; RLS | ADR-002 | **Implementado.** `AuditTrailIntegrationTest.eventsCannotBeChangedOrRemovedEvenByTheTableOwner` |
| T-21 | Exposição de segredos | I | Commit, log, mensagem de erro | Gitleaks; redação; Problem Details sem detalhes internos | Estratégia de segurança | **Implementado.** Gitleaks no gate; `SensitiveDataRedactorTest`, `AuditTrailSensitiveDataHttpIntegrationTest` |
| T-22 | Dependência vulnerável | T, E | Biblioteca ou imagem comprometida | Locking; Trivy; SBOM; digests | ADR-000 | **Implementado.** Locking, SBOM, Trivy e digests no gate; achados aceitos só por declaração VEX presa ao digest, com prazo |
| T-23 | Segregação de roles do banco quebrada | E | Runtime com `BYPASSRLS` ou dona de tabela | Testes de catálogo | ADR-002 | **Implementado.** `DatabaseFoundationIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` |
| T-24 | SSRF em webhooks de saída (P1) | I, E | URL de destino interna ou com redirect | Allowlist; bloqueio de destinos internos; sem seguir redirect | ADR futuro | Não iniciado |
| T-25 | Evento assíncrono forjado ou duplicado (P1) | S, T | Mensagem na fila | Validação de envelope; deduplicação; revalidação do tenant | ADR-008 | Não iniciado |
| T-26 | Vazamento por cache (P1) | I | Chave sem tenant | Construtor único de chaves; Redis nunca autoridade | ADR-009 | Não iniciado |
| T-27 | Formula injection em relatórios CSV (P1) | T | Célula iniciada por `=`, `+`, `-`, `@` | Neutralização na exportação | ADR futuro | Não iniciado |
| T-28 | Script de terceiro no checkout ou política de conteúdo ampla demais | T, I, E | SDK do provedor comprometido; fonte curinga ou `unsafe-*` na política; exceção do checkout aplicada a outras rotas | Política dedicada e mínima só na rota de checkout; origens explícitas por diretiva; sem curinga nem `unsafe-*`; teste do header por rota | ADR-010, ADR-007 | Planejado (`GOV-20`); lista de origens a validar em sandbox |
| T-29 | Exposição de dados pessoais do pagador | I | Persistência, log, auditoria, mensagem de erro ou payload bruto do provedor guardado | Minimização: coletar só o que o provedor exige por meio de pagamento; não persistir; redação de logs; o adapter descarta o payload bruto | ADR-007 | **Parcial:** as tabelas não têm coluna para o pagador (`PAY-02`), e a contratação recusa campo que não prevê, sem repeti-lo na resposta nem no log (`PAY-03`). O repasse ao provedor vem com o adapter real |
| T-30 | Abuso ou erro do operador da plataforma na suspensão | S, T, R | Operador não cadastrado, identidade informada por argumento, escrita direta nas tabelas | Login individual (`session_user`), role só com `EXECUTE`, motivos fechados, histórico só de inserção e auditoria na mesma transação | `GOV-35` | **Implementado.** `OrganizationSuspensionIntegrationTest`, `LifecycleAccessCatalogIntegrationTest` |
| T-31 | Integração alcança outra organização ou escreve | I, E | Token com scopes, client sem vínculo ou vinculado a outra organização, claim que nomeia a organização | Vínculo conferido no banco a cada requisição, scope por rota, negação por padrão, só leitura | ADR-004, ADR-016 | **Implementado.** `IntegrationProjectApiHttpIntegrationTest`, `IntegrationScopeAuthorizationIntegrationTest`, `ServicePrincipalLinkIntegrationTest` |
| T-32 | Aplicação comprometida altera o schema ou desliga o RLS | E, T | Credencial de migrations ao alcance da aplicação | Job de migração separado; a aplicação só recebe a credencial de runtime | ADR-018 | **Implementado.** `RuntimeWithoutMigrationCredentialIntegrationTest` |
| T-33 | Dado pessoal, credencial ou identificador de tenant na telemetria | I | Log, rótulo de métrica, atributo de trace | Redação na origem; rótulos de baixa cardinalidade | ADR-011 | **Implementado.** `SensitiveDataRedactorTest`, `TelemetryIntegrationTest`, `ObservabilityConfigurationFilesTest` |
| T-34 | Ataque ou falha passa despercebido | R, D | Alerta mudo, componente da observabilidade parado, ninguém avisado | Regras provadas com séries sintéticas e falhas reais; a pilha se vigia | ADR-011 | **Parcial.** `AlertRulesIntegrationTest`, `scripts/observability-alerts-demo.sh`. Residual: sem canal de notificação, o alerta só é visto por quem olha |
| T-35 | A interface desenha dado de uma organização ou de uma pessoa na tela de outra | I | Resposta atrasada depois da troca de organização; resposta antiga sobre a busca atual; outra pessoa entra na mesma aba; página restaurada do histórico depois da saída | O backend continua sendo a única autoridade (T-01, T-03): isto é integridade da tela, não controle de acesso. Escopo de organização fechado na troca, que cancela e retém respostas; só a tarefa mais recente entrega resultado; a identidade da sessão é conferida a cada retorno à aba, com ou sem aviso de sessão encerrada na tela, e de novo quando o retorno acontece durante uma leitura ainda em curso; a de outra pessoa leva a aba ao início; página com dados de sessão se recarrega ao ser restaurada | ADR-010 | **Parcial.** Mecanismos entregues e provados no `WEB-02` (`organization-scope.test.js`, `cancellation.test.js`, `session-recovery.test.js`, `page-restore.test.js`, `api-client.spec.js` contra a aplicação real). Limite conhecido: entre a entrada da outra pessoa e o retorno a esta aba não há conferência, e uma requisição disparada sozinha nesse intervalo sairia em nome dela; hoje nenhuma página faz requisição sem ação da pessoa. Desde o `WEB-04` as páginas internas os usam: a organização fica no endereço de cada aba, sem estado compartilhado entre abas, cada página prende suas requisições a um escopo, e toda página interna observa a sessão (`overview.spec.js`, `app-header.spec.js`, e `onboarding.spec.js` com duas abas contra a aplicação real). A tela de membros (`WEB-06`) segue o mesmo início e acrescenta um caso: quando a organização é suspensa ou a pessoa é removida com a página aberta, seja uma alteração ou a leitura de uma lista que descubra isso, as listas em curso são canceladas, o diálogo aberto fecha, nada da organização continua no conteúdo nem no título, e a página não pede mais nada àquela organização (`members.spec.js`, e a remoção contra a aplicação real em `runtime/members.spec.js`). As telas de projetos (`WEB-07`) usam a mesma reação e acrescentam a do projeto que deixou de ser visível: ao primeiro `404 project.not_found`, de qualquer leitura ou alteração, a página cancela o que está em curso, mostra um único "não encontramos este projeto" (igual para inexistente, de outra organização e sem acesso) e não pede mais nada dele. O endereço da página do projeto leva a organização e o projeto; um identificador que não tem a forma esperada nunca vira segmento de caminho de um pedido (`resource-path.test.js`, `project.spec.js`, e `runtime/projects.spec.js` com quem não participa do projeto). Residual: o seletor do cabeçalho mostra o nome da organização até a próxima carga, porque a lista de organizações é lida uma vez. Falta a revisão do `WEB-11` e cada tela nova seguir o mesmo início |
| T-36 | O token de um convite vaza pelo endereço do link | I, E | Log de acesso, proxy, trace, `Referer`, histórico do navegador, web storage, aba aberta por `target="_blank"` | Posse do token não basta: o aceite exige o e-mail verificado do destinatário (T-03 não é enfraquecido). O token viaja no fragmento (`/invitation#token=`), que o navegador não envia a servidor; é transmitido só no corpo do aceite, não é gravado em web storage nem em cookie, a aba de login abre com `rel="noopener"`, e o endereço com o token usado sai do histórico no aceite. O fragmento fica reservado ao token: o link de pular para o conteúdo não o substitui, e uma mudança de fragmento com a página aberta a recarrega, de modo que o convite aceito é sempre o do endereço visível. Uso único e validade de 7 dias no backend | ADR-017 | **Implementado (`WEB-04`).** `invitation.spec.js` (token em nenhum endereço pedido nem no `Referer`, nada em web storage, histórico, outro link colado na mesma aba), `keyboard.spec.js` (link de pular não altera o endereço), `invitation-token.test.js`, regra de lint contra web storage. Residual: o link fica no canal por onde foi enviado e no histórico de quem o abriu sem aceitar, até vencer ou ser usado; quem o encontrar ainda precisa da conta do e-mail convidado |
| T-37 | O link de um convite vaza do navegador de quem convidou, ou se perde antes da entrega | I, E | Web storage, cookie, endereço, aviso que fica na tela, console, captura de tela de documentação, diálogo fechado por acidente antes da cópia ou enquanto a criação ainda está em curso, resposta de criação sem token tratada como sucesso | Posse do link não basta: o aceite exige o e-mail verificado do destinatário (T-19). O link é montado no navegador a partir do token da resposta de criação (`Cache-Control: no-store`) e existe só no diálogo que criou o convite, que desde o envio da criação não fecha por Escape, clique fora, botão de fechar nem "Cancelar" (fechado durante o pedido, existiria um convite cujo link ninguém viu); não é gravado em web storage, cookie, endereço nem aviso, e sai do documento com o diálogo; o lint proíbe escrever no console; resposta sem token válido é tratada como alteração não confirmada. Link perdido não se recupera (só o hash existe): revoga-se o convite e cria-se outro. A política de capturas proíbe token em imagem, e o diálogo do link não é capturado | ADR-017, ADR-010 | **Implementado (`WEB-06`).** `members.spec.js` (link ausente de web storage, cookie, endereço e avisos, e do documento depois do fechamento; diálogo que não fecha por acidente nem durante a criação; um só pedido de criação, mesmo com a tecla repetida sobre o botão), `people-view.test.js` e `people-components.test.js` (o diálogo é retido enquanto o pedido está em curso), `members-api.test.js` (resposta sem token), regra `no-console`, `runtime/members.spec.js` (o link mostrado uma vez é aceito pela pessoa convidada, e o de um convite revogado é recusado à própria convidada com `409 invitation.not_pending`). Residual: o link fica na área de transferência até ser substituído e no canal que a pessoa escolher para entregá-lo; quem compartilha a tela durante a criação o expõe; em todos os casos ainda é preciso a conta do e-mail convidado, e o convite vale 7 dias e uma vez |
| T-38 | Uma pessoa sobrescreve, sem saber, a alteração que outra acabou de fazer num projeto ou numa tarefa | T | Duas pessoas com o mesmo projeto ou a mesma tarefa aberta; formulário aberto há muito tempo; cartão desatualizado num quadro, em que o mesmo botão passaria a significar outra mudança; tela que, ao receber `412`, relê e reenvia sozinha; envio de campos que a pessoa não mudou; comparação com um texto que o navegador normalizou de outro jeito | O backend exige a versão lida (`If-Match`; `428` sem ela, `412` se ela é antiga) e confere sob lock. A tela envia só os campos que a pessoa mudou, comparados na mesma forma normalizada; ao receber `412` nunca reenvia: mantém o que foi digitado, mostra a versão atual, adota os campos em que a pessoa não mexeu e espera um segundo envio dela, feito sobre a versão que acabou de ver. Um arquivamento recusado também não é refeito, porque não pode ser desfeito. Uma mudança de situação pedida num cartão lê a tarefa antes e compara a situação com a que está na tela: "Iniciar" sobre uma tarefa que alguém já concluiu seria uma reabertura válida para o backend, e a tela não a envia. A mudança leva só a situação, nunca o resto da tarefa | ADR-010 | **Implementado para projetos e tarefas (`WEB-07`).** `version-merge.test.js` (as regras, como funções puras), `project.spec.js` (nenhum segundo pedido sai sozinho; o corpo do segundo envio; a versão usada em cada um), `runtime/projects.spec.js` (duas abas editando o mesmo projeto na aplicação real); para tarefas, `task-move.test.js`, `tasks.spec.js` e `runtime/tasks.spec.js` (duas abas na mesma tarefa, e o cartão desatualizado). Residual: a tela não diz quem alterou, porque a API não informa |
| T-39 | O provedor simulado chega a clientes e aprova pagamentos que ninguém fez | S, T | Variável de ambiente copiada do laboratório; valor padrão esquecido; nome de provedor escrito errado | Sem provedor por padrão; a aplicação não sobe com o simulado em um endereço público; nome desconhecido não sobe; aviso a cada subida; o provedor fica gravado na cobrança | ADR-007 | **Implementado.** `PaymentProviderSelectionTest`. Residual: uma instalação que declare `localhost` como endereço público passaria, mas o login dela não receberia ninguém de fora |
| T-40 | Teste de cartões roubados pela contratação | T, D | Programa autenticado que contrata em massa e lê as recusas | Só o OWNER contrata; uma cobrança em aberto por organização; limite próprio por pessoa, 5 e depois uma a cada 3 minutos, somando todas as organizações dela | ADR-019 | **Implementado para a criação** (`RateLimitPolicyTest`, `ProductionRateLimitsIntegrationTest`). Nenhum cartão é aceito ainda; reavaliar com o adapter real |
| T-41 | Quem não pode ver pagamentos os deduz pela trilha de auditoria | I | ADMIN consulta a trilha geral, que registra a contratação e as recusas | Os eventos são gravados e a consulta geral nunca os devolve, nem quando um filtro os pede; a regra é do tipo do recurso, não de uma lista | ADR-005 | **Implementado.** `AuditTrailQueryIntegrationTest`, `PaymentHttpIntegrationTest`. Residual: quem lê a trilha direto no banco, na operação, vê tudo |

## 4. Hipóteses do modelo

- O Keycloak e o PostgreSQL são operados em rede não exposta publicamente.
- TLS é terminado em um proxy à frente da aplicação fora do desenvolvimento local.
- O provedor de pagamento é confiável quando consultado com a credencial do Nexus; qualquer
  mensagem recebida dele sem essa consulta não é.
- Quem tem acesso de superusuário ao banco está fora do escopo do RLS; a suspensão de organizações,
  única operação de rotina do operador, não usa esse acesso (T-30). Na aplicação, o operador da plataforma **não tem acesso implícito** a dados de tenant (Blueprint v3.1): não
  existe papel de plataforma, e o acesso a uma organização exige membership (ADR-005).

## 5. Manutenção

A cada capacidade entregue: atualizar a coluna "Status" com o teste que comprova o controle,
acrescentar ameaças novas e registrar riscos residuais em
[`SECURITY_STRATEGY.md`](../SECURITY_STRATEGY.md#8-riscos-residuais-conhecidos-nesta-data).
