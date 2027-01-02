# Checklist do projeto

> **Summary (EN):** Single source of truth for project status: capabilities, microtasks,
> acceptance criteria, dependencies, risks, executed tests, evidence and open decisions. Updated
> in every delivery. As of the last update `main`
> (`5169268`, pull requests up to 128 merged) holds the whole backend planned before payments
> (identity, isolation, organizations with suspension, members, invitations, projects, tasks, plans
> and usage, audit, the partner read API, the OpenAPI 3.1 contract, HTTP abuse protection and
> observability), the interface foundation (`WEB-01`: two pages served by the application, the
> initial design system and the frontend pipeline), the HTTP client with the shared components
> every screen will use (`WEB-02`), the landing page (`WEB-03`) and the first product screens
> (`WEB-04`: start page that routes, organization list and creation, organization page with the
> switcher, invitation acceptance). The pipeline of that commit is green (10 of 10 check runs).
> The merge of pull request 100 had failed in one browser test out of 474 because the
> accessibility check of the tests themselves could read a notice in the middle of its fade-in;
> pull request 101 fixed the check, which now analyses the page at rest.
> On 2026-12-27 the project owner accepted `OBS-07`, `FND-08` and, conditionally, the PostgreSQL
> VEX, accepted ADR-010 and authorized the frontend, payments and, after the P0, asynchronous
> processing. `WEB-01`, `WEB-02`, `WEB-03` and `WEB-04` are merged but their formal acceptance is
> not recorded. The members and invitations screen (`WEB-06`) was merged by pull request 102 on
> 2026-12-28 (merge `db21dc7`, pipeline green); its formal acceptance is not recorded either. The
> projects screens, first part of `WEB-07`, were merged by pull request 103 on 2026-12-28 (merge
> `cfa8ef4`, pipeline green), and the task screens, second part (board, equivalent list, filters,
> creation, edition and changes of state), by pull request 104 on the same day (merge `00a584e`,
> pipeline green); the formal acceptance of `WEB-07` is not recorded. The dashboard of an
> organization (`WEB-05`), over a new summary endpoint, was merged by pull request 105, also on
> 2026-12-28 (merge `44292ab`, pipeline green); its formal acceptance is not recorded. The plan and
> usage page (`WEB-08`) was merged by pull request 106 on 2026-12-29 (merge `4180841`, pipeline
> green); its formal acceptance is not recorded. The audit trail and the organization settings, first
> part of `WEB-10`, were merged by pull request 107 on the same day (merge `bfebc70`, pipeline green),
> and the error pages, second part, by pull request 108 (merge `e61637e`, pipeline green); the formal
> acceptance of `WEB-10` is not recorded. The provider contract verified again (`PAY-00`, documentary
> part), the price of the PRO plan and the payment domain (`PAY-01`) were merged by pull request 109,
> also on 2026-12-29 (merge `99c8b14`, pipeline green); the formal acceptance is not recorded. The
> storage of payments (`PAY-02`: three isolated tables, idempotency, one open charge per
> organization) was merged by pull request 110, on the same day (merge `a87438c`, pipeline green);
> its formal acceptance is not recorded. The creation of charges through a simulated gateway
> (`PAY-03`) was merged by pull request 111, on the same day (merge `a0a4372`, pipeline green); its
> formal acceptance is not recorded. The confirmation of a payment and the activation of the PRO plan,
> in one transaction (`PAY-04`), were merged by pull request 112, on the same day (merge `b59798d`,
> pipeline green); the formal acceptance is not recorded. What triggers them, the reconciliation of
> payments without an outcome (first part of `PAY-06`), was merged by pull request 113, on the same day
> (merge `6f5acb0`); the formal acceptance is not recorded. In that merge one browser test found a defect
> of the interface that depends on when the typeface arrives, corrected by pull request 114 (merge
> `d78cb9c`, pipeline green). The audited operational treatment of payments (second part of `PAY-06`)
> was merged by pull request 115 (merge `6e93829`, on 2026-12-30 UTC, pipeline green); the formal
> acceptance is not recorded. The end of a PRO period in the audit trail (decision D2, the last part of
> `PAY-06`) was merged by pull request 116 (merge `fb1aaa1`, pipeline green), and the payment history
> (`PAY-10`), still without a screen, by pull request 117 (merge `b6a46f5`, pipeline green), both on
> 2026-12-30 UTC; the formal acceptance of either is not recorded. The endpoint that receives the
> notifications of the payment provider (`PAY-05`) was merged by pull request 118 (merge `fe5b28b`,
> pipeline green), with three defects found and corrected during the triage of CodeQL alert 13; no
> real notification has been received. Pull request 119 (merge `6ad266b`, pipeline green) brought the
> correction of `R-20` (`GOV-43`), by which asking for another payment method asks the provider about
> the open charge, and the adherence audit. Pull request 120 (merge `607ca82`, on 2026-12-31 UTC,
> pipeline green) brought the correction of `R-19`: a change whose result is not known is no longer
> reported as if nothing had been saved. The history of a project (`PRJ-06`, API and screen), a P0
> requirement the audit found missing, was merged by pull request 121 (merge `c69a4aa`, on 2026-12-31
> UTC, pipeline green); its formal acceptance is not recorded. Financial privacy and observability
> (redacted logs and traces, payment indicators with a dashboard, and an alert for a confirmed
> payment that the provider denies) was merged by pull request 122 (merge `0d9adee`, on 2026-12-31
> UTC, pipeline green); its formal acceptance is not recorded. The owner also added boleto as a
> fourth payment method, which extends the original scope (`GOV-44`), and changed the language of the
> technical comments to Brazilian Portuguese (`GOV-42`). The 128 requirements of the blueprint were
> checked against the code on the same day ([traceability](BLUEPRINT_TRACEABILITY.md)).
> The Pix adapter for PagBank (`PAY-07`) was merged in pull request 123 (2027-01-02, pipeline green);
> its formal acceptance is not recorded. The credit card adapter (`PAY-08`) was merged in pull
> request 124 (2027-01-02, pipeline green); its formal acceptance is not recorded. Neither has ever
> called the provider: no sandbox account exists yet. The purchase screen (`WEB-09`) was merged in pull
> request 125 (2027-01-02, pipeline green after one rerun); its formal acceptance is not recorded. The debit card
> authenticated by the bank (`PAY-09`), switched off by default, was merged in pull request 126
> (2027-01-02, pipeline green); its formal acceptance is not recorded. The translation of the technical
> comments (`GOV-42`) was merged in pull request 127, and the visual identity of the interface (`GOV-47`) in pull
> request 128, both on the same day (pipeline green). `main` is the default branch
> and is protected: pull request and eight required checks (`EXT-06`); the two checks added by
> `WEB-01` are not required yet (`EXT-08`).

**Última atualização:** 2027-01-02 · **Estado do repositório:** `main` em `5169268` (PRs até o 128
integrados pelo responsável), com o pipeline verde ([verificação](#verificação-da-main-depois-do-pr-128)).
No merge do PR 113, 1 dos 1.600 testes de navegador tinha falhado por um defeito real da interface no
telefone, sem relação com o conteúdo do PR; o PR 114 o corrigiu
([causa e correção](#verificação-da-main-depois-do-pr-113)). No merge do PR 100, 1 dos 474
testes de navegador tinha falhado por um defeito do verificador de acessibilidade dos próprios
testes, e não de uma tela; o PR 101 corrigiu o verificador, que passou a analisar a página em
repouso ([causa e correção](#verificação-da-main-depois-do-pr-100)). A `main` tem todo o backend previsto antes de
pagamentos (identidade, isolamento, organizações com suspensão, membros, convites, projetos,
tarefas, plano e consumo, auditoria, API de integração de leitura, contrato OpenAPI 3.1, proteção
da borda HTTP e observabilidade), a fundação da interface e o cliente HTTP com os componentes
compartilhados. Em 2026-12-26 o responsável aceitou 12 entregas, os sete motivos do
`ORG-04` e o ADR-019. **Em 2026-12-27** aceitou o `OBS-07`, o `FND-08` e, de forma condicionada, o
VEX do PostgreSQL; aceitou o ADR-010 e autorizou, em sequência, frontend, pagamentos e, depois do
aceite do P0, processamento assíncrono (`GOV-37` a `GOV-41`). A fundação da interface (`WEB-01`)
foi integrada no PR 97: duas páginas servidas pela aplicação, o Design System inicial e o pipeline
do frontend. O cliente HTTP e os componentes compartilhados que toda tela vai usar (`WEB-02`) foram
integrados no PR 98. A landing page (`WEB-03`) foi integrada no PR 99. As primeiras telas de produto
(`WEB-04`: início que encaminha, lista e criação de organização, página da organização com o
seletor e aceite de convite) foram integradas no PR 100. O aceite formal do `WEB-01`, do `WEB-02`,
do `WEB-03` e do `WEB-04` ainda não foi registrado. A tela de membros e convites (`WEB-06`) foi
integrada no PR 102, em 2026-12-28 ([registro](#membros-e-convites-web-06),
[verificação da `main`](#verificação-da-main-depois-do-pr-102)); o aceite formal dela também não
foi registrado. As telas de projetos, primeira parte do `WEB-07`, foram integradas no PR 103, em
2026-12-28 ([registro](#projetos-web-07-primeira-parte),
[verificação da `main`](#verificação-da-main-depois-do-pr-103)), e as de tarefas, segunda parte, no
PR 104, no mesmo dia ([registro](#tarefas-web-07-segunda-parte),
[verificação da `main`](#verificação-da-main-depois-do-pr-104)); o aceite formal do `WEB-07` ainda
não foi registrado. O dashboard (`WEB-05`), sobre uma rota de resumo nova, foi integrado no PR 105,
também em 2026-12-28 ([registro](#dashboard-da-organização-web-05),
[verificação da `main`](#verificação-da-main-depois-do-pr-105)); o aceite formal dele não foi
registrado. A página do plano e do consumo (`WEB-08`) foi integrada no PR 106, em 2026-12-29
([registro](#plano-e-consumo-web-08),
[verificação da `main`](#verificação-da-main-depois-do-pr-106)); o aceite formal dela não foi
registrado. A auditoria e as configurações, primeira parte do `WEB-10`, foram integradas no PR 107, em
2026-12-29 ([registro](#auditoria-e-configurações-web-10-primeira-parte),
[verificação da `main`](#verificação-da-main-depois-do-pr-107)), e as páginas de erro, segunda parte, no
PR 108, no mesmo dia ([registro](#páginas-de-erro-web-10-segunda-parte),
[verificação da `main`](#verificação-da-main-depois-do-pr-108)); o aceite formal do `WEB-10` ainda não
foi registrado. Os pagamentos começaram em 2026-12-29 pelo contrato do provedor (`PAY-00`), pelo preço no
catálogo e pelo domínio da cobrança (`PAY-01`, [registro](#preço-no-catálogo-e-domínio-de-pagamentos-pay-01)),
integrados no PR 109, no mesmo dia ([verificação da `main`](#verificação-da-main-depois-do-pr-109)); o aceite
formal ainda não foi registrado. A persistência dos pagamentos (`PAY-02`) foi integrada no
PR 110, também em 2026-12-29 ([registro](#persistência-de-pagamentos-pay-02),
[verificação da `main`](#verificação-da-main-depois-do-pr-110)); o aceite
formal não foi registrado. A criação de cobranças com provedor simulado (`PAY-03`) foi integrada no
PR 111, no mesmo dia ([registro](#criação-de-cobranças-com-provedor-simulado-pay-03),
[verificação da `main`](#verificação-da-main-depois-do-pr-111)); o aceite formal não foi registrado. A
confirmação do pagamento com a ativação do PRO, numa transação só (`PAY-04`), foi integrada no PR 112, no
mesmo dia ([registro](#confirmação-do-pagamento-e-ativação-do-pro-pay-04),
[verificação da `main`](#verificação-da-main-depois-do-pr-112)); o aceite formal não foi registrado. Quem a
dispara é a reconciliação dos pagamentos sem desfecho, primeira parte do `PAY-06`, integrada no PR 113, no
mesmo dia ([registro](#reconciliação-dos-pagamentos-sem-desfecho-pay-06-primeira-parte),
[verificação da `main`](#verificação-da-main-depois-do-pr-113)); o aceite formal não foi registrado. O
tratamento operacional auditado do que ela não resolve sozinha, segunda parte do `PAY-06`, foi integrado no
PR 115, em 2026-12-30 (UTC) ([registro](#tratamento-operacional-dos-pagamentos-pay-06),
[verificação da `main`](#verificação-da-main-depois-do-pr-115)); o aceite formal não foi registrado. O fim do PRO
na trilha de auditoria (decisão D2), última parte do `PAY-06`, foi integrado no PR 116, no mesmo dia
([registro](#fim-do-pro-na-auditoria-pay-06-decisão-d2),
[verificação da `main`](#verificação-da-main-depois-do-pr-116)); o aceite formal não foi registrado. O histórico
de pagamentos (`PAY-10`), só para o Proprietário e ainda sem tela, foi integrado no PR 117, no mesmo dia
([registro](#histórico-de-pagamentos-pay-10),
[verificação da `main`](#verificação-da-main-depois-do-pr-117)); o aceite formal não foi registrado. As
notificações do provedor (`PAY-05`) foram integradas no PR 118, em 2026-12-30, com três
achados corrigidos na triagem do alerta 13 do CodeQL, que a análise do commit corrigido já não aponta
([registro](#notificações-do-provedor-de-pagamento-pay-05)); o aceite formal não foi registrado. Não
existe integração com um provedor real, e nenhuma chamada ao PagBank foi feita. Em 2026-12-30 o responsável
aprovou a correção do `R-20` (`GOV-43`), integrada no PR 119
([registro](#troca-de-meio-de-pagamento-r-20-gov-43)), acrescentou o boleto como quarto meio de pagamento (`GOV-44`) e
passou os comentários técnicos para o português brasileiro (`GOV-42`). Na mesma data, os 128 requisitos do blueprint foram
conferidos contra o código ([auditoria de aderência](#auditoria-de-aderência-ao-blueprint-v31)). A correção do
`R-19`, autorizada na mesma data, foi integrada no PR 120, em 2026-12-31 UTC
([registro](#resultado-desconhecido-de-uma-gravação-r-19), [verificação da `main`](#verificação-da-main-depois-do-pr-120)).
O histórico do projeto (`PRJ-06`), lacuna do P0 achada na auditoria, foi integrado no PR 121, também em 2026-12-31 UTC
([registro](#histórico-do-projeto-prj-06), [verificação da `main`](#verificação-da-main-depois-do-pr-121)); o aceite
formal não foi registrado. A privacidade e a observabilidade financeira, autorizadas na mesma mensagem, foram integradas
no PR 122, em 2026-12-31 UTC ([registro](#privacidade-e-observabilidade-financeira)). Em 2027-01-02 entraram o Pix (`PAY-07`, PR 123),
o cartão de crédito (`PAY-08`, PR 124), a tela de contratação (`WEB-09`, PR 125) e o cartão de débito, desligado por padrão
(`PAY-09`, PR 126). No mesmo dia, os comentários técnicos ficaram todos em português (`GOV-42`, PR 127) e a interface ganhou
identidade visual própria (`GOV-47`, PR 128). O aceite formal dessas entregas não foi registrado.
`main` é a branch padrão e está protegida: PR obrigatório e oito checks (`EXT-06`); os
dois checks criados pelo `WEB-01` ainda não são obrigatórios (`EXT-08`).

Ordem e recorte de PRs: [`DELIVERY_PLAN.md`](DELIVERY_PLAN.md) · Requisitos:
[`product/PRD.md`](product/PRD.md) · Decisões: [`adr/README.md`](adr/README.md) · Requisitos do
Blueprint v3.1 e onde cada um é coberto: [`BLUEPRINT_TRACEABILITY.md`](BLUEPRINT_TRACEABILITY.md).

## Legenda de status

| Status | Significado |
|---|---|
| `Pendente` | Não iniciado |
| `Em andamento` | Iniciado, Definition of Done não demonstrada |
| `Entregue para revisão` | Produzido e verificado pelo autor; aguarda aceite do responsável |
| `Concluído` | Definition of Done demonstrada e aceita |
| `Aguardando decisão` | Depende de decisão do responsável pelo projeto |
| `Bloqueado` | Depende de fator externo identificado |

Um item só passa a `Concluído` com evidência registrada na coluna correspondente. "Teste
escrito" não é evidência; "teste executado, com resultado" é.

## Decisões abertas

> Auditoria do backend contra o Blueprint em 2026-12-26: [`BACKEND_AUDIT.md`](BACKEND_AUDIT.md) (percentual, conformidade por seção, pendências antes do frontend e as decisões D-A a D-F).

| ID | Decisão | Recomendação | Impacto se não decidir | Status |
|---|---|---|---|---|
| GOV-01 | **Blueprint v3.1** (17/12/2026): recebido e lido integralmente em 2026-12-20; conciliado em [`BLUEPRINT_TRACEABILITY.md`](BLUEPRINT_TRACEABILITY.md). O arquivo fica fora do repositório (SHA-256 `7608a5ec5bb11ff19e022b625805210fe03a0964e6025a3fb5524ed031c4df11`) porque contém rótulos internos de planejamento que o próprio blueprint proíbe publicar. **Resta decidir:** versionar ou não uma cópia sanitizada | Não versionar o original; se a consulta pelo repositório for desejada, versionar uma cópia sem os rótulos internos em `docs/blueprint/` | Quem não tem o arquivo depende apenas da matriz de rastreabilidade | Conciliação `Entregue para revisão`; cópia sanitizada `Aguardando decisão` |
| GOV-04 | Preço e período fictícios do PRO | R$ 49,90 por 30 dias, pagamento único, sem renovação automática | Bloqueava `PAY-01`. O catálogo do `ENT-01` foi entregue sem preço nem período, que entram com `PAY-01` | **Decidido em 2026-12-27**, conforme a recomendação (`GOV-38`, em "Decisões tomadas"); gravado no catálogo pelo `PAY-01`, em 2026-12-29 |
| GOV-05 | Matriz RBAC, máquina de estados de tarefas e de pagamentos | Propostas em [`product/ACCESS_CONTROL_MATRIX.md`](product/ACCESS_CONTROL_MATRIX.md), [`product/DOMAIN_RULES.md`](product/DOMAIN_RULES.md) e [ADR-005](adr/ADR-005-contextual-rbac.md) | Bloqueia `TSK-01`, `PAY-01`. **A parte da matriz RBAC foi decidida em 2026-12-22 (`GOV-25`)** e está na matriz do `ACC-01`. **Q6 decidida em 2026-12-24:** ao remover um participante de um projeto, as tarefas dele ficam sem responsável na mesma transação, com o histórico preservado (implementação com o `PRJ-05`/`TSK`). **Q7 decidida em 2026-12-24:** novas permissões e scopes M2M adiados; a API de integração segue deny-by-default e não tem rota de projetos. **Máquina de estados de tarefas decidida em 2026-12-25:** `TODO`, `IN_PROGRESS`, `BLOCKED`, `DONE`, `CANCELED`; transições do diagrama mais `BLOCKED → DONE`; reabertura só `DONE → IN_PROGRESS`; `CANCELED` terminal; MEMBER responsável altera somente o estado (o progresso é o próprio estado: nenhum requisito aprovado define campo de progresso), sem título, descrição, prazo ou responsável; a remoção do participante desatribui suas tarefas na mesma transação, com auditoria; projeto arquivado deixa as tarefas em somente leitura para operações de negócio. **Estados de pagamento aprovados em 2026-12-27:** `CREATED`, `AWAITING_PAYMENT`, `PROCESSING`, `CONFIRMED`, `DECLINED`, `EXPIRED` e `CANCELED`, os quatro últimos terminais; o responsável pediu transições explícitas e testadas em todas as combinações, que vão ao aceite com o `PAY-01` ([máquinas de estado](architecture/data/state-machines.md), seção 2) | `Decidido`; transições de pagamento implementadas e testadas no `PAY-01`, a aceitar com ele |
| GOV-26 | Retenção das chaves de idempotência do provisionamento: prazo e mecanismo de expurgo | ADR-014 diz que as chaves expiram e deixou o prazo para o `ORG-02`; nenhum prazo foi aprovado e não há agendador. Recomendação: 30 dias, expurgo por job agendado quando houver mecanismo de jobs (`MSG`); até lá as linhas são mantidas, sem dado pessoal (só identidade, chave e hash) | Não bloqueia `ORG-02`; bloqueia o expurgo | `Aguardando decisão` |
| GOV-27 | Nome de exibição para colaboração e atribuição de tarefas. **Objetivo aprovado em 2026-12-23** (origem no provedor OIDC, persistência mínima, atualização no login, sem chamada ao provedor por colaborador, sem API administrativa). **Mecanismo de escrita pendente:** a runtime só insere identidades e não pode lê-las, então não consegue atualizar o nome sem um mecanismo novo. Análise em [identidade global](architecture/GLOBAL_IDENTITY.md), seção 11.1 | Claim: escopo dedicado com só a claim `name` (sem o `profile` padrão). Escrita: **W1** função restrita de escrita, `SECURITY DEFINER`, em schema e role próprios, alterando só `display_name` (recomendada, exige ADR); W2 contexto de identidade na transação; W3 histórico só de inserção; W4 nome só no primeiro registro. Leitura por lookup restrito aos membros ativos da organização da transação | Colaboração e atribuição de tarefas com pessoas identificadas por UUID; não bloqueia `ACC-03` | **Decidida em 2026-12-23: W1** ([ADR-015](adr/ADR-015-display-name-writer.md)); implementação entregue para revisão em PR |
| GOV-28 | Prazo de validade do convite (`ACC-03`). A regra de domínio propõe 7 dias, marcados "a confirmar" (D5) | 7 dias, constante do domínio, calculada com relógio injetável; expiração derivada da data, sem job ([convites](architecture/INVITATIONS.md)) | Bloqueia `ACC-03` | **Decidida em 2026-12-23: 7 dias**, a partir do instante da criação, com relógio injetável; implementação no `ACC-03` |
| GOV-29 | Quem lista os convites de uma organização (`ACC-03`). A matriz tem criar e revogar, mas nenhuma ação de leitura; sem listar, a revogação só é possível com o identificador devolvido na criação | Nova ação `INVITATION_LIST` para OWNER e ADMIN (quem administra convites), com endereço, papel, estado efetivo, validade e quem convidou; nunca token ou hash. ADMIN vê convites de OWNER, sem poder revogá-los. Alternativas: reutilizar `MEMBER_LIST` (expõe endereços ao MANAGER, rejeitada) ou não listar (revogação inviável) | Bloqueia a listagem e torna a revogação pouco usável | **Decidida em 2026-12-23**: `INVITATION_LIST` para OWNER e ADMIN; ADMIN vê convites de OWNER e não os revoga; implementação no `ACC-03` |
| GOV-30 | Como o aceite (`ACC-04`) prova que a pessoa autenticada é a destinatária. O login pede só `openid`; o aplicativo não recebe e-mail | **(A)** escopo dedicado com `email` e `email_verified`, comparação do endereço normalizado no aceite, `email_verified` obrigatório, e-mail não gravado na identidade (recomendada); (B) só a posse do token (contraria FR-ACC-05); (C) convite por identidade existente (exige buscar pessoas entre clientes) ([convites](architecture/INVITATIONS.md), seção 8) | Bloqueia `ACC-04`; não bloqueia `ACC-03` | **Implementada no `ACC-04`**, aceito em 2026-12-23: escopo `nexus-verified-email` só no ID token, `email_verified` obrigatório, endereço normalizado, nada persistido |
| GOV-31 | Tempos da sessão do navegador (`IAM-06`): inatividade e limite absoluto. Nenhum valor tinha sido aprovado; o `IAM-02` adotou 30 min de inatividade e não havia limite absoluto | **30 min** de inatividade (igual ao padrão de inatividade do SSO do Keycloak) e **8 h** absolutas (uma jornada, abaixo das 10 h do SSO); ambos configuráveis (`NEXUS_SESSION_IDLE_TIMEOUT`, `NEXUS_SESSION_ABSOLUTE_TIMEOUT`). Alternativas e motivos na [sessão do navegador](security/BROWSER_SESSION.md), seção 3 | Os valores propostos ficam em vigor como padrão configurável até a decisão; não bloqueia nenhuma entrega | **Aprovada em 2026-12-23**: 30 min de inatividade e 8 h absolutas, padrões da configuração; valor vazio, inválido, zero ou negativo impede a subida (`BrowserSessionLifetimeTest`) |
| GOV-32 | Modelo do vínculo service principal ↔ organização (`IAM-05`): cardinalidade, onde fica, quem administra. O blueprint diz "vinculado a um tenant" (BP-SEC-06) | Tabela própria tenant-scoped, **um vínculo ativo por principal** (índice único parcial), leitura por função restrita, administração pelo operador via runbook testado; alternativas no [ADR-016](adr/ADR-016-service-principal-links.md) | `IAM-05` | **Aprovada em 2026-12-23** ([ADR-016](adr/ADR-016-service-principal-links.md) aceito): no máximo um vínculo ativo por client; uma organização pode ter vários clients; cadastro, revogação e revinculação pelo operador via runbook |
| GOV-33 | Convite de quem perdeu e depois recuperou a autoridade de convidar (`ACC-04`, ADR-017). Preferência de produto: não voltar a valer. Hoje volta, comprovado por sonda contra PostgreSQL | **(A)** remover ou rebaixar um membro revoga, na mesma transação, os convites pendentes que ele não pode mais conceder (muda o `ACC-02`, índice novo); (B) versão da membership gravada no convite (rejeitada); (C) revogar na tentativa recusada (não garante); (D) manter. Detalhes no [ADR-017](adr/ADR-017-invitation-acceptance.md) | Não bloqueia o `ACC-04`; até a decisão, convites de quem perdeu a autoridade devem ser revogados manualmente | **Decidida em 2026-12-23 (alternativa A) e aceita em 2026-12-24** pelo responsável: PR 60 integrado (`2237b8f`), CI (run 51485030562, tentativa 2) e CodeQL (run 51485030461) verdes. Afetados revogados atomicamente, autorizados preservados, recuperação sem reativação, histórico e vencidos intactos, auditoria sem token nem endereço, falha de auditoria desfaz a mudança ([ADR-017](adr/ADR-017-invitation-acceptance.md), [convites](architecture/INVITATIONS.md) seção 12) |
| GOV-11 | Aceite dos ADRs 001 a 012 | Aceitar ou devolver com ajustes, um a um | Implementação sem decisão registrada | **Parcial em 2026-12-27:** ADR-010 aceito (`GOV-37`); ADR-008 aceito como direção e ADR-009 aceito com condição (`GOV-40`). Continuam `Aguardando decisão`: ADR-000 a ADR-007 e ADR-011. O ADR-007 e o ADR-012 **foram conciliados com `GOV-38` e `GOV-39` em 2026-12-29**, no `PAY-00`, antes do primeiro código de pagamento; o ADR-012 está aceito para o P0 desde 2026-12-25 (`GOV-14`), e o aceite formal do ADR-007 continua pendente |
| GOV-12 | Prazo × escopo do P0 | Manter o escopo e tratar as datas como metas ([plano](DELIVERY_PLAN.md#4-caminho-crítico-e-riscos-de-prazo)) | Pressão de prazo sobre os gates de qualidade | `Aguardando decisão` |
| GOV-13 | Lacunas de produto encontradas no discovery simulado: prazo por tarefa (`due_date`), papel financeiro, auditor somente leitura | Avaliar no backlog; prazo por tarefa é candidato a P0 | Jornada da agência fictícia fica com contorno manual. **Prazo por tarefa decidido em 2026-12-24 e confirmado em 2026-12-25:** `due_date` opcional, data de calendário, sem notificações, lembretes ou jobs (implementação com o `TSK`). Papel financeiro e auditor somente leitura continuam fora | `Decidido em parte` |
| GOV-14 | Regras de nova contratação com PRO vigente e de reativação de projeto arquivado | Propostas no [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md) | Bloqueia `ENT-04`. **Decidido em 2026-12-25 para o P0:** PRO de 30 dias sem renovação automática; vigência começa na confirmação do pagamento; sem contratação antecipada com PRO vigente; a expiração preserva todos os projetos, que continuam editáveis e arquiváveis; novas criações respeitam a quota vigente; reativar projeto arquivado fica fora do P0; o período contratado continua correndo durante a suspensão da organização. **Pendências registradas para pagamentos (`PAY`), sem implementação agora:** confirmação tardia, pagamentos simultâneos, sobreposição de períodos, chargeback e reativação de assinatura suspensa; bloquear o checkout com PRO vigente **não** elimina cobrança duplicada (dois checkouts antes da primeira confirmação, confirmação que chega depois do vencimento), e isso precisa de tratamento próprio no `PAY` | `Decidido para o P0` |
| GOV-22 | Débito com 3DS × política de conteúdo. A decisão `GOV-20` proíbe curinga; a documentação do provedor orienta a não restringir domínios no desafio 3DS, porque os dos emissores variam ([ADR-007](adr/ADR-007-payment-integration-strategy.md), seção 11) | Decidir só com evidência do sandbox (política em modo somente-relatório). Se as origens não forem enumeráveis: isolar o desafio em documento próprio, usar o checkout hospedado como contingência para o débito, ou rever a regra só para esse passo | Impede de ligar o débito para clientes. Ele está pronto e vem desligado (`PAY-09`), e a página já manda a política em modo somente-relatório onde for ligado. Crédito e Pix não dependem | `Aguardando evidência` (depende de `EXT-03`) |
| GOV-46 | Mockito. O blueprint o lista entre as ferramentas de teste (`BP-STK-04`), e nenhum teste o usa: os dublês são escritos à mão e implementam as portas, então uma mudança de contrato já reprova na compilação. O [`CLAUDE.md`](../CLAUDE.md) proíbe dependência sem uso. Achado na auditoria de aderência, em 2026-12-30 | Registrar a exceção no [ADR-000](adr/ADR-000-version-baseline.md) e manter como está | Nada para. O requisito continua contado como divergência | `Aguardando decisão` |

## Decisões tomadas

Decisões do responsável pelo projeto que deixaram de estar abertas. O texto registra o que foi
decidido, quando, e onde a decisão passou a valer no repositório.

| ID | Decisão | Data | Onde vale | Contraponto registrado |
|---|---|---|---|---|
| GOV-02 | Spring Boot **4.1.4** (patch da linha 4.1 definida pelo blueprint), em PR dedicado, depois de revalidar release, BOM, requisitos, versões resolvidas, vulnerabilidades conhecidas, imagem, migrations e smoke | 2026-12-20 | Catálogo, lockfiles, `versions.lock`, [ADR-000](adr/ADR-000-version-baseline.md) ("Atualização aplicada"), [STACK](architecture/STACK.md) 2.1 e 7.2 | Nenhum CVE publicado foi encontrado para as versões substituídas (Trivy, base de 2026-12-20); o motivo é manutenção do patch, não vulnerabilidade confirmada. A linha 4.2 existe e não foi adotada |
| GOV-03 | Pacote base Java: **`com.guilhermedosantoss.nexus`** (grupo Gradle `com.guilhermedosantoss`). Substitui o prefixo `io.github.guilhermedosantoss`, que havia sido adotado provisoriamente no bootstrap | 2026-12-20 | Código de produção e de teste, `backend/build.gradle.kts`, [`CLAUDE.md`](../CLAUDE.md) seção 6, [arquitetura](architecture/ARCHITECTURE.md) seção 3 | O prefixo `com.` pressupõe, pela convenção do Java, um domínio controlado por quem publica. Sem efeito enquanto nenhum artefato for publicado em repositório público; se isso mudar, o namespace precisará ser comprovado |
| GOV-15 | O estado da **organização** e o estado da **assinatura** são independentes. Organização `SUSPENDED`: operações de negócio bloqueadas, dados preservados, assinatura inalterada. Assinatura: status gravados `ACTIVE` e `SUSPENDED` (este só por estorno ou chargeback confirmado); o vencimento do PRO **não é status gravado**, é derivado do período. PRO vencido não exclui projetos, tarefas nem histórico: a organização volta às restrições do FREE e, se tiver mais projetos ativos que o limite FREE, novas criações ficam bloqueadas até regularizar o consumo ou renovar. Pagamento pendente ou recusado não altera a assinatura | 2026-12-20 | [Máquinas de estado](architecture/data/state-machines.md) seções 3, 6 e 7; [regras de domínio](product/DOMAIN_RULES.md) 3.2, 3.5 e 3.7; [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md). Sem código ainda | Sem conflito com o blueprint: ele define os dois status e não diz o gatilho. Interpretação adotada e ainda não confirmada: o bloqueio da organização suspensa inclui leituras (`GOV-21`) |
| GOV-16 | Alcance dos papéis, sempre deny-by-default. **OWNER:** organização, membros, projetos, assinatura, pagamentos e auditoria. **ADMIN:** convites, membros não-owner, projetos da organização e auditoria; sem contratar plano, sem operação financeira, sem promover a OWNER. **MANAGER:** cria projetos e administra os que gerencia e as tarefas deles; sem administração global, sem operação financeira. **MEMBER:** lê projetos atribuídos e atualiza tarefas atribuídas. **VIEWER:** lê projetos autorizados, sem mutação | 2026-12-20 | [Matriz de acesso](product/ACCESS_CONTROL_MATRIX.md); [ADR-005](adr/ADR-005-contextual-rbac.md). Implementação em `ACC-01` | MANAGER restrito aos projetos que gerencia é mais restritivo que o texto literal do blueprint. "Membros não-owner" inclui outros ADMIN: um ADMIN pode rebaixar ou remover outro; o controle é a auditoria (`AUD`). As leituras que o blueprint não lista seguem em `GOV-05` |
| GOV-18 | Branch principal: `main` criada a partir do commit documental `88df1fa`, que é a raiz do repositório e passa a ser a baseline. Entregas chegam por Pull Request contra `main`, sem branch órfã, sem reescrita de histórico e sem merge feito pela automação | 2026-12-20 | Repositório; [plano de entrega](DELIVERY_PLAN.md); [estratégia de CI/CD](operations/CI_CD_STRATEGY.md) | `main` ainda não é o branch padrão nem está protegida (`EXT-06`): os gates rodam em todo PR, mas nada impede integrar com check vermelho, sem revisão ou fora de ordem (`R-10`) |
| GOV-19 | Dados do pagador: minimização. O checkout coleta só o que o contrato oficial do provedor exige para o meio escolhido, repassa ao provedor e não persiste dado pessoal sem finalidade definida; nada disso vai para log ou auditoria | 2026-12-20 | [ADR-007](adr/ADR-007-payment-integration-strategy.md) seção 10 (campo a campo: finalidade, retenção, proteção, log); [regras de domínio](product/DOMAIN_RULES.md) seção 4. O Pix pede só o documento, que vai ao provedor e não é guardado (`PAY-07`); os cartões são o `PAY-08` e o `PAY-09` | Quais campos de `customer` o provedor realmente exige só o sandbox prova; o prazo de retenção do registro de pagamento (sem dado do pagador) ainda não foi definido. Não é afirmação de conformidade com norma ou lei |
| GOV-20 | Política de conteúdo do checkout: restritiva. Política dedicada e mínima só na rota de checkout; nenhum curinga, `unsafe-inline` ou `unsafe-eval` como solução genérica; cada origem do provedor listada por diretiva, a partir da documentação oficial | 2026-12-20 | [ADR-010](adr/ADR-010-framework-free-frontend.md) item 8; [ADR-007](adr/ADR-007-payment-integration-strategy.md) seção 11. Implementação em `WEB-09` e `WEB-11` | A documentação oficial só confirma uma origem (`script-src` do SDK) e orienta a não restringir domínios no 3DS: conflito aberto em `GOV-22` |
| GOV-23 | Funções de lookup anteriores ao contexto de tenant: **alternativa A2 do ADR-013** como direção. Schema dedicado `lookup` de propriedade de `nexus_migrator`; função criada pela role de migrations, `EXECUTE` concedido a `nexus_app` antes da transferência para `nexus_lookup` com `CREATE` transitório no mesmo changeset; nada para `PUBLIC`; `search_path = pg_catalog, pg_temp`; runtime sem `BYPASSRLS` e sem acesso genérico entre tenants | 2026-12-20 | [ADR-013](adr/ADR-013-lookup-function-ownership.md) (status), [guideline de banco](../.junie/guidelines_database.md) seção 5 | **Aprovada pelo responsável em 2026-12-21**; ADR-013 com status `Aceito`. A aprovação é da decisão: infraestrutura em `main` (PR 17), validação com fixtures concluída, validação com tabela real parcial (só `identities`), capacidade funcional não concluída (`ISO-06`). Estado por dimensão no [ADR-013](adr/ADR-013-lookup-function-ownership.md#estado-da-decisão) |
| GOV-24 | Acesso da runtime às tabelas globais planejadas: **alternativa A para as duas**. `provisioning_requests`: runtime só com `INSERT`; o resultado anterior é lido por função de lookup restrita (receita do ADR-013), vinculada à identidade autenticada, ao tipo de operação e à `Idempotency-Key`; unicidade `(identity_id, operation, idempotency_key)`. `plans`: exceção **nominal** de `SELECT` das colunas do catálogo para `nexus_app`, sem escrita | 2026-12-21 | [ADR-014](adr/ADR-014-runtime-access-to-planned-global-tables.md), [classificação](architecture/GLOBAL_TABLES.md#31-acesso-da-runtime-a-provisioning_requests-e-plans-gov-24-decidida), [guideline de banco](../.junie/guidelines_database.md) | Decisão aprovada, sem tabela criada: `provisioning_requests` entra no `ORG-02` e `plans` no `ENT-01`, que provam os critérios do ADR. A função restrita limita, mas não elimina, o alcance de uma injeção de SQL na runtime |
| GOV-25 | Matriz de autorização: questões abertas do `GOV-16`. **A** — listar membros: OWNER, ADMIN e MANAGER com papel e status; MEMBER só na visão de colaboração (identificador público e nome de exibição, sem e-mail, emissor, sujeito, dado administrativo ou financeiro); VIEWER não lista; listar não concede administrar. **B** — plano e consumo (plano, limite de projetos ativos, usado, disponível) lidos pelos cinco papéis; nada financeiro, nenhuma alteração de plano. **C** — mais de um OWNER ativo; só OWNER concede OWNER; ADMIN nunca; nunca menos de um OWNER ativo, inclusive sob concorrência; alterações críticas auditadas quando os casos de uso existirem; o primeiro OWNER nasce no provisionamento. **D** — MEMBER não cria tarefa; atualiza o progresso das próprias. **E** — ADMIN não lê pagamentos | 2026-12-22 | [Autorização por papel](architecture/AUTHORIZATION.md#7-decisões-de-produto-gov-25), [matriz de acesso](product/ACCESS_CONTROL_MATRIX.md); matriz no `ACC-01` | A e D mais restritivas que a proposta anterior do documento de produto (VIEWER listando, MEMBER criando tarefas atribuídas a si). A proteção do último OWNER sob concorrência é critério do `ACC-02`. Implementação aceita com o `ACC-01` em 2026-12-23 |
| GOV-34 | Escopo da API de integração (`D-A` da [auditoria do backend](BACKEND_AUDIT.md)): leitura de projetos e tarefas com os scopes existentes (`projects:read`, `tasks:read`), vínculo ativo do service principal, isolamento, paginação e negação por padrão; nenhuma escrita | 2026-12-26 | `API-07` ([API de integração](architecture/INTEGRATION_API.md)) | A integração lê a organização inteira, como OWNER e ADMIN, porque age pela organização e não tem participações; escrita exige nova decisão e porta própria |
| GOV-21 | Organização suspensa: bloqueia toda operação de negócio humana e M2M; continua listada como `SUSPENDED` (`ORG-03`); só um operador autorizado da plataforma suspende e reativa, por runbook controlado e testado, sem rota HTTP administrativa no P0; a vigência do PRO continua correndo; nada é apagado; nenhuma membership é removida; a reativação não concede permissão revogada; auditoria obrigatória na mesma transação | 2026-12-26 | `ORG-04` ([suspensão](architecture/ORGANIZATION_SUSPENSION.md), [runbook](operations/runbooks/organization-suspension.md)) | O conjunto de motivos e o registro de operadores (`platform_operators`) foram propostos na implementação, porque nenhum modelo existia. **Os sete motivos foram aprovados em 2026-12-26**, sem alteração |
| GOV-35 | Privilégio de quem opera a suspensão (`ORG-04`): role própria sem `BYPASSRLS` e operador identificado pelo login do PostgreSQL (alternativa B), sem superusuário nas operações de rotina, sem identidade informada por argumento, `EXECUTE` restrito, `search_path` protegido | 2026-12-26 | `nexus_lifecycle` (dona das funções, privilégios por coluna e políticas presas a `app.tenant_id`) e `nexus_platform_operator` (só `EXECUTE`); operador = `session_user`; [suspensão](architecture/ORGANIZATION_SUSPENSION.md), [runbook](operations/runbooks/organization-suspension.md) | Implementado na branch `feat/platform-operator-role`; motivos de suspensão e reativação aguardam aprovação (suspensão, seção 3.1) |
| GOV-36 | Credencial de migrations fora da aplicação: job de migração separado, executado antes da aplicação; a aplicação só com a credencial de runtime e recusando subir com o schema atrasado; facilidade local preservada; reexecução e concorrência seguras | 2026-12-26 | [ADR-018](adr/ADR-018-separate-migration-job.md); serviço `migrate` do Compose, `./gradlew :backend:migrateDatabase` no host, `SchemaCurrencyCheck` com `lookup.missing_changesets` | Implementado na branch `feat/separate-migration-job` |
| GOV-37 | Arquitetura e identidade do frontend. **ADR-010 aceito:** uma página HTML por tela, ES Modules, HTML semântico, CSS próprio, Bootstrap 5.3, Vite 7, Node.js 22, Vitest, Playwright, frontend e BFF na mesma origem, CSP estrita, sessão por cookie, nenhum token OAuth no JavaScript. CSP aplicada desde o `WEB-01`; checks do frontend no pipeline. Identidade visual própria: azul profundo e índigo, destaques em violeta e azul mais vivos, superfícies neutras claras, verde, âmbar e vermelho semânticos, tipografia servida localmente, ícones consistentes sem emoji; WCAG 2.1 AA como mínimo | 2026-12-27 | [ADR-010](adr/ADR-010-framework-free-frontend.md); [interface web](architecture/WEB_FRONTEND.md); `WEB-01` a `WEB-12` | Dois refinamentos de implementação registrados no ADR: o build entra na imagem e não no jar, e a CSP usa `default-src 'none'`, mais restritiva que o texto. Os checks novos só barram o merge depois de entrarem no ruleset (`EXT-08`) |
| GOV-38 | Regras comerciais do PRO, para desenvolvimento e homologação. FREE: 5 projetos ativos. PRO: 50 projetos ativos, R$ 49,90, 30 dias, pagamento único, sem renovação automática. Meios: Pix, cartão de crédito à vista e cartão de débito com 3DS. Validade do Pix: 30 minutos, respeitando o que o PagBank de fato permitir. Sem contratação antecipada com PRO vigente. O período começa na confirmação válida do pagamento. A expiração preserva projetos, dados e histórico; acima da quota, novas criações são recusadas | 2026-12-27 | Encerra `GOV-04`; `PAY-01` a `PAY-09`, `WEB-08`, `WEB-09` | Preço fictício: nenhuma cobrança real está autorizada. Os 30 minutos do Pix vão no pedido ao PagBank (`PAY-07`); que ele os respeite, só o sandbox prova. O débito com 3DS continua condicionado a `GOV-22`: se o desafio exigir afrouxar a CSP, a decisão volta ao responsável com evidências antes de qualquer flexibilização |
| GOV-39 | Divergências financeiras no P0. **Pagamento tardio:** registrar a confirmação e a divergência sem perder histórico; não ativar automaticamente um período incompatível; alertar e encaminhar para tratamento operacional. **Pagamento duplicado:** nenhum segundo período; registrar a divergência; encaminhar para o procedimento de estorno. **Organização suspensa:** confirmar o pagamento válido e ativar o período contratado, preservando o bloqueio da organização. **Estorno e chargeback:** procedimento operacional auditado, sem movimentar dinheiro real. **Retenção:** nenhum registro financeiro é apagado durante a homologação | 2026-12-27 | `PAY-01`, `PAY-04` a `PAY-06`, `PAY-10`; fecha as pendências deixadas pelo `GOV-14` | A política definitiva de retenção continua aberta e precisa ser decidida antes de qualquer produção. "Tratamento operacional" no P0 é um runbook com registro auditável, não uma tela |
| GOV-40 | Processamento assíncrono e cache. Agendador de reconciliação financeira **no P0**, mínimo, protegido contra execução concorrente e processamento duplicado, sem RabbitMQ. ADR-008 (Outbox e RabbitMQ) aceito como direção, com implementação só depois de o P0 ser validado e aceito. ADR-009 (Redis) só com necessidade demonstrada por medição, e nunca como autoridade de autorização, quota ou confirmação financeira | 2026-12-27 | `PAY-06`; [ADR-008](adr/ADR-008-transactional-outbox-and-rabbitmq.md), [ADR-009](adr/ADR-009-tenant-scoped-redis-cache.md); `MSG`, `WHK`, `IMP`, `FLG` | O agendador do P0 roda dentro da aplicação, em uma instância. A proteção contra concorrência precisa valer no banco, e não em memória, para continuar correta com uma segunda instância (mesma ressalva do ADR-019) |
| GOV-41 | Endpoint agregado de resumo para o dashboard, com atualização do contrato OpenAPI: respeita tenant e permissões, sem N+1, sem carregar páginas inteiras para obter totais e sem revelar projeto que o chamador não pode ver | 2026-12-27 | `WEB-05`; `openapi/nexus-api.yaml` | Os totais de MEMBER e VIEWER dependem dos projetos de que participam: a consulta agregada precisa aplicar o mesmo recorte de visibilidade das listagens, e o custo disso seria medido com `EXPLAIN` antes de aceitar a entrega. **Atendido em 2026-12-28 (em revisão):** o recorte é o mesmo predicado SQL da lista de projetos, e a medição, com 1.053.500 tarefas, deu até 17,6 ms no maior caso ([resumo da organização](architecture/ORGANIZATION_SUMMARY.md), seção 6) |
| GOV-42 | Comentários técnicos de autoria do projeto em **português brasileiro**, no lugar do inglês: Java, JavaScript, CSS, HTML, SQL, YAML, Dockerfile, Compose, shell, workflows, testes, configuração e fontes de diagrama. Identificadores, contratos, códigos de erro, diretivas, licenças e commits continuam como são. Changeset já aplicado não muda para traduzir comentário | 2026-12-30 | [`CLAUDE.md`](../CLAUDE.md) seção 4.1; [`guidelines_java.md`](../.junie/guidelines_java.md) seção 8 | **Concluída em 2027-01-02** ([registro](#comentários-em-português-gov-42)). Ficam em inglês as migrations aplicadas e o que não é do projeto |
| GOV-43 | `R-20` aprovado com garantias. Antes de trocar o meio de um pagamento pendente (Pix ou boleto): consultar o provedor, conferir o estado real, preservar o identificador original e verificar se já há confirmação. Pagamento confirmado conclui a ativação. Resultado desconhecido bloqueia nova cobrança e vai para a reconciliação. Pendente: usar o cancelamento oficial, se existir; se não, só liberar com condição segura. **"Pendente" não garante que a cobrança nunca será paga** | 2026-12-30 | **Implementada**, integrada no PR 119 (merge `6ad266b`) ([registro](#troca-de-meio-de-pagamento-r-20-gov-43)); [ADR-007](adr/ADR-007-payment-integration-strategy.md), seção 5 | A documentação do PagBank não descreve o cancelamento de um Pix não pago, então vale a alternativa autorizada: esperar o vencimento confirmado. No boleto essa espera seria de dias: a política é decisão comercial a tomar antes do `PAY-12` |
| GOV-44 | **Boleto acrescentado ao escopo**, como quarto meio de pagamento: linha digitável, vencimento, visualização protegida, consulta, confirmação, reconciliação, retomada, vencido, pago com atraso e histórico. Sem juros, multa ou desconto inventados; só o Proprietário; ver ou baixar o boleto nunca conta como pagamento | 2026-12-30 | `PAY-12`; completa a `GOV-38` | **Amplia o escopo original do blueprint, que prevê três meios.** Antes do código: conferir na documentação oficial a identificação do pagador, o endereço, o vencimento e o sandbox. O impacto no percentual é apresentado à parte |
| GOV-45 | A API de integração (M2M) continua **só de leitura** para projetos e tarefas durante o P0. Nenhuma criação, alteração ou exclusão por ela | 2026-12-30 | Confirma a `GOV-34`. A criação esperada no discovery simulado (`VERT-FR-07`) segue marcada como não atendida em [`docs/fde/`](fde/REQUIREMENTS_TRACEABILITY.md) | Nenhum scope de escrita existe. Se um dia for aprovada, exige scopes novos, `Idempotency-Key` na criação, `If-Match` na alteração e a integração como autora na trilha de auditoria |
| GOV-47 | Refinamento visual completo da interface: identidade, marca, favicon, tipografia, paleta, gradientes controlados, componentes, ícones, animações úteis e responsividade, com inspeção visual de todas as telas. Preserva o Bootstrap personalizado e a arquitetura do ADR-010, respeita `prefers-reduced-motion` e não usa números, clientes ou depoimentos inventados | 2026-12-30 | Integrado na `main` em 2027-01-02, aceite formal não registrado ([registro](#refinamento-visual-da-interface-gov-47)); refina a identidade da `GOV-37` | A paleta passou de índigo para azul elétrico sobre azul profundo, com o violeta só no PRO. Entra uma segunda fonte, servida pela aplicação, e um tema para a tela de login do Keycloak |
| GOV-48 | Demonstração visual do produto: README refeito como apresentação, massa de dados sintéticos criada pela própria API, capturas e animação da aplicação em execução, galeria por jornada. Linguagem no presente, sem números, clientes ou funcionalidades inventados; pagamento simulado nunca é apresentado como homologado | 2026-12-30 | Entregue para revisão ([registro](#readme-e-demonstração-gov-48)) | O estado de cada capacidade sai do README e vai para [capacidades e situação](product/CAPABILITIES.md). Nenhum diagrama ou registro de auditoria foi removido |

## Pendências e bloqueios externos

| ID | Pendência | Necessário para | Dono |
|---|---|---|---|
| EXT-01 | ~~Blueprint v3.1 não anexado~~ — **resolvido em 2026-12-20**: arquivo recebido e lido integralmente | Conciliação normativa (`GOV-01`) | Encerrado |
| EXT-02 | ~~Documentação oficial do PagBank inacessível~~ — **resolvido em 2026-12-20**: `developer.pagbank.com.br` liberado em ambiente dedicado; contrato validado em documentação ([ADR-007](adr/ADR-007-payment-integration-strategy.md)) | `PAY-00` (parte documental) | Encerrado |
| EXT-03 | Conta e token de sandbox do PagBank; liberação de rede para `sandbox.api.pagseguro.com`, `sandbox.sdk.pagseguro.com` e `assets.pagseguro.com.br` | `PAY-00` (provas em sandbox), `PAY-07` a `PAY-11` | Responsável pelo projeto, com o [passo a passo](operations/PAGBANK_SANDBOX.md) (token por variável de ambiente, nunca no repositório) |
| EXT-04 | URL pública temporária para receber notificações do sandbox | `PAY-05`, `PAY-11` | Responsável pelo projeto, com o [passo a passo](operations/PAGBANK_SANDBOX.md#5-endereço-para-receber-notificações-ext-04) |
| EXT-05 | `docs.spring.io`, `spring.io`, `keycloak.org`, `quay.io`, `downloads.gradle.org` e `dl-cdn.alpinelinux.org` inacessíveis pela rede da sessão | Leitura de release notes; conferência do checksum do Gradle na página oficial; imagem do Keycloak pelo registro primário | Liberação de rede |
| EXT-06 | Tornar `main` o branch padrão (era `claude/quirky-gauss-50f6dz` até 2026-12-21) e protegê-la com checks obrigatórios; habilitar o relato privado de vulnerabilidades. Passo a passo e lista de checks na [estratégia de CI/CD](operations/CI_CD_STRATEGY.md#6-configuração-do-repositório). **Estado verificado em 2026-12-21, depois do PR 29:** branch padrão `claude/quirky-gauss-50f6dz`; `main` sem proteção e sem ruleset; merge commit, squash e rebase habilitados; a integração tem permissão de administrador, mas não altera configuração sem autorização. **PR 30** (`main` → branch padrão, aberto pelo responsável, 10 commits, 64 arquivos): sincronização redundante. A árvore da branch padrão é idêntica à do commit `1c0dc84` da `main` e os 5 commits exclusivos dela são merges cujo conteúdo já está em `main`; nada a preservar. Recomendação: fechar sem merge depois de tornar `main` a branch padrão. **Atualização depois dos PRs 31 e 32:** PR 30 fechado sem merge, com autorização (causa raiz do conflito: histórico cruzado criado pelas sincronizações, dois ancestrais comuns; nenhum conteúdo exclusivo na branch antiga). Troca da branch padrão autorizada, mas recusada à automação pelo proxy da sessão (HTTP 403): fica com o responsável. O pedido de autorização com a lista final de alterações está na [estratégia de CI/CD](operations/CI_CD_STRATEGY.md#63-pedido-de-autorização). **Auditoria de 2026-12-21, depois do PR 34:** autorização expressa recebida para a branch padrão e o ruleset `main-protection`; a escrita foi de novo recusada pelo proxy (HTTP 403, `Repository settings writes are not permitted through this proxy`); `main` continua sem proteção e sem ruleset. Efeito observado: a página inicial do repositório mostra a branch antiga, parada em `78526f8` (PR 26), e o botão "Compare & pull request" propõe a branch antiga como destino, o que gerou os PRs 35 (fechado sem merge, com autorização) e 36 (`main` → branch antiga, aberto, redundante) **Estado verificado em 2026-12-22:** a branch padrão passou a ser `main` (alteração feita pelo responsável). Existe um ruleset `main-protection`, mas com `enforcement: disabled`, sem branch alvo e só com as regras de exclusão e de force push; a proteção efetiva de `main` (`GET /rules/branches/main`) é vazia. Faltam ativar o ruleset, apontá-lo para `main` e acrescentar pull request obrigatório, resolução de conversas, merge commit e os seis checks (seção 6.2 da estratégia de CI/CD). PR 36 (`main` → branch antiga) fechado sem merge, com autorização **Verificado de novo em 2026-12-22, antes do `ACC-01`:** inalterado (ruleset `30183177` com `enforcement: disabled`, `conditions.ref_name.include` vazio, só `deletion` e `non_fast_forward`, sem bypass; `GET /rules/branches/main` vazio; `GET /branches/main/protection` 404). **Verificado em 2026-12-23:** ruleset `main-protection` ainda desativado, sem branch alvo e só com `deletion` e `non_fast_forward`; nenhuma regra efetiva em `main`. A configuração autorizada pelo responsável nesta data foi tentada pela API e recusada pelo proxy (`403`); passo a passo, campos exatos e validação na [estratégia de CI/CD, seção 6.3.1](operations/CI_CD_STRATEGY.md#631-passo-a-passo-para-proteger-a-main-ext-06). **Aplicado pelo responsável em 2026-12-26, conferido pela API em 2026-12-27:** ruleset ativo na `main`, sem exceções, com PR obrigatório, os oito checks do GitHub Actions, branch atualizada, só merge commit, sem force push e sem exclusão. **Falta só** habilitar o relato privado de vulnerabilidades (`enabled=false`). | `FND-08`, `FND-09`, `R-10` | Responsável pelo repositório: habilitar o relato privado de vulnerabilidades (seção 6.4 da estratégia de CI/CD) |
| EXT-07 | Triagem de três alertas altos do CodeQL, "Disabled Spring CSRF protection", nas três cadeias stateless de `HttpSecurityConfiguration` (linhas 161, 218 e 416 desde o `WEB-01`; eram 115, 164 e 264 quando os alertas foram abertos). **Configuração intencional, sem vulnerabilidade no contexto atual**: nenhuma dessas cadeias aceita credencial que o navegador envia sozinho nem cria sessão; o token só é lido do cabeçalho `Authorization`; a cadeia do BFF tem CSRF (`csrf.spa()`); um tripwire reprova cadeia com credencial de navegador sem CSRF. **Revisão de 2026-12-21, com os scopes do `IAM-03`:** conclusão mantida; o smoke prova contra o Keycloak real que Bearer não autentica a superfície do navegador e que o cookie não autentica a API. A API de code scanning continua respondendo `403` (consultada em 2026-12-21): número, estado e severidade não puderam ser lidos, e um `CodeQL` verde não prova ausência de alerta aberto. Texto de triagem individual por alerta na [seção 5 da revisão](security/HTTP_SECURITY_CHAINS.md#5-alertas-do-codeql) **Revisão refeita em 2026-12-23** sobre `8a4881f` ([seção 5.1](security/HTTP_SECURITY_CHAINS.md#51-revisão-de-2026-12-23-ext-07-refeita-do-zero)): toda rota de mutação acrescentada depois (provisionamento, nome da organização, papel e remoção de membros) está na cadeia do BFF com CSRF exigido e teste de regressão; nenhuma vulnerabilidade; API de code scanning ainda `403`. | `SEC-04`; o check `CodeQL` de qualquer PR que altere essas linhas fica vermelho até a triagem **Verificado em 2026-12-22:** a API de code scanning responde `403` para a integração desta sessão, então o estado dos alertas não é legível daqui; o CodeQL dos PRs 37 e 38 e dos merges em `main` terminou verde, sem alertas novos no código alterado. A triagem e a eventual dispensa continuam com o responsável **Quarto alerta, o de número 13, aberto em 2026-12-30** na cadeia das notificações do provedor (`PAY-05`): **corrigido no código**, e não dispensado. A exceção de CSRF ficou só no `POST` exato, e a análise do commit `23cc1b9` terminou sem alerta novo ([seção 5.5](security/HTTP_SECURITY_CHAINS.md#55-cadeia-das-notificações-do-provedor-pay-05-2026-12-30)). As conversas dele nos PRs precisam estar resolvidas para o merge: a do 118 já está; a do 119 depende da análise do commit novo ou do responsável. Os outros três estão hoje nas linhas 176, 234 e 479 | Responsável pelo repositório: dispensar cada alerta como **Won't fix** com o texto correspondente |
| EXT-08 | Acrescentar ao ruleset `main-protection` os dois checks criados pelo `WEB-01`: `Frontend lint, tests and build` (workflow `CI`) e `Analyze (javascript-typescript)` (workflow `CodeQL`). Rodam em todo PR e na `main`, mas ainda não barram o merge; só podem ser escolhidos depois de terem rodado uma vez, o que já aconteceu: rodaram no PR 97 e no merge `6915497`, com sucesso ([passo a passo](operations/CI_CD_STRATEGY.md#631-passo-a-passo-para-proteger-a-main-ext-06)) | Que uma interface quebrada ou um alerta de JavaScript bloqueie a integração. O PR do `WEB-02` já roda os dois, mas pode ser integrado com eles vermelhos enquanto não forem obrigatórios | Responsável pelo repositório (ação administrativa; a sessão não altera regras do repositório) |
| INC-01 | **Resolvido em 2026-12-23.** Secret scan vermelho em todo run novo de 2026-12-22 a 2026-12-23. **Causa:** o commit `96f6182` (PR 42, fechado sem merge) tem, num teste, um correlation id sintético que o Gitleaks classifica como `generic-api-key` (falso positivo: valor de 14 caracteres usado só como identificador de log; não é credencial). O conteúdo foi republicado sem o valor no PR 43 e integrado. O commit **não** está na `main`, mas continua alcançável pela branch `feat/transactional-audit`, e o CI varre **todas** as branches (`fetch-depth: 0`, `refs/heads/*`). **Critérios de exclusão comprovados** (PR fechado, nenhum PR dependente, nenhum conteúdo exclusivo, valor sintético). Exclusão autorizada pelo responsável em 2026-12-22 e **bloqueada nesta sessão** (API `403` do proxy; `git push --delete` recusado pelo classificador). **Ação:** excluir a branch `feat/transactional-audit` (Branches do repositório) e reexecutar os jobs falhos do run 51023687100. Excluir a branch não apaga o commit do GitHub (fica no PR 42), o que é aceitável por não ser segredo. Processo corrigido: varredura no modo do CI antes do push e retirada de branch substituída ([guideline de Git](../.junie/guidelines_git.md), seção 2.2); o job passa a mostrar regra, arquivo, linha, commit e fingerprint com o valor redigido **Encerramento:** o responsável excluiu a branch pelo próprio terminal; `git ls-remote` vazio e API com `Branch not found`. Varredura no modo do CI num clone limpo da `main` em `5db4de7` (40 branches, 0 tags; `96f6182` ausente): 87 commits, nenhum achado. Reexecução do job no run 51230798983 (tentativa 2): 87 commits, `no leaks found`. Nenhuma exceção, regra ou escopo alterado | Atingido: secret scan verde na `main`; aceites registrados | — |
| INC-02 | **Resolvido em 2026-12-26.** **Encerramento comprovado:** a branch `feat/openapi-contract` foi excluída pelo responsável (`git ls-remote` vazio; API `Branch not found`); o conteúdo funcional chegou à `main` pelo PR 78 (`ad31d88`, conteúdo idêntico ao head `3c33558`, os 6 commits ancestrais da `main`); Gitleaks num clone limpo do GitHub com o escopo do CI (69 branches e histórico completo) sai com código 0 e nenhum achado, sem exceção nem supressão; o CI da `main` em `ad31d88` (run 51891513064) tinha falhado no Gitleaks porque rodou às 03:38, quando a branch antiga ainda existia (o log mostra os dois commits do exemplo), e passou por completo na única reexecução do job. Os commits sinalizados sobrevivem só em `refs/pull/79/head`, um PR aberto da branch antiga e fechado sem merge; o CI não varre refs de PR, como no `INC-01`. **Prevenção automatizada:** gate pré-push versionado ([`PRE_PUSH_GATE.md`](operations/PRE_PUSH_GATE.md)). **Histórico:** O exemplo de token de convite que escrevi no contrato OpenAPI (`InvitationAPI` e `openapi/nexus-api.yaml`, um valor sintético de 43 caracteres) foi classificado pelo Gitleaks como `generic-api-key` (falso positivo: valor inventado, nunca credencial). Os commits `a2ba580` e `21f4ebc` foram publicados na branch `feat/openapi-contract` antes da correção. **Falha de processo:** a varredura rodou antes do push, mas o comando encadeado não parou no aviso. **Contenção:** nenhum run foi disparado (o CI só roda em PR e em push para a `main`); o conteúdo foi republicado na branch `feat/openapi-browser-contract` com o exemplo `exemplo-de-token-de-uso-unico`, idêntico no resto; varredura no modo do CI, com todas as branches remotas exceto a antiga, sem achados. **Ação do responsável:** excluir a branch remota `feat/openapi-contract`, sem PR e substituída; só então o PR do `API-03` é aberto, porque o CI varre todas as branches. Processo: o push passa a depender do código de saída do Gitleaks, nunca da leitura da última linha |

## Restrições permanentes

- Sem microsserviços no P0; sem JPA/Hibernate ORM, MongoDB, Kafka, Undertow, React, Angular, Vue
  ou TypeScript.
- Sem JWT em `localStorage`/`sessionStorage`; Redis nunca é autoridade.
- Sem imagens `latest`, versões `SNAPSHOT` ou dinâmicas.
- Sem cobrança real, operação em produção ou recurso faturável sem autorização explícita.
- Máquina de desenvolvimento de referência com 4 GB de RAM.
- Sem rótulos de trabalho por ordem cronológica numerada; `P0`/`P1`/`P2` apenas como prioridade.
- Dados sintéticos e empresas fictícias; nada é apresentado como experiência com cliente real.

## Microtarefas por capacidade

### Governance & Discovery (`GOV`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| GOV-06 | Instruções permanentes e diretrizes | `CLAUDE.md` e 12 arquivos em `.junie/`; tabela de consulta por tipo de trabalho | — | `Entregue para revisão` | Arquivos no repositório; verificação de nomenclatura executada |
| GOV-07 | Documentação de produto | Visão, personas, PRD, jornadas, casos de uso, hipóteses e métricas, backlog, riscos | — | `Entregue para revisão` | [`docs/product/`](product/) |
| GOV-08 | Discovery de cliente (simulado) | Duas organizações fictícias: briefs, stakeholders, requisitos, onboarding, homologação, UAT | — | `Entregue para revisão` | [`docs/fde/`](fde/README.md) |
| GOV-09 | Arquitetura inicial e ADRs | Visão de arquitetura, C4, sequências, modelos de dados, ADR-000 a ADR-014 | — | `Entregue para revisão` | [`docs/architecture/`](architecture/ARCHITECTURE.md), [`docs/adr/`](adr/README.md); diagramas Mermaid validados por parser |
| GOV-10 | Estratégias e plano | Testes, segurança, modelo de ameaças, CI/CD, plano de PRs | — | `Entregue para revisão` | [`testing/`](testing/TEST_STRATEGY.md), [`security/`](security/SECURITY_STRATEGY.md), [`operations/`](operations/CI_CD_STRATEGY.md), [`DELIVERY_PLAN.md`](DELIVERY_PLAN.md) |
| GOV-17 | Conciliação com o Blueprint v3.1 | Matriz requisito × documento; divergências resolvidas ou registradas como decisão aberta; referências entre ADRs verificadas | GOV-01 | `Entregue para revisão` | [`BLUEPRINT_TRACEABILITY.md`](BLUEPRINT_TRACEABILITY.md); verificações de nomenclatura, links e diagramas reexecutadas (ver registro de testes) |

### Engineering Foundation (`FND`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| FND-01 | Build: Gradle Wrapper, Kotlin DSL, Version Catalog, Dependency Locking, toolchain Java 21, Spotless, `versions.lock` | `./gradlew clean check` executa; lockfiles gerados; formatação verificada; `STACK.md` atualizado com o build real | GOV-02, GOV-03 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: gate completo executado em 2026-12-26 (`clean check --no-build-cache`), lockfiles em modo estrito regenerados no PR 80, `spotlessCheck` no `check`. `./gradlew clean build --no-build-cache` → `BUILD SUCCESSFUL`, 13 tasks, 93 testes, 0 falhas; Gradle 8.14.9 com checksum; 3 lockfiles em modo estrito; `spotlessCheck` no `check`; [`versions.lock`](../versions.lock) protegido por teste; [STACK](architecture/STACK.md) seção 7 |
| FND-02 | Aplicação mínima e esqueleto dos módulos | Contexto Spring sobe; health responde; pacotes dos módulos criados | FND-01 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: `ApplicationHealthIntegrationTest` no gate de 2026-12-26; nove módulos com `domain`/`application`/`adapter`. `ApplicationHealthIntegrationTest` (3 testes); 9 módulos com `domain`/`application`/`adapter` documentados em `package-info`; contratos `UseCase`, `UnitUseCase`, `NullaryUseCase` em `shared`; aplicação inicia em ~2,5 s no container |
| FND-03 | Regras ArchUnit | Domínio puro, direção de camadas, fronteiras de módulos, ausência de ciclos, dependências proibidas; uma violação proposital falha o build | FND-02 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: `ModularMonolithArchitectureTest` (18) e `ArchitectureRulesDetectionTest` (35, violações propositais reprovadas) no gate de 2026-12-26; a proibição de JPA segue provada pelo lockfile, sem fixture. 13 regras aplicadas ao código (`ModularMonolithArchitectureTest`, 14 testes), 12 delas **provadas contra violações propositais** em fixtures (`ArchitectureRulesDetectionTest`, 25 testes); a proibição de JPA/Hibernate não tem fixture porque exigiria a dependência proibida no classpath. Regras de tipo monetário e de logging ficam para quando houver código que as exercite |
| FND-04 | PostgreSQL, roles, Liquibase, HikariCP e anotações de teste | Roles `nexus_migrator`, `nexus_app`, `nexus_lookup`; migrations com a role correta; runtime conecta como `nexus_app`; teste com PostgreSQL real | FND-02 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: `DatabaseFoundationIntegrationTest` no gate de 2026-12-26 com PostgreSQL real; três roles separadas. Roles provisionadas por `infra/postgres/init/` (fora do Liquibase); `DatabaseFoundationIntegrationTest` (15 testes, PostgreSQL 17.12 real): runtime = `nexus_app`, sem `SUPERUSER`/`BYPASSRLS`/DDL, não lê o histórico de migrations, não conecta nos bancos de manutenção e não recebe `EXECUTE` em funções novas por padrão; changeset de base `EXECUTED`; anotação `@IntegrationTest`. **RLS e tabelas de negócio não fazem parte desta entrega** |
| FND-06 | Dockerfile multi-stage e conjunto core do Compose | Imagem não-root; healthchecks; limites de memória; digests fixados; `.env.example` sem segredos; containers inicializam | FND-04 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: imagem não-root, healthchecks, limites, digests (`InfrastructureImagePinningTest`, 8) e Compose `healthy` usados por todos os laboratórios de 2026-12-26; a medição no notebook de 4 GB é o `FND-10`, à parte. `docker compose up --wait` → 3 containers `healthy`; app como `10001:10001`, filesystem somente leitura, sem capabilities; limites 512/384/768 MiB; imagens por tag e digest (teste de build); `scripts/smoke-test.sh` 12/12. Não executado no notebook de 4 GB nem em arm64 |
| FND-07 | Higiene do repositório | `.gitignore`, `SECURITY.md`, `.editorconfig`, README inicial | — | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: `.gitignore`, `SECURITY.md`, `.editorconfig`, `.dockerignore`, `.env.example` e README presentes. `.gitignore`, [`SECURITY.md`](../SECURITY.md), `.editorconfig`, `.dockerignore` e README com quickstart |
| FND-08 | Pipeline de PR | Build, testes, ArchUnit, formatação e nomenclatura como gates; execução real conferida | FND-03, FND-04 | `Concluído` | **Desbloqueado em 2026-12-27:** a `main` exige os oito checks (`EXT-06`), então o critério "como gates" está cumprido. **Aceito em 2026-12-27** pelo responsável, condicionado à confirmação de que as regras estão de fato aplicadas à `main`, porque pipeline verde sozinho não prova proteção. **Confirmado pela API em 2026-12-27** (`GET /rules/branches/main` e `GET /rulesets/30183177`): ruleset `main-protection` ativo sobre a branch padrão, sem ator de exceção, com `deletion`, `non_fast_forward`, `pull_request` e `required_status_checks` (oito contextos, branch atualizada exigida). Não tinha sido aceito no lote D-B (2026-12-26) por falta dessa proteção. Workflow `CI` executado no GitHub em 2026-12-20 sobre o commit `b5664d8` ([execução 1](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50590342931), disparo manual): 5 jobs, todos `success` — nomenclatura, build e testes, Gitleaks, Trivy e imagem com smoke test. Exercitado também pelo gatilho `pull_request` em três PRs e pelo `push` em `main` (tabela "Pipeline no GitHub Actions"). O bloqueio com um check vermelho de verdade ainda não foi observado |
| FND-09 | Scanners e SBOM | CodeQL, Gitleaks, Trivy e CycloneDX executando; achados triados | FND-08 | `Bloqueado` | **Não aceito no lote D-B (2026-12-26): bloqueado por `EXT-07`: CodeQL, Gitleaks, Trivy e SBOM executam em todo PR, mas os alertas do CodeQL não foram triados porque a API responde `403` à integração; o critério "achados triados" não está cumprido.** No GitHub: Gitleaks, Trivy (`filesystem` e `image`) e CodeQL `java-kotlin` ([execução 1](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50590345156)) concluíram com `success`; SBOM publicado como artefato `backend-sbom-cyclonedx`. Triagem local em [STACK](architecture/STACK.md) 7.6. **Os alertas do CodeQL não puderam ser lidos pela integração desta sessão (HTTP 403)**: conferir a aba Security do repositório |
| FND-10 | Validação na máquina de referência (4 GB) | `./gradlew :backend:test`, `docker compose up --wait` e `scripts/smoke-test.sh` executados no notebook; consumo de memória registrado; ajuste de limites se necessário | FND-06 | `Em andamento` | **Simulação com limite imposto pelo kernel em 2026-12-26** ([performance](testing/PERFORMANCE.md), seção 6; `scripts/performance/memory-budget-simulation.sh`): ambiente do zero, smoke e `:backend:test` com recompilação completa, todos dentro de um cgroup. Com 4 GiB: pico residente 2.141 MiB, 0 OOM, limite nunca atingido. Com 2,75 GiB (1,25 GiB reservados ao sistema e à IDE, como premissa): pico de 2.198 MiB, 0 OOM. Nenhum ajuste de limite necessário. **Não é a medição no notebook:** CPU e disco desta máquina, daemon do Docker fora do cgroup. A execução no notebook continua com o responsável, com o mesmo script |
| FND-11 | Entradas declaradas dos testes que leem arquivos do repositório | Todo arquivo fora de `backend/` lido por teste é entrada da tarefa Gradle; leitura não declarada falha o teste; alterar o arquivo reexecuta a tarefa; o gate do CI executa os testes sem reaproveitar resultado em cache | FND-01, FND-08 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: `RepositoryFilesTest` (3); `readsRepositoryFiles` cobre os arquivos lidos pelos testes, inclusive os do PR 80. Defeito reproduzido antes da correção (catálogo de erros quebrado e `:backend:test` em `UP-TO-DATE`) e ausente depois (`ProblemCatalogTest` falha); `readsRepositoryFiles` em `backend/build.gradle.kts`; `RepositoryFilesTest` (3 testes); job `backend` com `--no-build-cache`. Ver [registro](#entradas-declaradas-das-tarefas-de-teste-fnd-11) |
| FND-12 | Veredito do pipeline em cada commit de `main` | Todo commit integrado em `main` termina com execução própria de `CI` e `CodeQL` (sucesso ou falha), nunca `cancelled` por causa do merge seguinte; em PR, a execução superada continua sendo cancelada | FND-08 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: grupo de concorrência por SHA em `push`, cancelamento só em PR (`ci.yml`); os merges `11dffec`, `ad31d88`, `06b8f2c` e `20e959b` têm `CI` e `CodeQL` próprios concluídos. Defeito observado: sete dos oito merges de 2026-12-20 ficaram com `CI` e `CodeQL` cancelados. Grupo de concorrência por commit em `push`, cancelamento só em `pull_request`. Ver [auditoria](#auditoria-dos-pull-requests-e-de-main) |
| FND-13 | Dependências do build sem esgotar o limite do Maven Central | O pipeline não baixa do Maven Central, a cada job, dependências que não mudaram; uma resposta HTTP 429 não reprova um PR que não mudou o build | FND-08, EXT-06 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, dentro dos critérios demonstrados. Separado por dimensão. **Correção implementada e integrada:** PR 21 (`af2f5ee`, cache do Gradle gravado só por `push` em `main`; cache de camadas do BuildKit) e PR 25 (`1c0dc84`, imagem do CI montada com o JAR que o job `backend` testou, por `build-contexts`, sem Gradle nem Maven Central dentro do Docker). **Cache confirmado em `main`:** no run [50747186974](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50747186974) o job `backend` restaurou `gradle-dependencies` e gravou de novo (`Cache mode: write`), o job da imagem importou o cache de camadas gravado pela execução anterior e o smoke passou (27 de 27). **Cache confirmado em PR:** no PR 27 ([run 50749435803](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50749435803)) o job `backend` restaurou o cache `gradle-dependencies` gravado pela `main` e não gravou nada ("Cache is read-only: will not save state"); o job da imagem importou o cache de camadas da `main` e montou a imagem com o JAR testado. **Correção em PR:** o passo de patches do sistema operacional ficava congelado pelo cache; a data UTC entrou na chave dele (`OS_PATCH_DATE`), provado localmente (mesmo dia `CACHED`, dia seguinte refeito). **Risco externo residual:** o 429 do Maven Central não foi eliminado. Os jobs `backend` e `CodeQL` ainda baixam do Maven Central quando o cache falta ou um lockfile muda, e a primeira execução depois de uma mudança de dependência continua exposta. Mitigação: cache, nenhum download duplicado e uma reexecução por job. Sem mirror, sem retry automático, sem desligar locking ou scanners ([registro](#consolidação-de-identidade-pipeline-e-recuperação)) |
| FND-14 | Teste de upgrade de migrations com dados | Changelog da versão anterior aplicado, dados gravados, versão atual aplicada; dados, schema, isolamento e checksums conferidos no gate de todo PR e da `main` (`BP-QLT-04`) | FND-09, ISO-02 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `test/migration-upgrade`). `MigrationUpgradeIntegrationTest` (2) com PostgreSQL real: parte do schema de 59 changesets com linhas em todas as tabelas, aplica os 11 seguintes pelo job de produção e confere que nenhum valor mudou, que o catálogo é idêntico ao de uma instalação nova e que cada organização só vê os seus dados. Changesets já aplicados são guardados por `db/released-changesets.lock`. Quatro mutações mortas. Lacuna achada na revisão final do backend: nenhuma microtarefa agendava este requisito |

### REST Standards & Contracts (`API`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| API-01 | Problem Details (RFC 9457) e correlation id | `type`, `title`, `status`, `detail`, `instance`, `code`, `correlationId`; nenhum stack trace ou SQL na resposta | FND-02 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, dentro dos critérios demonstrados. [Catálogo de erros](api/ERROR_CATALOG.md). Um handler global (`bootstrap.error`) responde `application/problem+json` também para falhas anteriores aos controllers (cadeias de segurança e dispatch de erro do container); vocabulário sem HTTP em `shared.domain.error`. Provado por 128 testes novos (unitários, integração e contrato), entre eles: mensagem de exceção e SQL nunca chegam à resposta (teste confirmado por mutação), provedor de identidade fora do ar responde `503` e não `401`, catálogo publicado igual ao código. Uma revisão independente apontou 13 achados (1 alto, 6 médios, 6 baixos); 12 corrigidos com teste e 1 registrado como `API-06` (ver registro de testes). Smoke test na imagem empacotada: 18 de 18. Limites: `429` fica com `SEC-02`; `400` do próprio container não segue o contrato; `details` de Bean Validation testado só no handler, porque a dependência entra com o primeiro contrato REST |
| API-02 | Paginação por cursor | Ordenação determinística, limite padrão e máximo, cursor opaco e validado, sem vazamento entre tenants | API-01 | `Concluído` | **Aceito em 2026-12-25** pelo responsável: o PR #64 foi integrado (`5702f07`, CI 51709770232 e CodeQL 51709770234 verdes) e a `main` em `60beaa7` está verde. O teste corrigido não revoga a leitora, continua revogando outro membro e incluindo um novo entre páginas, mantém a revogação do próprio ator em cenário separado (`aMemberRemovedBetweenPagesCannotReadTheNext`) e não depende da ordem aleatória dos identificadores (sempre há ao menos 3 candidatos depois da posição). **Implementado em 2026-12-24** e integrado na `main` em `1fdc7a3` (PR #61); branch `feat/cursor-pagination` ([paginação](api/PAGINATION.md)): `PageRequest<C>` (1 a 100, padrão 50, `limit + 1` linhas), `KeysetSlice<T>` (corte e próxima posição) e `OpaqueCursor` (Base64 estrito, até 128 caracteres, vinculado à lista e ao filtro), usados por membros, colaboradores e convites; consultas keyset sem `OFFSET` nem `COUNT`, sem mudança de SQL. Cursores de membros e colaboradores passaram a ser distintos por lista e por filtro. A lista das organizações da pessoa (`ORG-03`) segue sem paginação, por decisão. `CursorPaginationHttpIntegrationTest` (16), unitários (21); 4 de 4 mutações reprovadas; medições até 10 mil linhas por organização; **revisado em 2026-12-24**: sem código morto (`MemberPageRequest` e `InvitationPageRequest` removidos, sem referências), sem N+1 (uma instrução por página e uma para os nomes em lote), sem `COUNT`; teste novo prova que cursores de convites emitidos antes continuam válidos; incompatibilidade dos cursores antigos de membros e a recuperação do cliente documentadas; medições refeitas com colunas reais, três organizações e páginas primeira, intermediária e profunda ([paginação](api/PAGINATION.md), seção 5) |
| API-03 | OpenAPI 3.1 e verificação de deriva | Contrato versionado em `openapi/`; gate que compara o gerado com o versionado | PRJ, TSK, AUD | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: contrato versionado e gate de deriva (`OpenApiContractIntegrationTest`), gerador fora da produção (`ProductionClasspathTest`), exemplos validados (`OpenApiExamplesConformanceTest`); `main` em `06b8f2c` verde. **Revisão final integrada pelo PR 80 (`06b8f2c`; CI 51908908696 e CodeQL 51908908838 verdes); aguarda aceite.** **Integrado na `main` em `ad31d88`** (PR 78; CI 51891513064, verde na reexecução do Gitleaks, e CodeQL 51891513130). **Revisão final:** springdoc, `swagger-core` e Jackson 2 só nos testes, produção só com as anotações (`ProductionClasspathTest`); exemplos conferidos contra o Bean Validation e o domínio (`OpenApiExamplesConformanceTest`); códigos de sucesso conferidos contra a matriz de autorização (27 de 27). **Implementado em 2026-12-26**, branch `feat/openapi-browser-contract` ([contrato OpenAPI](api/OPENAPI.md)). springdoc 3.2.0 comprovado com o Boot 4.1.4 (ADR-000), só o starter da API, sem UI. `openapi/nexus-api.yaml` (OpenAPI 3.1.0) com as 28 rotas de `/app/api/v1`, login e logout: sessão e CSRF como esquemas de segurança, `tenantId`, paginação, `ETag`/`If-Match`, `Idempotency-Key`, erros por código com um exemplo cada e exemplos sintéticos. Erros comuns acrescentados por um customizador a partir do que a rota é; os da rota declarados com `@ProblemResponse`. Nunca servido: `/v3/api-docs` desligado em runtime e recusado a todo chamador. `OpenApiContractIntegrationTest` falha por deriva, rota ausente, operação incompleta, código fora do catálogo ou tipo interno vazado. Evidências no [registro](#contrato-openapi-31-api-03) |
| API-04 | `ETag`/`If-Match` e `Idempotency-Key` | Suporte compartilhado; `412` em versão divergente; comportamento de chave repetida conforme ADR-006 | API-01 | `Concluído` | **Aceito em 2026-12-24**: critérios conferidos e CI e CodeQL do merge `3dc5817` verdes (runs 51553622714 e 51553622666). Implementado em 2026-12-24, integrado na `main` em `3dc5817` (PR #62); revisado no mesmo dia contra o texto da RFC 9110 e da RFC 6585 ([precondições](api/CONDITIONAL_REQUESTS.md), seção 7). `VersionPrecondition` (adaptador) emite o `ETag` forte com a versão e o papel de quem lê (`"3.owner"`, porque o corpo mostra o papel) e converte o `If-Match` em `VersionCondition` (aplicação, sem tipo HTTP), avaliada pelo caso de uso depois da permissão e da associação (RFC 9110, 13.2.1). Lista e linhas repetidas avaliadas como a RFC define (basta uma tag corresponder); ausente ou `*` → `428 request.precondition_required` (o `*` por regra do Nexus, documentada), sintaxe inválida ou mais de 16 elementos → `400 request.invalid_precondition`; nenhuma tag que corresponda → `412` do recurso. A escrita fica presa à versão lida (`UPDATE … and version = :lida`). Dez alterações concorrentes da mesma versão: uma confirmada, nove `412`, um evento; no laboratório, oito `PATCH` simultâneos: um `200`, sete `412`. `Idempotency-Key` já existia no provisionamento (`ORG-02`) e não mudou |
| API-06 | Resposta já iniciada e desconexão do cliente | Falha depois que a resposta começou a ser enviada não gera segundo corpo; desconexão do cliente não é registrada como `500` nem conta na taxa de erro de servidor; teste que provoca a desconexão | Primeiro endpoint de resposta longa ou em partes | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/api-contract-consistency`), provado com rotas de teste que começam uma resposta e a interrompem, sem esperar um endpoint de produção. Defeito **reproduzido antes da correção**: a falha depois do início da resposta anexava o documento de erro ao corpo parcial. Agora a falha é registrada e devolvida ao container, que fecha a conexão sem terminar o corpo. A desconexão do cliente já era tratada pelo Spring MVC e passou a ser provada: nenhum log de erro, nenhum `5xx` na métrica `http.server.requests`. `ResponseInterruptionIntegrationTest` (2, socket real). Antes:  Achado baixo da revisão de `API-01`. Hoje não há endpoint que transmita em partes; o filtro de tradução já devolve ao container a exceção de resposta iniciada e a `IOException` ([catálogo de erros](api/ERROR_CATALOG.md), limites conhecidos) |
| API-05 | Auditoria de consistência dos contratos | Códigos HTTP, erros e paginação coerentes entre BFF e API de integração | Jornadas completas | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/api-contract-consistency`). Respostas: todo campo obrigatório, os anuláveis declarados (19 campos em 14 schemas), formatos (`uuid`, `date-time`, `date`, `email`, `uri`) e enums tirados dos enums do domínio. Requisições: limites do domínio lidos das constantes (antes o contrato publicava os limites brutos de transporte, como nome até 600 e mínimo 0). `OpenApiResponseConformanceIntegrationTest` valida respostas reais de todas as rotas com JSON contra o contrato; 5 mutações do contrato reprovadas. Coerência BFF e integração: mesmos schemas de resposta, parâmetros e códigos de negócio nas quatro leituras; diferem só os códigos da autenticação de cada superfície. [Contrato OpenAPI](api/OPENAPI.md) |
| API-07 | Leitura de projetos e tarefas pela API de integração | Quatro rotas `GET` em `/api/v1` com `projects:read` e `tasks:read`; vínculo ativo do service principal conferido a cada requisição; paginação por cursor; negação por padrão; nenhuma escrita; isolamento entre organizações; OpenAPI, testes de segurança e laboratório com Keycloak real | IAM-03, IAM-05, PRJ-02, TSK-02, API-02 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, com os critérios conferidos: quatro rotas `GET` e nenhuma outra no contrato e no catálogo de produção; `projects:read` e `tasks:read` exigidos; vínculo ativo conferido a cada requisição; cursor; negação por padrão (outro método recebe `403`); escrita recusada pelo próprio PostgreSQL; isolamento entre organizações; laboratório com Keycloak real reexecutado no mesmo dia (27 verificações). **Implementado em 2026-12-26** (decisão `D-A`, `GOV-34`; branch `feat/integration-read-api`). Quatro casos de uso `Default*ForIntegrationUseCase` sobre as mesmas consultas do navegador; porta `IntegrationTransactionRunner` só com leitura, implementada pelo executor que liga o tenant; catálogo de produção com as quatro rotas. Provas: `IntegrationProjectApiHttpIntegrationTest` (11), `IntegrationTransactionIntegrationTest` (5, escrita recusada pelo PostgreSQL), `IntegrationRouteCatalogTest` (lista exata), contrato OpenAPI regenerado; laboratório `scripts/integration-api-demo.sh` (27 verificações com o Keycloak real); 3 mutações reprovadas. [API de integração](architecture/INTEGRATION_API.md) |

### Identity and Access Management (`IAM`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| IAM-01 | Realm de desenvolvimento reproduzível | Clients BFF e M2M, issuer, audience, scopes, redirect URIs, logout, usuários sintéticos; sem segredos reais no repositório | FND-06 | `Concluído` | **Aceito** em 2026-12-21, com a `main` em `5b7d24a` e CI e CodeQL verdes (PR 31, `4eddd19`). Realm `nexus` importado no Keycloak 26.8.3 com clients `nexus-bff` (PKCE S256, redirect e post-logout exatos) e `nexus-integration-sample` (Client Credentials, audiência `nexus-api`); segredos e senha da pessoa sintética vêm do `.env`; issuer fixo; logout iniciado pelo RP validado no `IAM-02`. **Scopes e privilégio mínimo:** o realm declara só `basic`, `projects:read` e `tasks:read` (substitui `profile`, `email`, `roles`, `web-origins`, `acr`); `fullScopeAllowed: false` nos dois clients; scopes de leitura opcionais e só no client de integração. Medido no Keycloak real: antes, o token M2M levava audiência `account` com `manage-account`, papéis de realm e o IP do cliente; depois, só `iss`, `sub`, `aud`, `azp`, `scope`, `typ`, `iat`, `exp`, `jti`. `projects:write` e `profile` recusados (`invalid_scope`); password grant recusado nos dois clients; segredo errado `401`. `KeycloakRealmConfigurationTest` (12 testes) reprova qualquer alargamento; smoke com o Keycloak real em ambiente recriado: 34 de 34 ([ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md#decisões-de-implementação-iam-01-iam-03-2026-12-21)) |
| IAM-02 | BFF com sessão | Authorization Code + PKCE; cookie `HttpOnly`/`SameSite=Lax`; CSRF em mutações; rotação de sessão; logout; nenhum token acessível ao JavaScript | API-01, IAM-01 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, dentro dos critérios demonstrados. **Implementado, provado e integrado** (PR 23, `b56dcbc`; `main` em `1c0dc84`) ([sequência](architecture/sequence/authentication.md), [cadeias HTTP](security/HTTP_SECURITY_CHAINS.md), [ADR-004](adr/ADR-004-oidc-bff-and-resource-server.md#decisões-de-implementação-iam-02-2026-12-21), [diagrama 08](architecture/diagrams/README.md)). Cadeia própria (`/app/**` e rotas OIDC): Authorization Code com PKCE S256 (`requireProofKey`), `state`, `nonce`; ID token validado com as chaves limitadas do `SEC-06`; troca do código com timeouts; identidade registrada antes de a sessão existir; id de sessão trocado no login; cookie `NEXUS_SESSION` `HttpOnly`, `Secure`, `SameSite=Lax`; tokens só na sessão do servidor; CSRF por cookie `XSRF-TOKEN` e header; `POST /app/logout` com `204` e endereço de logout do provedor sem `id_token_hint`; recusas em `401 auth.login_failed`. Provas: `BrowserLoginIntegrationTest` (20), `CrossSiteRequestExposureIntegrationTest` (9, com o tripwire reforçado), 19 testes unitários novos e a jornada real contra o Keycloak no smoke test (27 de 27). Falhas reais no callback (2026-12-21, ambiente local): Keycloak parado `503` em 50 ms; PostgreSQL parado `503` em 11,2 s (tempo do pool de conexões, causa não isolada); nos dois casos nenhuma sessão autenticada e nenhum token na resposta. Limites: sem tempo absoluto de sessão; sessão em memória de uma instância; frontend ausente (`WEB-01`) ([registro](#login-pelo-navegador-iam-02)) |
| IAM-03 | Resource Server | Assinatura, expiração, issuer, audience e scopes validados | API-01, IAM-01 | `Concluído` | **Aceito** em 2026-12-21, com a `main` em `5b7d24a` e CI e CodeQL verdes (PR 31, `4eddd19`). O vínculo com o tenant continua no `IAM-05`, pendente. Assinatura, expiração, emissor e audiência já validados (`HttpSecurityIntegrationTest`). **Scopes:** `/api/v1/**` aplica uma lista fechada de operações (`IntegrationRouteCatalog`), cada uma com exatamente um scope comparado de forma exata, e nega todo o resto (`403` `auth.access_denied`, `Bearer error="insufficient_scope"`); sem token ou token inválido continua `401`. A produção não declara nenhuma operação até o `IAM-05`, e um teste reprova a primeira rota adicionada sem essa revisão. Provado com rotas de fixture (`IntegrationScopeAuthorizationIntegrationTest`, 14 testes: scope próprio, cruzado, ausente, parecido, método de escrita, rota não declarada, token expirado e de outra audiência, nenhum token nos logs), 4 mutações reprovadas, e no ambiente real: token com os dois scopes recebe `403` em rota de negócio; Keycloak parado mantém a validação pelas chaves em cache (`SEC-06`) e, ao voltar com chave nova, o token novo é aceito em até 30 s. **Fora do escopo:** vínculo com o tenant (`IAM-05`); decisão sobre o cabeçalho `resource_metadata` ([STACK](architecture/STACK.md) 4.7) |
| IAM-04 | Registro de identidade (`iss` + `sub`) | Identidade criada no primeiro acesso; endpoint de sessão atual | IAM-02, ISO-02 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, dentro dos critérios demonstrados. **Os dois critérios cumpridos.** Tabela, registro e proteção em `main` desde o PR 19 ([identidade global](architecture/GLOBAL_IDENTITY.md)). **Com o `IAM-02` (PR 23, em `main`):** a identidade é registrada no callback do login, com `iss` e `sub` do ID token validado, antes de a sessão existir (falha no registro: nenhuma sessão); `GET /app/api/v1/session` devolve `identityId` e `firstAccess`. Provado: primeiro acesso, acessos seguintes com a mesma identidade, dois logins simultâneos da mesma pessoa (uma identidade, um primeiro acesso), recusa sem registro, e contra o Keycloak real (identidade gravada com o issuer público) |
| IAM-05 | Vínculo service principal ↔ tenant | Token sem vínculo registrado é negado, mesmo com claim de tenant | IAM-03, ACC-01 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: PR 56 integrado (`8bc9578`), CI (run 51338468261) e CodeQL (run 51338468274) verdes; concorrência de dois vínculos ativos provada depois (consolidação). **Implementado em 2026-12-23** na branch `feat/tenant-service-principals` ([ADR-016](adr/ADR-016-service-principal-links.md), `GOV-32`). Tabela `service_principal_links` (RLS forçada, nenhum privilégio da runtime, um vínculo ativo por principal), função restrita `lookup.service_principal_link` que responde só pela organização perguntada, `IntegrationAccess` sem papel nem pessoa resolvido do `iss`/`sub` do token e da organização da rota, claims de tenant ignoradas; administração pelo [runbook](operations/runbooks/service-principal-link.md), cujo SQL é executado literalmente pelos testes. Provas: `ServicePrincipalLinkIntegrationTest` (6), `IntegrationAccessHttpIntegrationTest` (8, rota de fixture), `DefaultIntegrationAccessResolverTest` (5), inventário de privilégios efetivos; 7 de 7 mutações reprovadas, uma delas depois de o teste ganhar o caso "vinculado a A, rota B, claim A". **Fora do escopo:** operações de negócio da API de integração (nenhuma rota de produção aberta), contexto de transação e auditoria para máquinas, rotas de administração de vínculos |
| IAM-06 | Suíte de segurança de autenticação | Todos os cenários de sessão, CSRF e JWT da estratégia de testes | IAM-02, IAM-03 | `Concluído` | **Integrado na `main` pelo PR 53 (`f01219d`)**, com CI e CodeQL verdes; tempos aprovados no `GOV-31`. Limites da sessão do navegador aplicados por `BrowserSessionLifetimeFilter` na cadeia do BFF, antes do CSRF, com `Clock` injetado: 30 min de inatividade (renovada por requisição) e 8 h desde o login (nunca renovada; aprovada no `GOV-31`); no limite, sessão invalidada, contexto limpo, cookie apagado e `401 auth.session_expired`, inclusive em mutação com token CSRF válido. Os 18 cenários de sessão pedidos mapeados para testes na [sessão do navegador](security/BROWSER_SESSION.md), seção 4: novos `BrowserSessionLifetimeTest` (3), `BrowserSessionLifetimeFilterTest` (4), `BrowserSessionLifetimeIntegrationTest` (4, login real com relógio ajustável), `aRoleChangedDuringTheSessionAppliesToTheNextRequest`; 3 de 3 mutações reprovadas. Mecanismos separados (sessão local, tokens, SSO do Keycloak, logout local e federado, revogação) documentados. **Não existe:** encerramento iniciado pelo provedor (back-channel) e revogação de sessão por administrador |

### Tenant Isolation (`ISO`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ISO-01 | `TenantTransactionRunner` | `set_config('app.tenant_id', ?, true)` como primeiro comando; repositório fora de transação com tenant falha | FND-04 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, dentro dos critérios demonstrados. [Desenho, alternativas e provas](architecture/TENANT_TRANSACTION_CONTEXT.md). `TenantId` e `IdentityId` (UUID v4) em `shared.domain.tenant`; `TenantContext` em `shared.application.dto`; portas `TenantTransactionRunner` (`execute`, `read`, `run`) e `TenantTransactionGuard` em `shared.application.port`; adapter `JdbcTenantTransactionRunner` com `TransactionTemplate`. O tenant é vinculado por `select set_config('app.tenant_id', ?, true)` parametrizado, como primeiro comando, e o valor devolvido é conferido. Chamada aninhada só participa com o mesmo tenant; troca de tenant, escrita em transação somente leitura, transação aberta por fora e persistência fora de transação lançam `TenantTransactionViolationException` e condenam a transação inteira. Antes do commit o adapter recusa uma transação que o PostgreSQL já abortou (o driver não sinaliza; [STACK](architecture/STACK.md) 4.9). Provas: 46 testes unitários e de arquitetura e 41 de integração com PostgreSQL 17.12 real, role `nexus_app`, tabela de teste com `ENABLE` e `FORCE` (pool de uma conexão, sequência A → B → A, 480 transações concorrentes de 3 tenants); 9 alterações propositais do adapter derrubam entre 1 e 28 testes cada. Três regras novas no build: só o adapter demarca transação, só `access` cria `TenantContext`, só o adapter contém `app.tenant_id`; a regra que confina JDBC à persistência passou a cobrir a API do driver. **Ainda não há tabela de negócio nem endpoint tenant-scoped:** nenhum código de produção cria um `TenantContext` (`ISO-06`) e o repositório que chama a guarda chega com `ISO-02` |
| ISO-02 | Linha de base de RLS | `ENABLE` + `FORCE`, policy `USING`/`WITH CHECK`, grants mínimos; testes de catálogo | ISO-01 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, dentro dos critérios demonstrados. [Forma obrigatória, provas e trade-offs](architecture/TENANT_ROW_LEVEL_SECURITY.md). `TenantIsolationCatalog` (18 regras) aplicado ao schema migrado em todo build e provado contra uma relação quebrada por regra; 18 cenários entre duas organizações em `TenantRowLevelSecurityIntegrationTest` (runner de produção, role `nexus_app`, pool de uma conexão); plano com índice provado em `TenantPolicyQueryPlanIntegrationTest`. Nenhuma tabela de negócio existe ainda: a forma vale para as que vierem, e o build a exige. Ver [registro](#linha-de-base-de-row-level-security-iso-02) |
| ISO-03 | Lookups restritos | Funções `SECURITY DEFINER` de escopo mínimo; sem `BYPASSRLS`; sem acesso genérico | ISO-02, GOV-23 | `Concluído` | **Aceito pelo responsável em 2026-12-22**, dentro dos critérios comprovados (PR 34, `main` em `f4c0640`; CI e CodeQL verdes). O chamador da função de produção, com argumentos só do token validado, foi entregue no `ISO-06`. **Critério concluído no `ORG-06`:** `lookup.memberships_of_principal` no schema real, sobre `identities`, `memberships` e `tenants`, pela receita A2, declarada em `ApprovedLookupAccess.APPLICATION` (com as leituras por coluna `memberships (tenant_id, identity_id, role, status)` e `tenants (id, status)`); 9 testes em PostgreSQL real (`MembershipLookupIntegrationTest`): ativas, revogadas, ausentes, organização suspensa devolvida com o estado, várias memberships, três colunas, runtime sem leitura direta, declaração exigida pelos dois verificadores. **Antes:** schema `lookup` (provisionamento) e seus privilégios (changeset `tenant-isolation-restricted-lookup-schema`); `RestrictedLookupCatalog` (17 regras) e `ApprovedLookupAccess` no build; `TenantIsolationCatalog` aceita leitura do `nexus_lookup` só quando declarada; receita A2 executada pelo Liquibase 5.0.5 e função de memberships provada com fixture em PostgreSQL 17.12 (48 testes; [documento](architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md)). Em `main` desde o PR 17. **Primeira função de produção** no `IAM-04` (PR 19, em `main`): `lookup.identity_of_principal`, declarada em `ApprovedLookupAccess.APPLICATION`. Restauração de `pg_dump` verificada manualmente em 2026-12-21: preserva dono, ACL e `search_path` quando feita como superusuário; como role de migrations falha na transferência de propriedade ([ADR-013](adr/ADR-013-lookup-function-ownership.md#itens-não-verificados); procedimento no `VAL-03`). **Fora da Definition of Done do `ISO-03`:** lookups de convite e de cobrança chegam com `INV` e `PAY-05`. O vínculo com o token validado é do `ISO-06` |
| ISO-04 | Proteção das tabelas globais | `identities`, `plans`, `provisioning_requests` com grants e policies definidos e testados | ISO-02 | `Entregue para revisão` | **Fecha com o `PAY-02` (PR 110, na `main` desde 2026-12-29):** as três tabelas de pagamento são tenant-scoped, sem exceção no catálogo, e os 49 privilégios novos da runtime entraram na lista escrita; o histórico de estados só tem `INSERT`, e das divergências a runtime lê, desde o `PAY-10`, só o que o Proprietário vê. As vinte e duas tabelas da aplicação estão classificadas ([garantia de isolamento](architecture/ISOLATION_ASSURANCE.md), seção 1), entre elas a das notificações do provedor (`payment_notifications`, `PAY-05`) e a dos pagamentos que ele passou a negar (`payment_contradictions`, em revisão). **Fatia de `provisioning_requests` entregue com o `ORG-02` (em `main`):** declaração com a policy de registro, função restrita declarada, coluna `organization_id` para não confundir referência com chave de isolamento. **Fatia de `plans` entregue com o `ENT-01` (em `main`):** declaração nominal, regra `GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL` com fixture. **[Classificação](architecture/GLOBAL_TABLES.md) de toda tabela sem `tenant_id` do modelo** (finalidade, dono, dados, o que cada role pode e não pode, policies, critério). O teste de relações fora dos schemas verificados deixou de aceitar qualquer schema chamado `fixture_*`: aceita só os criados pelos testes, e um teste prova que um schema parecido com fixture e um schema novo são reportados. **Fatia de `identities` entregue com `IAM-04` (PR 19, em `main`):** `GlobalTableDeclaration` (finalidade, grants e policies exatos da runtime) e `GlobalTableCatalog` (7 regras, exigidas nos dois sentidos, uma fixture por regra); `TenantIsolationCatalog` só aceita como global o que tem declaração. Runtime só com `INSERT (id, issuer, subject)`. **`tenants` (`ORG-01`, em `main`):** classificada como raiz do tenant, não global, com regra nominal no verificador (`TenantRootDeclaration`, 4 regras novas, 5 testes com uma fixture por desvio) | **Consolidação de 2026-12-23 (em PR):** inventário do banco migrado com classificação, dona e privilégios de cada objeto ([garantia de isolamento](architecture/ISOLATION_ASSURANCE.md), seção 1); `EffectivePrivilegeInventoryIntegrationTest` fixa o privilégio **efetivo** de `nexus_app`, `nexus_lookup` e `PUBLIC` (direto, por coluna, herdado) contra uma lista escrita, nos dois sentidos (mutação de `GRANT` extra reprovada). **Todas as tabelas existentes estão classificadas e cobradas; falta só o que ainda não existe:** as tabelas de pagamento (`PAY-02`) **Nome de exibição (`GOV-27`, em PR):** `identities` ganhou `display_name`; a role `nexus_profile_writer` tem grants e policies exatos declarados em `GlobalTableDeclaration` e cobrados pelo `GlobalTableCatalog` nos dois sentidos; a função de escrita, o schema `identity_profile` e a role têm prova própria (`DisplayNameStoreIntegrationTest`); a leitura `lookup.display_names` está em `ApprovedLookupAccess` **Projetos (`PRJ-01`, em PR):** `projects` e `project_members` são tabelas do tenant com RLS forçado (`USING` e `WITH CHECK`), conferidas pelo catálogo; os privilégios efetivos novos da runtime (`INSERT` e `SELECT` por coluna em projetos, `INSERT` em atribuições, `SELECT`/`UPDATE` por coluna em `usage` e `SELECT` por coluna em `subscriptions`) entraram na lista escrita do `EffectivePrivilegeInventoryIntegrationTest` **Consulta e alteração de projetos (`PRJ-02`, `PRJ-03`, em PR):** privilégios efetivos novos na lista escrita (`SELECT` de `name`, `description`, `created_by`, `updated_at` e de `project_members`; `UPDATE` só de `name` e `description`); trigger `projects_stamp_revision` sem `EXECUTE` público. **Tarefas (`TSK-01` a `TSK-04`):** `tasks` tem `tenant_id` e não é tabela global; privilégios efetivos no inventário desde o `TSK-01`, inalterados pelo `TSK-02` ao `TSK-04`; verificadores de catálogo aceitam a tabela sem exceção **Auditoria (`AUD-03`, em PR):** `nexus_app` ganhou `SELECT` das nove colunas exibidas de `audit_events`, nunca de `correlation_id`; a lista escrita do inventário foi atualizada e um teste prova a ausência de `correlation_id`, `UPDATE`, `DELETE` e `TRUNCATE` |
| ISO-05 | Suíte adversarial | Todos os cenários obrigatórios; nenhum acesso cruzado obtém ou modifica dados; `EXPLAIN ANALYZE` das policies | ORG-02 | `Entregue para revisão` | **Fecha com o `PAY-02` (PR 110, na `main` desde 2026-12-29):** de A, os pagamentos de B são invisíveis e nenhum privilégio os alcança; A não escreve no histórico nem nas divergências de B, não compra em nome de alguém de B, e a cobrança em aberto de B não impede a de A; sem contexto, nada. Planos medidos de novo com `EXPLAIN ANALYZE`, incluídos os de pagamento. O cenário HTTP de pagamentos veio com a rota (`PAY-03`, PR 111): `PaymentHttpIntegrationTest`. **Fatia das tabelas que existem, integrada na `main` em 2026-12-22 (`7adf83d`).** `BusinessTablesIsolationIntegrationTest` (9): duas organizações criadas pelo caso de uso real, pool de uma conexão reutilizada; leitura só da própria organização e membros; leitura de B por identificador; associação a B em seis tabelas (`42501`); alteração e remoção de B; troca A → B → A sem contexto residual; rollback sem contaminação; `row_security = off` e `SET ROLE` recusados; sem contexto nada visível nem gravável; identidade alcança só o que a membership concede; lookup de idempotência não revela chave alheia. Mutação (policy de `subscriptions` com `WITH CHECK (true)`) reprovada por esta suíte e pelo verificador de catálogo. **Consolidação de 2026-12-23 (em PR):** `MultiOrganizationIsolationScenarioIntegrationTest` (8) com A, B, C suspensa e quatro pessoas pelos casos de uso, cada recusa com controle positivo; mapa dos 19 cenários exigidos ([garantia de isolamento](architecture/ISOLATION_ASSURANCE.md), seção 2); `RuntimeQueryPlansIntegrationTest` (6): `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` no contexto do tenant, organizações de 3 a 2.000 membros, nenhuma consulta examina linha de outra organização. **Todas as capacidades existentes cobertas; pendente só o que não existe:** pagamentos (`PAY-02`) **Convites (`ACC-03`, em PR):** cenário 18 provado por `InvitationsTableIntegrationTest` e pelas suítes de caso de uso e HTTP; planos da listagem e da liberação do endereço medidos como runtime **Projetos (`PRJ-01`, em PR):** `BusinessTablesIsolationIntegrationTest.aReachesNoneOfBsProjectsAndCannotMixThemWithItsOwn`: no contexto de A, nenhum projeto ou atribuição de B é lido; o contador de B não é alcançado (0 linhas); projeto ou atribuição em nome de B são recusados por RLS; FKs compostas recusam misturar projeto de A com membership de B (`23503`); sem contexto, nada é gravado. Planos `EXPLAIN (ANALYZE, BUFFERS)` das instruções da criação no registro de testes **Projetos, leitura e alteração (em PR):** de A, o `UPDATE` de nome não alcança projeto de B (0 linhas), as atribuições de B são invisíveis, e status, criador, organização, versão e datas recusam qualquer `UPDATE` (`42501`); a suíte `ACC-05` cobre listar, ler e alterar (16 rotas × 12 chamadores). **Fatia de tarefas (`TSK-04`, na `main` em `7c1d5ae`):** de A, as tarefas de B são invisíveis e nenhum privilégio da runtime em `tasks` as alcança (0 linhas); organização, projeto, criador, versão, datas e `DELETE` recusados (`42501`); inserir para B recusado pela policy; tarefa de A apontando para projeto, criador ou responsável de B recusada pela FK (`23503`); sem contexto, `42501`. `EXPLAIN ANALYZE` da policy de `tasks` como `nexus_app`: página por projeto em `Index Only Scan` com a policy no `Index Cond` (0,41 ms), tenant sem tarefas 0,21 ms, contagem de um tenant com 26.000 tarefas em varredura (escolha correta do planejador para 99,99% da tabela). Todas as tabelas de negócio existentes cobertas **Leitura da auditoria (`AUD-03`, em PR):** de A, a consulta nunca devolve evento de B, com ou sem filtro (`AuditTrailQueryIntegrationTest`); no banco restaurado, cada organização lê exatamente os próprios eventos |
| ISO-06 | `TenantAccessResolver` | Tenant da rota validado por membership ativa e organização ativa; `404` nos demais casos | ISO-03, ORG-06, IAM-04 | `Concluído` | **Aceito pelo responsável em 2026-12-22**, confirmado pela verificação final: integrado no PR 38 (`main` em `12f28b6`, árvore idêntica ao head `6a6e900`); CI 50996245242 e CodeQL 50996245418 verdes no commit de merge. Contrato `TenantAccessResolver` em `shared.application.usecase` (com `TenantAccess`, `AuthenticatedIdentity` e `TenantRole`); `DefaultTenantAccessResolver` em `access`, único criador de `TenantContext`; `FindActiveMembershipUseCase` e `JdbcActiveMembershipLookup` em `organizations`, uma instrução sobre `lookup.identity_of_principal` e `lookup.memberships_of_principal`; borda HTTP `TenantAccessArgumentResolver` (pessoa só da sessão do BFF, organização só da rota). Respostas: `404 tenant.not_found` (sem membership, revogada, inexistente ou de terceiros, uma só resposta), `403 tenant.suspended`, `403 tenant.service_principal_not_linked` (token de integração até o `IAM-05`), `503` com banco indisponível, `400` com identificador malformado. Sem cache, sem `ThreadLocal`; revogação e suspensão valem na requisição seguinte. 2 regras ArchUnit novas (nenhum módulo depende de `access`; só `access` cria `AuthenticatedIdentity`). 61 testes novos (25 unitários, 6 de arquitetura, 30 de integração), 10 de 10 mutações reprovadas, laboratório de desempenho ([resolução do tenant](architecture/TENANT_ACCESS_RESOLUTION.md); registro abaixo). **Fora do escopo:** matriz de permissões (`ACC-01`), vínculo de service principal (`IAM-05`), rotas de negócio. **Limitação declarada:** revogação confirmada durante uma operação já resolvida não a interrompe (janela de uma requisição) |

### Organizations & Tenant Provisioning (`ORG`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ORG-01 | Aggregate e ciclo de vida | Tenant id UUID v4, slug único, `ACTIVE`/`SUSPENDED` | ISO-02 | `Concluído` | **Aceito pelo responsável em 2026-12-21**, depois do CI verde da `main` em `69dbf07` (CI e CodeQL, 7 checks). **Integrado** (PRs 28 e 29). Agregado `Organization` identificado por `TenantId`; `OrganizationName`, `OrganizationSlug`, `OrganizationStatus`; tabela `tenants` com `CHECK` espelhando o domínio (paridade provada com 51 valores), `UNIQUE (slug)`, RLS `ENABLE` + `FORCE` com a policy canônica sobre `id`; runtime só `SELECT` e `INSERT (id, slug, name)`; nada para `nexus_lookup` e `PUBLIC`; regra nominal no verificador; porta `OrganizationRepository` e adapter JDBC. 56 testes unitários e 28 de integração novos, 9 mutações reprovadas; upgrade, reexecução e falha atômica verificados em runtime ([organização](architecture/ORGANIZATION.md)). **Fora do escopo:** caso de uso, endpoint e contexto de provisionamento (`ORG-02`); alteração de estado e concorrência de versão (`ORG-04`) |
| ORG-02 | Provisionamento atômico | Organização, identidade, membership OWNER, plano FREE, consumo e auditoria em uma transação; `Idempotency-Key`. A primeira organização é criada pela identidade autenticada, sem membership prévia; o OWNER inicial é a identidade da sessão. Herdado do ADR-014: idempotência por identidade, operação e chave, lida por função restrita | ORG-01, ORG-06, AUD-01, ENT-01, GOV-24 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: conteúdo na `main` desde `7adf83d`, critérios comprovados e `main` em `5db4de7` com CI (run 51230798983, tentativa 2) e CodeQL (run 51230799017) verdes. Demonstrado em laboratório. `POST /app/api/v1/organizations` (sessão, CSRF, `Idempotency-Key`, Bean Validation); contexto de provisionamento sem identificador de tenant (`TenantProvisioning` no `shared`, implementado em `access`); uma transação com registro de idempotência, organização, OWNER, FREE e consumo, auditoria por último; replay sem abrir a organização existente; `409` para chave reutilizada e slug ocupado. Provas: 15 cenários em PostgreSQL real (concorrência, 5 pontos de falha, privacidade), 8 HTTP, 16 unitários, 3 mutações, laboratório com Keycloak (24 verificações), migrations em banco vazio, upgrade e reexecução. **Pendente:** retenção das chaves (`GOV-26`); OpenAPI gerado (`API-03`); limite de criação por identidade (`SEC-02`) ([provisionamento](architecture/ORGANIZATION_PROVISIONING.md)) |
| ORG-03 | Consultas e configurações | Listar organizações da identidade; ler; alterar configurações permitidas | ACC-02, ISO-06 | `Concluído` | **Aceito em 2026-12-23** pelo responsável, com integração conferida: PR 50, `main` em `ba64eb1` (conteúdo idêntico ao head `f4e52c6`), CI 51287537646 e CodeQL 51287537563 verdes no commit de merge. Revisão final em "Aceite do `ORG-03`". Rotas do BFF `GET /app/api/v1/organizations` (lista da pessoa autenticada, com nome, slug, status e papel, por `lookup.organizations_of_principal`: uma instrução, só memberships ativas, suspensas mantidas com o status), `GET .../organizations/{tenantId}` (resolvedor + `ORGANIZATION_READ`, `ETag` com a versão) e `PATCH .../organizations/{tenantId}` (só OWNER, só o nome, CSRF, `If-Match` obrigatório; versão comparada e avançada no mesmo `UPDATE`, `412 organization.version_mismatch`; ator revalidado pelo lock do `ACC-02`; auditoria `organization.renamed` na mesma transação). Sem endpoint de troca de organização: a rota escolhe, a cada requisição. Changeset `organizations/organization-workspace.sql` (3 changesets). Provas: unitários, `OrganizationWorkspaceIntegrationTest` (12), `OrganizationWorkspaceHttpIntegrationTest` (12), planos medidos (2), catálogos e isolamento atualizados; 10 de 11 mutações reprovadas; laboratório `scripts/organization-workspace-demo.sh` 23/23 com Keycloak real. `ORGANIZATION_READ` aprovada; o `400` para `If-Match` ausente é contrato temporário até o `API-04` ([rastreabilidade](BLUEPRINT_TRACEABILITY.md), seção 3.3). [Espaço de trabalho](architecture/ORGANIZATION_WORKSPACE.md) |
| ORG-04 | Suspensão | Organização suspensa nega operações conforme regra definida | ORG-03 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (`GOV-21`, branch `feat/organization-suspension`). Procedimento atômico `change_organization_status` (estado, histórico e auditoria numa transação, só tranca `tenants`, versão incrementada), registro de operadores, motivos fechados, histórico só de inserção, runbook executado literalmente pelos testes; nenhum privilégio novo para a runtime. Provas: `OrganizationSuspensionIntegrationTest` (14), `OrganizationSuspensionHttpIntegrationTest` (5), suíte `ACC-05` com a suspensão real (329), laboratório de recuperação. [Suspensão](architecture/ORGANIZATION_SUSPENSION.md) **`GOV-35` implementado** (branch `feat/platform-operator-role`): operador com login próprio, sem superusuário. **Sete motivos aprovados em 2026-12-26**, como propostos |
| ORG-05 | Testes de concorrência e rollback | Duplicada, concorrente, falha parcial com rollback, idempotência | ORG-02 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: conteúdo na `main` desde `7adf83d`, critérios comprovados e `main` em `5db4de7` com CI (run 51230798983, tentativa 2) e CodeQL (run 51230799017) verdes. **Coberto pelos testes do `ORG-02`, em `main` desde `7adf83d`:** `OrganizationProvisioningIntegrationTest` em PostgreSQL real prova a requisição duplicada (replay sem segunda organização), 8 requisições concorrentes com a mesma chave (uma organização, uma execução), 6 concorrentes com o mesmo slug (uma vence, sem resíduo), falha parcial em 5 pontos com rollback total e retry com a mesma chave; `OrganizationProvisioningHttpIntegrationTest` prova o replay e os `409` por HTTP. |
| ORG-06 | Persistência de memberships | Tabela `memberships` tenant-scoped (PK `(tenant_id, identity_id)`, papel e status com `CHECK`, FKs para `tenants` e `identities`, policy canônica); função de produção `lookup.memberships_of_principal` criada no mesmo changeset pela receita do ADR-013 e declarada em `ApprovedLookupAccess`. Sem caso de uso e sem rota: a gestão de membros é do `ACC-02` | ORG-01, IAM-04 | `Concluído` | **Aceito pelo responsável em 2026-12-22.** Integrado no PR 34 (`main` em `f4c0640`; CI 50903380851 e CodeQL 50903380805 verdes). Agregado `Membership` (chave `(TenantId, IdentityId)`, `grant`/`restore`/`revoke`, `REVOKED` terminal), `MembershipRole` e `MembershipStatus`; porta `MembershipRepository` (`add`, `find`) e `JdbcMembershipRepository`, que traduz só `memberships_pkey` em `organization.membership_already_exists`. Changelog `organizations/memberships.sql`, três changesets: tabela com PK `(tenant_id, identity_id)`, FKs para `tenants` e `identities`, 4 `CHECK`, índice `(identity_id)`, `ENABLE` + `FORCE`, policy canônica, runtime com `SELECT` e `INSERT (tenant_id, identity_id, role)`; leituras do `nexus_lookup` por coluna; a função de lookup. 40 testes novos (11 de domínio, 11 de persistência com concorrência, 9 de RLS, 9 do lookup); 7 de 8 mutações reprovadas (a sobrevivente é equivalente hoje); upgrade, reexecução, falha no meio e recuperação exercitados ([memberships](architecture/MEMBERSHIPS.md); registro abaixo). **Fora do escopo:** caso de uso, endpoint, troca de papel e revogação persistida (`ACC-02`), resolvedor (`ISO-06`) |

### Memberships, Roles & Invitations (`ACC`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ACC-01 | Matriz de permissões | Centralizada, deny-by-default, teste que fixa todas as combinações | GOV-05, ISO-06 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: conteúdo na `main` desde `7adf83d`, critérios comprovados e `main` em `5db4de7` com CI (run 51230798983, tentativa 2) e CodeQL (run 51230799017) verdes. Contrato `PermissionGuard` e `PermissionDeniedException` (`403 authorization.permission_denied`) em `shared.application.usecase`; vocabulário `Permission` (21 ações no PR 39; 22 com o `GOV-25`), `ResourceFacts` e `AuthorizationDecision` em `shared.domain.authorization`; `RolePermissionMatrix` no domínio de `access`: uma linha por ação, cinco células explícitas, sem hierarquia nem `ordinal()`, construção falha com célula faltando; quatro condições sobre o recurso (atribuído ao projeto, responsável pela tarefa, alvo não OWNER, papel concedido não OWNER) avaliadas a partir de fatos, fato ausente nega. Alcance do `GOV-16` implementado; pontos que ele deixava abertos negados no PR 39 e **decididos e aplicados no `GOV-25`** (PR empilhado `feat/access-permission-refinements`: 22 ações, listagem em duas visões, plano para todos, OWNER concede OWNER). Teste da matriz contra tabela esperada escrita à mão (105 células × 3 perguntas), integração com o resolvedor em PostgreSQL real e HTTP com login real; 9 de 9 mutações reprovadas ([autorização por papel](architecture/AUTHORIZATION.md); registro abaixo). **Fora do escopo:** fatos e invariantes de cada recurso (casos de uso de `ACC-02`, projetos, tarefas, pagamentos) |
| ACC-02 | Memberships | Listar, alterar papel, remover; último OWNER protegido sob concorrência | ACC-01, ORG-02 | `Concluído` | **Aceito em 2026-12-23** pelo responsável, com os critérios de segurança, concorrência, auditoria e integração conferidos: integrado no PR 49 (`main` em `48ee888`; CI 51262383147 e CodeQL 51262382845 verdes), revisão final registrada abaixo ("Aceite do `ACC-02`"). Rotas do BFF `GET .../members` (OWNER, ADMIN, MANAGER: papel, status, datas; `status=REVOKED` para o histórico), `GET .../collaborators` (todos menos VIEWER: só identificadores, DTO próprio), `PATCH .../members/{identityId}` e `DELETE .../members/{identityId}`, com o resolvedor de tenant e a matriz central; paginação por cursor opaco (padrão 50, máximo 100). Último OWNER: uma instrução trava, em ordem de identidade, OWNERs ativos, ator e alvo (`FOR UPDATE`, `lock_timeout` de 5 s, `55P03` vira `503`); ator relido sob lock; papel do alvo lido sob lock como fato da matriz; `OwnerContinuity`; alteração e auditoria na mesma transação. Remoção revoga e mantém a linha. Changesets novos: `UPDATE (role, status)` em `memberships`, trigger que carimba `revoked_at`, colunas tipadas `previous_role`/`new_role` em `audit_events`. Testes: 184 unitários novos (125 combinações ator × alvo × papel contra a matriz real) e 45 de integração (concorrência forçada em conexões independentes, 16 casos, e controle negativo sem lock; HTTP; planos com 20 × 500 membros); 12 de 13 mutações reprovadas. Laboratório com Keycloak real: 22 de 22 ([administração de membros](architecture/MEMBER_ADMINISTRATION.md); registro abaixo). **Fora do escopo:** convites (`ACC-03`, `ACC-04`), nome de exibição (`GOV-27`), M2M (`IAM-05`) |
| ACC-03 | Convites | Token CSPRNG com hash persistido, expiração, revogação, auditoria | ACC-02 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: PR 55 integrado (`859cbbb`), CI (run 51321089511) e CodeQL (run 51321089443) verdes. **Implementado em 2026-12-23** na branch `feat/organization-invitations` ([convites](architecture/INVITATIONS.md), seção 10; [visão 42](architecture/diagrams/rendered/42-invitation-lifecycle.light.svg)). `POST`, `GET` paginado e `DELETE` em `/app/api/v1/organizations/{tenantId}/invitations`; token de 256 bits mostrado uma vez com `201`, `Location` e `Cache-Control: no-store`; só o SHA-256 gravado, ilegível pela runtime; 7 dias pelo relógio da aplicação, fixados por `CHECK` de 168 horas (`GOV-28`); `INVITATION_LIST` para OWNER e ADMIN (`GOV-29`); um pendente por endereço pelo índice parcial, e o pendente vencido vira `EXPIRED` na mesma transação da nova criação; estados terminais fixados por trigger; ator relido sob o lock do `ACC-02`; auditoria `invitation.created` e `invitation.revoked` sem token, hash ou endereço. Provas: `InvitationIntegrationTest` (22), `InvitationsTableIntegrationTest` (9), `InvitationHttpIntegrationTest` (7), unitários de domínio e cursor, planos medidos; 9 de 10 mutações reprovadas, a sobrevivente equivalente por RLS (registro abaixo). **Fora do escopo:** aceite (`ACC-04`), e-mail real, reenvio |
| ACC-04 | Aceite de convite | Uso único, destinatário verificado, tenant correto, aceite concorrente com um vencedor | ACC-03 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: PR 58 integrado (`40889e3`), CI (run 51457206994) e CodeQL (run 51457206967) verdes; critérios conferidos (sessão do BFF e CSRF, e-mail verificado do provedor, lookup pelo hash, validade de 7 dias, uso único sob 20 aceites simultâneos, autoridade de quem convidou, organização ativa, membership com o papel do convite, auditoria transacional, rollback, isolamento, nenhum token ou endereço persistido indevidamente). A revogação na perda de autoridade é evolução posterior (`GOV-33`), não lacuna do aceite. **Implementado em 2026-12-23** na branch `feat/organization-invitation-acceptance` ([ADR-017](adr/ADR-017-invitation-acceptance.md), [convites](architecture/INVITATIONS.md) seção 11). `POST /app/api/v1/invitations/accept` (sessão e CSRF, `200 {organizationId, role}`); destinatário provado pelo `email` e `email_verified` do ID token da sessão (escopo `nexus-verified-email`, `GOV-30` A), nunca gravados; entrada no tenant por `TenantJoining` com o hash do token e lookup restrito `lookup.invitation_by_token_hash`; locks memberships → convite → organização; papel sempre o do convite; autoridade de quem convidou conferida de novo pela matriz (regra aprovada em 2026-12-23; autoridade recuperada em `GOV-33`); membership revogada reativada; membership, consumo e auditoria `invitation.accepted` na mesma transação. Provas: `InvitationAcceptanceIntegrationTest` (16), `InvitationAcceptanceConcurrencyIntegrationTest` (8; 20 aceites simultâneos com um vencedor; corrida com rebaixamento e com remoção de quem convidou), `InvitationAcceptanceHttpIntegrationTest` (4), unitários, plano do lookup (1 linha); 9 de 10 mutações reprovadas, a sobrevivente equivalente; laboratório com Keycloak real 57/57 |
| ACC-05 | Suíte de autorização | Escalada, IDOR/BOLA, acesso horizontal e vertical | ACC-04 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: PR 59 integrado (`21621ca`), CI (run 51460528706) e CodeQL (run 51460528883) verdes. Implementado em 2026-12-23 ([evidência de autorização](security/AUTHORIZATION_EVIDENCE.md)). `AuthorizationBoundaryHttpIntegrationTest`: as 12 rotas do navegador × 12 chamadores (cinco papéis, membro só de outra organização, revogado, organização suspensa, anônimo, service principal vinculado, sem vínculo e sem escopo) = 144 testes, cada recusa conferindo o estado persistido; mais escalada vertical (ADMIN e OWNER, autopromoção, último OWNER) e IDOR/BOLA com identificadores de outra organização. Oráculo escrito à mão (`AuthorizationBoundaryExpectations`); `AuthorizationEvidenceDocumentTest` mantém o documento igual ao oráculo. Mutações: 3 de 3 reprovadas. Projetos e tarefas entraram com `PRJ-01` a `PRJ-05` e `TSK-02`, `TSK-03`: 24 rotas × 12 chamadores = 288 células; IDOR/BOLA de tarefas (`TSK-04`, na `main`): tarefa de B ou de outro projeto pela rota de um projeto de A `404 task.not_found`, projeto de B `404 project.not_found`, rotas de B `404 tenant.not_found`, membro de B como responsável `422` |

### Plans, Subscriptions & Quotas (`ENT`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| ENT-01 | Catálogo, assinaturas e consumo | `plans`, `subscriptions`, `usage`; FREE no provisionamento | GOV-04, ISO-02 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: conteúdo na `main` desde `7adf83d`, critérios comprovados e `main` em `5db4de7` com CI (run 51230798983, tentativa 2) e CodeQL (run 51230799017) verdes. Catálogo FREE (5, sem pagamento) e PRO (50, com pagamento) em `plans`, única fonte dos limites, com conformidade testada contra a documentação e paridade com `PlanCode`; runtime só lê as colunas do catálogo (exceção nominal do ADR-014, regra nova no verificador). FREE como período base permanente em `subscriptions` (extensão proposta, pendente de aprovação) e contador zero em `usage`, gravados por `StartFreePlanUseCase` dentro da transação do chamador. **`GOV-04` não bloqueia mais o catálogo:** preço e período ficam fora até a decisão ([planos](architecture/ENTITLEMENTS.md)) |
| ENT-02 | Reserva e liberação de quota | Lock em `usage`, ordem de locks, arquivamento libera; `lock_timeout` e `statement_timeout` por transação (ADR-006), com valores medidos, aplicados pelo adapter de transação | ENT-01 | `Concluído` | **Aceito em 2026-12-25** pelo responsável, com os critérios funcionais comprovados (relatório da entrega `PRJ-02`/`PRJ-03`) e a `main` em `60beaa7` verde. Duas partes do critério original não pertencem a esta entrega e foram transferidas: a liberação no arquivamento é critério do `PRJ-04`, e o `statement_timeout` aplicado pelo executor de transação é o risco R-17. **Implementado em 2026-12-24**, branch `feat/project-creation-and-quota-enforcement` ([criação de projetos](architecture/PROJECTS.md)). `ReserveProjectSlotUseCase` entra na transação de quem chama, trava `usage` com `FOR UPDATE`, decide o plano vigente pelo catálogo e pelo relógio do banco (`GOV-15`) e recusa com `409 entitlements.quota_exceeded`; falha fechada sem contador ou sem FREE. Ordem `usage` → `memberships` documentada no ADR-006 e na guideline. `lock_timeout` de 5 s aplicado pela reserva (`55P03` → `503`, provado). **Fica pendente** deste critério: liberação no arquivamento (`PRJ-04`) e `statement_timeout` por transação aplicado pelo executor de transação |
| ENT-03 | Teste de concorrência de quota | 5 vagas, 20 simultâneas → 5 sucessos, 15 rejeições, contador consistente | ENT-02, PRJ-01 | `Concluído` | **Aceito em 2026-12-25** pelo responsável (`main` em `60beaa7`, CI e CodeQL verdes). **Implementado em 2026-12-24.** `ProjectQuotaConcurrencyIntegrationTest`: 20 criações em transações e conexões independentes, todas esperando na mesma linha (conferido em `pg_stat_activity`, sem `Thread.sleep`), → 5 criadas e 15 `entitlements.quota_exceeded`, contador, projetos, atribuições e auditoria iguais a 5; repetido 3 vezes por execução. Também: 1 vaga para 10 criações → 1; duas organizações em disputa ao mesmo tempo → 5 e 5. Laboratório HTTP: 8 criações paralelas para 4 vagas → 4 `201` e 4 `409` |
| ENT-04 | Plano vigente e expiração | Cálculo por vigência com relógio injetável; dados preservados | GOV-14, ENT-02 | `Concluído` | **Aceito em 2026-12-25** pelo responsável, condicionado à integração do PR 74 e à `main` verde, ambos cumpridos: conteúdo na `main` desde `3fcfff3` (PR 73, CI 51850775302 e CodeQL 51850775308 verdes); `main` em `b035170` com CI 51854956822 e CodeQL 51854956893 verdes. **Implementado em 2026-12-25**, branch `feat/plan-validity` ([plano vigente](architecture/ENTITLEMENTS.md#33-plano-vigente-e-expiração-ent-04), emenda D1 e D2 no [ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md)). Instante da vigência: hora do PostgreSQL lida com `clock_timestamp()` numa instrução própria depois de obtida a trava de `usage` (D1), não o `now()` do início da transação; o domínio recebe o instante de fora (forma equivalente ao relógio injetável). `ProjectQuota.isOverLimit()` e `slotsLeft()` para o `ENT-05`. Auditoria automática do vencimento adiada para `PAY` (D2). Sem migration nem grant novos. Evidências no [registro](#plano-vigente-e-expiração-ent-04) |
| ENT-05 | Consulta de plano e consumo | Endpoints para a área de planos e limites | ENT-04 | `Concluído` | **Aceito em 2026-12-25** pelo responsável, condicionado à integração do PR 74 e à `main` verde, ambos cumpridos: merge `b035170` com conteúdo idêntico ao head `e083ca3`, CI 51854956822 e CodeQL 51854956893 verdes. **Implementado em 2026-12-25**, branch `feat/plan-and-usage-query` ([consulta](architecture/ENTITLEMENTS.md#34-consulta-de-consumo-e-de-assinatura-ent-05)). As duas rotas do Blueprint (BP-API-06), `GET …/usage` e `GET …/subscription`, servidas por `GetEntitlementSummaryUseCase` (UC-ENT-01): plano, limite, uso, vagas, "acima do limite" e validade do PRO; todos os papéis (D3), sem dado financeiro; uma instrução, um snapshot, sem trava de quota; `no-store`. Sem migration nem grant novos. Evidências no [registro](#consulta-de-consumo-e-de-assinatura-ent-05) |

### Project Management (`PRJ`) e Task Management (`TSK`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| PRJ-01 | Criação com quota e auditoria | Transação única conforme ADR-006 | ENT-02, ACC-02, API-04 | `Concluído` | **Aceito em 2026-12-25** pelo responsável (`main` em `60beaa7`, CI e CodeQL verdes). **Implementado em 2026-12-24** ([criação de projetos](architecture/PROJECTS.md)). `POST /app/api/v1/organizations/{tenantId}/projects`: OWNER, ADMIN e MANAGER criam; `201` com `Location` e `ETag` `"0"`; papel reconferido na transação sob `FOR SHARE` (rebaixamento concorrente espera o commit, provado); criador atribuído em `project_members` (FR-PRJ-02, decisão técnica a confirmar); `project.created` na mesma transação; rollback completo provado em quatro pontos de falha. Tabelas `projects` e `project_members` com PK e FKs compostas, RLS forçado e grants por coluna. Sem idempotência (alternativas na seção 8 do documento). Testes: 20 de domínio, 8 de quota, 15 de caso de uso, 16 de PostgreSQL, 5 de concorrência, 7 HTTP, 1 de isolamento; 10 de 10 mutações reprovadas |
| PRJ-02 | Listagem e leitura | Cursor; escopo por papel e atribuição | PRJ-01, API-02 | `Concluído` | **Aceito em 2026-12-25** pelo responsável, condicionado à `main` verde e conferido: PR #66 integrado (merge `31d16b6`, head `4ff4a9a`, diff vazio entre os dois), CI 51763147933 (5 jobs) e CodeQL 51763147819 verdes no commit de merge. Critérios confirmados pelos testes da entrega: cursor estável e vinculado à organização (impressão digital do tenant), isolamento, uma consulta por página sem N+1, escopo da matriz aplicado antes do `LIMIT`. **Implementado em 2026-12-25**, branch `feat/project-query-and-update` ([consulta e alteração](architecture/PROJECT_ACCESS.md)). `GET …/projects` (cursor, mais recentes primeiro, desempate por identificador) e `GET …/projects/{projectId}` (`ETag` da versão). Escopo perguntado à matriz em toda requisição (`ProjectReadScopes`: organização para OWNER e ADMIN, atribuídos para os demais) e aplicado como `EXISTS` na mesma consulta que pagina; projetos invisíveis antes dos visíveis nunca encurtam a página (provado). Oculto, alheio, inexistente ou identificador não canônico: `404 project.not_found`. Cursor vinculado à organização: emitido em outra, `400 project.invalid_cursor` (FR-API-04). Leitura não toca a quota |
| PRJ-03 | Atualização | `If-Match`; `412` em versão divergente | PRJ-02 | `Concluído` | **Aceito em 2026-12-25** pelo responsável, condicionado à `main` verde e conferido: PR #66 integrado (merge `31d16b6`, head `4ff4a9a`, diff vazio entre os dois), CI 51763147933 (5 jobs) e CodeQL 51763147819 verdes no commit de merge. Critérios confirmados: `ETag`/`If-Match` do `API-04` com a autorização antes da precondição, ausente, `null` e valor distintos, concorrência otimista, alteração sem efeito sem escrita, auditoria na transação, quota intacta, projeto arquivado recusado (`409`). Trigger de versão revisado: a aplicação nunca escreve `version`; `projects_stamp_revision` a move uma vez por `UPDATE`, sem incremento duplo, e o arquivamento (`PRJ-04`) usa o mesmo trigger sem tocar a versão. **Implementado em 2026-12-25** ([consulta e alteração](architecture/PROJECT_ACCESS.md)). `PATCH …/projects/{projectId}` com `If-Match`: nome e descrição; ausente mantém, `null` remove a descrição e é inválido para o nome. OWNER, ADMIN e MANAGER atribuído; MEMBER e VIEWER `403` antes da transação; MANAGER não atribuído `404`. Na transação: projeto `FOR UPDATE` (5 s), membership `FOR SHARE`, matriz de novo (lê → altera), arquivado `409`, precondição (`428`/`400`/`412`), `UPDATE … and version = :lida`, trigger `projects_stamp_revision` move versão e horário, `project.updated` na mesma transação. Edição sem mudança não gera versão nem evento. Dez alterações simultâneas da mesma versão: 1 aplicada, 9 `412`, repetido 3 vezes. Não toca a quota |
| PRJ-04 | Arquivamento | `DELETE` arquiva, preserva histórico, libera quota | PRJ-03 | `Concluído` | **Aceito em 2026-12-25** pelo responsável: integrado na `main` em `d587439` (PR #67, conteúdo idêntico ao head `6e2cdd1`), CI 51792765829 e CodeQL 51792765755 verdes no commit de merge. **Implementado em 2026-12-25**, branch `feat/project-archiving` ([arquivamento](architecture/PROJECT_ARCHIVING.md)). `DELETE …/projects/{projectId}` com `If-Match` → `204`; nada é apagado. OWNER, ADMIN e MANAGER atribuído; MEMBER e VIEWER `403` antes da transação; MANAGER não atribuído `404`. Uma transação na ordem do ADR-006: `entitlements` trava `usage` (`LockProjectQuotaUseCase`), projeto `FOR UPDATE`, associação `FOR SHARE` e matriz de novo, precondição, já arquivado sem efeito, `UPDATE status` comparando a versão, `ReleaseProjectSlotUseCase` devolve exatamente uma vaga com o piso na instrução, `project.archived`. Changeset `projects/project-archiving.sql`: `UPDATE (status)` para a aplicação e trigger `projects_stamp_archive` (grava `archived_at`, recusa voltar de `ARCHIVED`); a versão é movida uma vez pelo trigger existente. Provas: 13 cenários PostgreSQL (papéis, recusas, suspensa, revogada, repetição, `428`/`412`, definitivo, falha da auditoria e da devolução com rollback, piso do contador, papel perdido na transação, espera de lock, fluxo FREE 5 → recusa → arquivar → 4 → criar → 5), 9 de concorrência (5 arquivamentos simultâneos → 1 e 4 `412`; arquivar × alterar; arquivar × criar no limite; contador = projetos ativos sempre), 3 HTTP, 12 células do `ACC-05`, 11 de 11 mutações reprovadas. Detalhes no registro de testes |
| PRJ-05 | Atribuição de membros e escopo | Somente membros ativos; política de acesso por projeto | PRJ-02 | `Concluído` | **Aceito em 2026-12-25** pelo responsável: integrado na `main` em `4c83c23` (PR #68, conteúdo idêntico ao head `f7eba59`), CI 51817921248 e CodeQL 51817921283 verdes no commit de merge; critérios da regra de remoção comprovados. **Implementado em 2026-12-25**, branch `feat/project-participants` ([participantes](architecture/PROJECT_PARTICIPANTS.md)). `GET …/projects/{id}/members` (quem lê o projeto, cursor), `PUT` e `DELETE …/members/{identityId}` (idempotentes, `204`): OWNER, ADMIN e MANAGER atribuído; MEMBER e VIEWER `403`; MANAGER não atribuído `404`; arquivado `409`; alvo sem associação ativa `404 project.member_not_found`. Transação: projeto `FOR UPDATE` → associações de quem chama e do alvo `FOR SHARE` (`LockMemberPairUseCase`) → matriz de novo; auditoria `project.member_assigned`/`project.member_unassigned` só com mudança. **Defeito latente corrigido:** a remoção de um membro (`ACC-02`) deixava as atribuições, e a reativação pelo `ACC-04` devolvia os projetos antigos; agora o contrato `MembershipEndedHandler` (em `shared`, implementado por `projects`) apaga todas na mesma transação (GOV-05 Q6). Changeset `projects/project-participants.sql` (`SELECT (assigned_at)`, `DELETE`, índice `project_members_by_identity`). **Decidido em 2026-12-25 pelo responsável:** nenhuma atribuição é protegida (criador e a si mesmo removíveis), preservando `created_by`, histórico e as permissões de OWNER e ADMIN; prova em `ProjectParticipantsIntegrationTest`. Tarefas sem responsável na saída dependem do `TSK`. Provas no registro de testes |
| PRJ-06 | Histórico do projeto (FR-PRJ-09) | Criação, alterações relevantes e arquivamento em ordem, com autor e data; OWNER e ADMIN leem qualquer projeto, MANAGER só os que gerencia, MEMBER e VIEWER não; sem dado financeiro nem evento de outro projeto | PRJ-05, AUD-03 | `Entregue para revisão` | **Integrado na `main` em 2026-12-31** (UTC) pelo responsável (PR 121, merge `c69a4aa`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-121)); aceite formal pendente. Lacuna achada na auditoria de aderência e **autorizada pelo responsável em 2026-12-30**: o PRD trazia o requisito como P0, a permissão existia na matriz e nenhuma rota a usava. **Feito:** `GET …/projects/{projectId}/history`, paginado por cursor, sobre a trilha de auditoria que já existia, sem tabela nem migration; seção "Histórico" na página do projeto ([documento](architecture/PROJECT_HISTORY.md), [registro](#histórico-do-projeto-prj-06)) |
| TSK-01 | Aggregate e máquina de estados | Transições inválidas rejeitadas no domínio | GOV-05, PRJ-05 | `Concluído` | **Integrado na `main` em `8a34abe`** ([PR #69](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/69); CI `51823341758` e CodeQL `51823341648` do commit de merge verdes, conferidos em 2026-12-25 às 14:45 BRT). Implementado em 2026-12-25, branch `feat/task-domain` ([tarefas](architecture/TASKS.md)). Máquina de estados aprovada (`GOV-05`, com `BLOCKED → DONE`) em `TaskStatus`, Java puro, fixada pelas 25 combinações; o progresso é o próprio estado (nenhum requisito aprovado define outro campo); prazo opcional (`GOV-13`, `date`). Changeset `tasks/tasks.sql`: RLS ativa e forçada, FK composta para projeto, criador e responsável (`project_members`, `NO ACTION`), constraints de título, descrição e estado, trigger de versão, índices `tasks_listing` e `tasks_by_assignee`, grants mínimos sem `DELETE`. `TaskStore` (porta) e `JdbcTaskStore`. Remoção de participante e saída da organização desatribuem as tarefas na mesma transação, com `task.unassigned` por tarefa, arquivados incluídos na saída. Ordem de locks emendada (ADR-006) comprovada sob concorrência. Rotas com `TSK-02` e `TSK-03`. Provas no registro de testes |
| TSK-02 | Criação, listagem e leitura | Tarefa pertence ao projeto e ao tenant | TSK-01 | `Concluído` | **Integrado na `main` em `b890f6a`** ([PR #70](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/70); CI `51833065575` e CodeQL `51833065561` do commit de merge verdes, conferidos em 2026-12-25 às 16:09 BRT; critério "tarefa pertence ao projeto e ao tenant" provado por `TaskCreationAndReadingIntegrationTest` e pela suíte de autorização). Implementado em 2026-12-25, branch `feat/task-creation-and-listing` ([tarefas](architecture/TASKS.md#8-criar-listar-e-ler-tsk-02), visão 50). `POST …/projects/{p}/tasks` (OWNER, ADMIN, MANAGER atribuído; `201`, `Location`, `ETag "0"`, nasce `TODO`), `GET …/tasks` (cursor preso a organização, projeto e filtros de estado e responsável; mais recentes primeiro, desempate por identificador) e `GET …/tasks/{t}` com `ETag`, para quem lê o projeto. Criação na ordem do ADR-006: projeto `FOR SHARE` (bloqueia o arquivamento, não outras tarefas), associações de quem cria e do responsável, matriz reconferida; arquivado `409`; responsável só participante ativo `422 task.assignee_not_participant`; `task.created` auditado. Sem consulta por tarefa: uma página por instrução, filtros dentro dela. Sem migration nem grant novos. Evidências no [registro](#criar-listar-e-ler-tarefas-tsk-02) |
| TSK-03 | Atualização, atribuição e status | `If-Match`; responsável é membro autorizado | TSK-02 | `Concluído` | **Integrado na `main` em `6863c0d`** ([PR #71](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/71); CI `51840031540` e CodeQL `51840031504` do commit de merge verdes, conferidos em 2026-12-25 às 17:09 BRT; critérios "`If-Match`" e "responsável é membro autorizado" provados por `TaskUpdateIntegrationTest`, `TaskUpdateConcurrencyIntegrationTest` e `TaskHttpIntegrationTest`). Implementado em 2026-12-25, branch `feat/task-update-and-assignment` ([tarefas](architecture/TASKS.md#9-alterar-transicionar-e-atribuir-tsk-03), visão 51). `PATCH …/tasks/{t}` com `If-Match` (`428`, `412 task.version_mismatch`), merge JSON (`null` remove descrição, responsável e prazo); cada parte com a sua permissão (detalhes `TASK_UPDATE`, responsável `TASK_ASSIGN`, estado `TASK_UPDATE_PROGRESS`): MEMBER responsável só move o estado. Ordem do ADR-006 (projeto `FOR SHARE`, associações de quem chama e do responsável julgado `FOR SHARE`, versão comparada no `UPDATE`); matriz reconferida; arquivado `409`; transição `409`; um evento por tipo de mudança. **Regra do VIEWER (decidida em 2026-12-25, N6):** permissão `TASK_HOLD_ASSIGNMENT` na matriz; VIEWER recusado como responsável na criação e no `PATCH` (`422 task.assignee_not_eligible`); rebaixamento a VIEWER desatribui, na mesma transação e com auditoria, as tarefas abertas de projetos ativos (contrato `MembershipRoleChangedHandler`); `DONE`/`CANCELED` e arquivados preservados; reabrir revalida; promoção não restaura. Atribuições legadas incompatíveis: 0 no laboratório; regularização proposta em [tarefas](architecture/TASKS.md). Sem migration nem grant novos. Evidências no [registro](#alterar-transicionar-e-atribuir-tarefas-tsk-03) |
| TSK-04 | Projeto arquivado e regressão de isolamento | Operações incompatíveis negadas; suíte de isolamento reexecutada | TSK-03 | `Concluído` | **Integrado na `main` em `7c1d5ae`** ([PR #72](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/72); CI `51846597150` e CodeQL `51846597163` do commit de merge verdes, conferidos em 2026-12-25 às 17:59 BRT; aceito pelo responsável, incluindo a exceção da corrida arquivamento × rebaixamento demonstrada em quatro ordens). Implementado em 2026-12-25, branch `test/task-regression-and-isolation`, sem mudança de código de produção ([tarefas](architecture/TASKS.md#10-regressão-e-isolamento-tsk-04)). `TaskArchivedProjectIntegrationTest` (4): num projeto arquivado, leitura funciona; criar, alterar cada parte (detalhes, prazo, estado, reabertura, responsável, remover responsável) por OWNER, MANAGER e MEMBER responsável e remover participante são recusados com `409` sem efeito nem evento; rebaixamento a VIEWER não toca as tarefas; a saída do responsável é a única escrita, auditada. Corrida arquivamento × rebaixamento em quatro ordens determinísticas (`TaskDemotionArchiveOrderIntegrationTest`), decisões do `TSK-03` aprovadas e a da corrida com evidência para aceite. Isolamento (`ISO-05`) com cenário adversarial de `tasks`; IDOR/BOLA de tarefas na suíte `ACC-05`; recuperação (`VAL-03`) com tarefas sintéticas e três verificações novas, incluindo o invariante do VIEWER; regressão completa. Evidências no [registro](#regressão-e-isolamento-de-tarefas-tsk-04) |

### Audit Trail (`AUD`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| AUD-01 | Trilha append-only | Sem grants de `UPDATE`/`DELETE`; RLS; use case de registro | ISO-02 | `Concluído` | **Aceito em 2026-12-23** pelo responsável: conteúdo na `main` desde `7adf83d`, critérios comprovados e `main` em `5db4de7` com CI (run 51230798983, tentativa 2) e CodeQL (run 51230799017) verdes. `audit_events` com policy canônica, runtime só com `INSERT` (sem `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE`), trigger que recusa alteração e remoção até para o dono, vocabulário fechado validado no domínio e no banco, hora do banco e correlation id da requisição. `RecordAuditEventUseCase` só grava dentro da transação da mudança: rollback não deixa evento. Sem `metadata` livre. Consulta da trilha fora do escopo ([auditoria](architecture/AUDIT.md)) |
| AUD-02 | Eventos por capacidade | Cada ação relevante registra evento na mesma transação | Cada capacidade | `Entregue para revisão` | **21 ações em 5 capacidades, catalogadas no `AUD-04`** ([catálogo](architecture/AUDIT.md#61-catálogo)): organização (2), membros (2), convites (4), projetos e participantes (5), tarefas (8), cada uma na transação da mudança, com rollback provado pelas suítes donas. **Três de pagamento com o `PAY-03`** (PR 111; criada, recusada, cancelada), gravadas na transação da mudança e nunca devolvidas pela consulta geral, para nenhum papel ([auditoria](architecture/AUDIT.md), seção 5.1). **Quatro com o `PAY-04`**, gravadas pela plataforma (autor `SYSTEM`): confirmação, expiração e divergência, fora da consulta geral, e a ativação do PRO, que a consulta devolve sem nada que leve ao pagamento. **Cinco com o tratamento operacional do `PAY-06`**, gravadas pelo operador da plataforma na transação do ato: divergência tratada, devolução, contestação e cobrança informada, fora da consulta geral, e a interrupção do PRO, que a consulta devolve sem o motivo. **Uma com o fim do PRO** (decisão D2, `PAY-06`): `subscription.expired`, gravada pela plataforma quando o período acaba, na transação que anota isso no período; a consulta a devolve. São 36 ações, 26 na consulta geral. **Toda ação existente está coberta**; cada capacidade nova acrescenta as suas. O vínculo de service principal (`IAM-05`) é procedimento operacional do runbook, fora da aplicação, e não passa pela trilha |
| AUD-03 | Consulta | `GET /organizations/{tenantId}/audit` paginado e autorizado | AUD-01, API-02 | `Concluído` | **Aceito em 2026-12-25** pelo responsável, condicionado à integração do PR 75 e à `main` verde, ambos cumpridos: merge `ece1ad5` com conteúdo idêntico ao head `7729b8b`, CI 51863977030 e CodeQL 51863977020 verdes. **Implementado em 2026-12-25**, branch `feat/audit-trail-query` ([consulta da trilha](architecture/AUDIT.md#5-consulta-da-trilha-aud-03)). `GET /app/api/v1/organizations/{t}/audit`: cursor do `API-02` amarrado à organização e a todos os filtros; mais recentes primeiro com desempate por identificador; filtros exatos por ação, tipo e identificador de recurso e período `[from, to)` (D6); OWNER e ADMIN (`AUDIT_READ`, D7); autor com identificador e nome **atual**, sem e-mail, por um lote via `MemberDisplayNames` (D5; não existe nome histórico); `no-store`. Migration nova: `SELECT` por coluna para `nexus_app`, sem `correlation_id`, imutabilidade intacta (D4), e dois índices seletivos justificados pela medição. **Pendente antes da produção:** política de retenção (D6). Evidências no [registro](#consulta-da-trilha-de-auditoria-aud-03) |
| AUD-04 | Ausência de dados sensíveis | Teste que inspeciona metadados registrados | AUD-02 | `Concluído` | **Aceito em 2026-12-26** pelo responsável, condicionado à integração do PR 76 e à `main` verde, ambos cumpridos: merge `11dffec` com conteúdo idêntico ao head `26bd90b`, CI 51884274656 e CodeQL 51884274648 verdes. **Implementado em 2026-12-25**, branch `feat/audit-security` ([catálogo e segurança](architecture/AUDIT.md#6-catálogo-de-ações-e-segurança-da-trilha-aud-04)). Catálogo fechado `AuditAction` (21 ações, tipo de recurso e formato do identificador); `AuditRecord` e `AuditRecords` só aceitam entradas do catálogo, identificador UUID ou par de UUIDs e papéis só na troca de papel, sempre os dois; a mensagem de erro não repete o valor recusado. Changeset novo `audit_events_resource_id_identifier`: o banco aplica o mesmo formato a qualquer caminho. Catálogo publicado no `AUDIT.md` e conferido contra o código nos dois sentidos. Índices do `AUD-03` confirmados com antes e depois reproduzíveis. Evidências no [registro](#segurança-da-auditoria-aud-04) |

### Web Frontend (`WEB`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| WEB-01 | Projeto Vite, lint e testes | `npm ci`, lint, testes de módulos e build executam | FND-01 | `Entregue para revisão` | **Integrado na `main` em 2026-12-27** pelo responsável (PR 97, merge `6915497`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-97)). O aceite formal ainda não foi registrado, por isso o status não muda e o item não entra nos indicadores. **Implementado em 2026-12-27** (branch `feat/web-frontend-foundation`; [interface web](architecture/WEB_FRONTEND.md)). Projeto em `frontend/` (Vite 7.3.8, Bootstrap 5.3.9, ES Modules, Node.js 22.23.5, lockfile versionado); tokens de design, identidade visual própria e os primeiros componentes do Design System; página de entrada (`/`) e página de início (`/home`) servidas pela aplicação, na mesma origem, com CSP `default-src 'none'`, cache e cadeia de segurança própria; o login termina em `/home`, destino fixo; cliente HTTP único com CSRF e Problem Details. **Executado:** `npm ci`, lint (ESLint, Stylelint, html-validate, Prettier), 148 testes de módulos, build e `npm audit` sem achados, na sessão e nas imagens fixadas do pipeline; 88 testes de navegador sobre o build e 4 contra o ambiente do Compose com o Keycloak real; 52 testes de entrega e 31 unitários novos no backend; gate completo com 2.835 testes e 0 falhas; smoke test com a seção da interface. **Além do critério original**, por autorização de 2026-12-27 (`GOV-37`): CSP desde a fundação, job do frontend e análise CodeQL de JavaScript no pipeline. Achados da revisão corrigidos na entrega e limitações: [registro](#fundação-da-interface-web-web-01). Os dois checks novos ainda não são obrigatórios (`EXT-08`) |
| WEB-02 | Cliente HTTP e componentes compartilhados | CSRF, Problem Details, componentes reutilizáveis | WEB-01, IAM-02 | `Entregue para revisão` | **Integrado na `main` em 2026-12-27** pelo responsável (PR 98, merge `9bbfc1a`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-98)). O aceite formal ainda não foi registrado, por isso o status não muda e o item não entra nos indicadores. **Implementado em 2026-12-27** (branch `feat/web-http-client-and-components`; [interface web](architecture/WEB_FRONTEND.md), seção 5). Só interface e documentação: nenhum arquivo do backend, nenhuma dependência nova. **Cliente HTTP** (`shared/api`): uma única camada sobre Fetch para `/app/api/v1`, com sessão por cookie, token CSRF só em mutações e só para a própria origem, Problem Details como erro tipado, limite de tempo de 30 s, cancelamento, `ETag`/`If-Match` (`requestVersioned`), `Idempotency-Key` por intenção, paginação por cursor com retomada quando o cursor é recusado, escopo de organização que cancela e retém respostas ao ser fechado, e aviso único de sessão perdida. **Nada é repetido sozinho**, nem leitura; a única exceção é uma repetição depois de `403 auth.csrf_rejected`, recusa dada antes de qualquer controller. Erro de escrita sem resposta, com falha do servidor ou com `2xx` ilegível é marcado como resultado desconhecido, e a mensagem manda conferir antes de repetir; o `503 platform.dependency_unavailable` da aplicação é a exceção, porque o contrato garante que nada foi alterado. **Mensagens**: texto em português escolhido pela interface a partir de `code` e `status` para `400`, `401`, `403`, `404`, `409`, `412`, `413`, `422`, `428`, `429`, `503` e falha inesperada; `detail` e as mensagens de campo do servidor nunca chegam à tela; código de suporte só em falha do serviço. **Componentes**: formulário com envio único e erro por campo, estado de erro de uma região, paginação, aviso de sessão encerrada com entrada em outra aba e retomada sem perder a página (diálogo próprio, ou alerta dentro do diálogo que já estiver aberto; identidade conferida a cada retorno à aba), botão ocupado. **Lint**: direção dos imports (`features` → `shared`; `shared/api` sem `components`) passou de regra de revisão a regra imposta, com teste. Provado contra a aplicação real e o Keycloak em três cenários novos. Limitações: nenhuma tela de produto consome a camada ainda (primeiro consumo no `WEB-04`); o retorno à página de origem depois de entrar na mesma aba fica para o `WEB-04`. Registro: [Cliente HTTP e componentes compartilhados](#cliente-http-e-componentes-compartilhados-web-02) |
| WEB-03 | Landing e apresentação do produto | Responsivas e acessíveis | WEB-01 | `Entregue para revisão` | **Integrado na `main` em 2026-12-27** pelo responsável (PR 99, merge `1c53173`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-99)). O aceite formal ainda não foi registrado, por isso o status não muda e o item não entra nos indicadores. **Implementado em 2026-12-27** (branch `feat/web-landing-page`; [interface web](architecture/WEB_FRONTEND.md), seção 3.1; [registro](#landing-page-web-03)). Só interface e documentação: nenhum arquivo do backend, nenhuma dependência nova. A página `/` passa a ser a landing do produto: cabeçalho fixo com as seções e a entrada, apresentação, recursos, colaboração (convite por link e os cinco papéis), segurança, FREE e PRO lado a lado, sete perguntas, chamada final e rodapé. Estática: completa sem JavaScript e sob a política de conteúdo de produção. **Só afirma o que o backend já impõe**, com a fonte de cada afirmação registrada, e diz na própria página o que ainda não existe: aviso "Em construção" no topo (hoje funcionam a entrada e a página de início), figuras rotuladas como ilustração de tela ainda não disponível, PRO com o preço da homologação, sem contratação e sem cobrança. Nenhum cliente, depoimento, número ou certificação. **Executado:** lint sem achados; 589 testes de módulos; 162 de navegador sobre o build (eram 135) e 7 contra o ambiente real com o Keycloak; 44 mutações, todas detectadas; seis larguras de 1440 a 360 px; axe e medição própria de contraste nos dois estados de sessão; gate completo do backend com 2.835 testes. **A revisão independente achou dois defeitos altos, corrigidos antes do primeiro commit:** a página anunciava um fluxo que a interface ainda não oferece, e os botões primário e secundário não tinham anel de foco do teclado desde o `WEB-01`. **Responsivas e acessíveis:** atendido no que é verificável por teste; a revisão manual de acessibilidade é a `WEB-11`. **Pendências que esta entrega deixa** estão nas linhas `WEB-04`, `WEB-06`, `WEB-07`, `WEB-08`, `WEB-10` e `WEB-11` |
| WEB-04 | Autenticação, onboarding e seletor de organização | Jornada de primeiro acesso completa | WEB-02, ORG-03 | `Entregue para revisão` | **Integrado na `main` em 2026-12-27** pelo responsável (PR 100, merge `54a1647`; conteúdo igual ao revisado. No pipeline do merge, 1 dos 474 testes de navegador falhou por um defeito do verificador de acessibilidade dos testes, e não da tela: [verificação](#verificação-da-main-depois-do-pr-100); corrigido pelo PR 101, com o pipeline da `main` verde em `2b479b9`: [verificação](#verificação-da-main-depois-do-pr-101)). O aceite formal ainda não foi registrado, por isso o status não muda e o item não entra nos indicadores. **Implementado em 2026-12-27** (branch `feat/web-onboarding-and-organization-switcher`; [interface web](architecture/WEB_FRONTEND.md), seção 3.2; [página de aceite](architecture/INVITATIONS.md), seção 13; [registro](#autenticação-onboarding-e-seletor-de-organização-web-04)). Primeiras telas do produto, sobre os contratos que o backend já tinha. **Depois do login** a pessoa chega a `/home`, que só encaminha: sem organização, ao formulário de criação; com uma organização ativa, à página dela; nos demais casos, à lista. **Criação** (`/new-organization`): nome e identificador conferidos antes do envio com as regras do backend, chave de idempotência derivada do conteúdo (reenviar depois de uma resposta que não chegou não cria duas), recusas do backend postas no campo a que se referem; a atomicidade (organização, `OWNER`, plano FREE, consumo inicial e auditoria) continua sendo a do `ORG-02`, sem mudança. **Lista e seletor** (`/organizations` e o cabeçalho de toda página interna): cada organização com o papel da pessoa; a suspensa continua visível, rotulada e explicada. **Página da organização** (`/overview?organization=<id>`): papel, dados e situação lidos da resposta; suspensa, inexistente ou alheia têm estado próprio, e alheia é indistinguível de inexistente. **A organização da tela vem do endereço** e nada é compartilhado entre abas: duas abas trabalham em organizações diferentes sem interferência. **Aceite de convite** (`/invitation#token=…`): o token fica no fragmento, que o navegador não envia ao servidor; abrir o link não aceita nada; quem está sem sessão entra em outra aba e volta; o aceite é um pedido explícito, e as recusas finais dizem o motivo sem revelar a organização. **Sair** encerra a sessão da aplicação e a do Keycloak; **sessão encerrada** é anunciada uma vez e preserva o que foi digitado. Nenhuma autenticação paralela ao Keycloak. **Backend:** a sessão passa a publicar `displayName` (contrato OpenAPI atualizado); quatro páginas novas no catálogo de páginas, com a mesma política de conteúdo; seletores dos alertas e painéis estendidos a elas. Nenhuma migration, nenhuma dependência nova. **Executado:** lint sem achados; 714 testes de módulos (eram 589); 391 de navegador sobre o build (eram 162) e 15 contra o ambiente real com o Keycloak (eram 7); smoke da imagem com 50 verificações (eram 42), agora nas seis páginas; seis larguras de 1440 a 360 px; axe em cada página e estado; gate completo do backend com 2.864 testes (eram 2.835). As mutações estão no registro. **A revisão independente achou 15 defeitos, nenhum alto, todos corrigidos antes do primeiro commit**; os três de maior efeito eram na página do convite (o link de pular para o conteúdo e a troca de link na mesma aba perdiam ou trocavam o token) e no texto de ajuda do identificador. **Herdado do `WEB-03`, feito:** o aviso "Em construção", a primeira pergunta e a chamada final da landing passaram a dizer o que existe hoje. **Jornada de primeiro acesso completa:** atendido de ponta a ponta no navegador contra o ambiente real (entrar, criar a organização, chegar à página dela como proprietária; ser convidado, entrar a partir do convite, aceitar e chegar à organização). **Limite na data da entrega:** o convite era emitido pela API; a tela de emissão foi entregue para revisão com o `WEB-06`. As demais limitações e as decisões tomadas estão no registro |
| WEB-05 | Dashboard | Somente dados reais do backend | WEB-07, ENT-05 | `Entregue para revisão` | **Integrado na `main` em 2026-12-28** pelo responsável (PR 105, merge `44292ab`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-105); aceite formal ainda não registrado; [interface web](architecture/WEB_FRONTEND.md), seção 3.6; [resumo da organização](architecture/ORGANIZATION_SUMMARY.md); [registro](#dashboard-da-organização-web-05)). A página da organização passa a ser o dashboard dela: projetos ativos, tarefas pendentes, em andamento, bloqueadas, concluídas e atrasadas, membros ativos, uso do plano, atividades recentes e atalhos, conforme o papel. **Endpoint agregado** (`GOV-41`): `GET /app/api/v1/organizations/{tenantId}/summary` conta tudo em uma consulta, sem carregar listas, e diz o que os números cobrem; quem lê só os próprios projetos recebe números só deles, e o total de membros não é informado a quem é Leitor. **Primeiro acesso:** uma organização sem trabalho encontra os primeiros passos no lugar de zeros. Uma leitura que falha é dita como falha, nunca como zero. Nenhuma migration, permissão ou dependência nova. **Executado:** gate com 2.953 testes, 1.620 de módulos, 1.097 de navegador sobre o build, 38 contra o ambiente real, 19 de 19 mutações do backend e 62 de 62 da interface, smoke com 56 verificações; revisão independente com 1 achado médio e 9 baixos, 9 corrigidos e 1 registrado como limitação |
| WEB-06 | Membros e convites | Conforme matriz; autorização efetiva no backend | WEB-04, ACC-04 | `Entregue para revisão` | **Integrado na `main` em 2026-12-28** pelo responsável (PR 102, merge `db21dc7`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-102)). O aceite formal ainda não foi registrado, por isso o status. Implementado em 2026-12-28 ([interface web](architecture/WEB_FRONTEND.md), seção 3.3; [administração de membros](architecture/MEMBER_ADMINISTRATION.md), seção 8; [convites](architecture/INVITATIONS.md), seção 14; [registro](#membros-e-convites-web-06)). Página `/members?organization=<id>`, sobre os contratos que o backend já tinha, sem alteração neles. **Membros:** lista de ativos e de removidos, com nome, papel e datas; troca de papel e remoção, cada uma com as consequências ditas antes da confirmação (convites revogados pela perda de autoridade, tarefas que ficam sem responsável, o que muda para quem altera o próprio papel ou sai). **Convites:** lista com a situação de cada um (pendente, aceito, revogado, vencido), criação e revogação. O link do convite aparece uma única vez, no diálogo que o criou, com o aviso de copiar antes de fechar; o diálogo não fecha enquanto o pedido está em curso; o token não é guardado, registrado nem posto em aviso. O Nexus não envia e-mail, e a tela diz isso. **Conforme a matriz:** o que cada papel encontra segue a matriz de permissões (proprietário, administrador, gestor; membro e leitor não leem a lista), e nenhum pedido que o papel não pode fazer sai do navegador. **Autorização efetiva no backend:** a tela não decide nada; cada pedido é julgado de novo, e cada recusa (último proprietário, papel que mudou no meio, pessoa já removida, convite que deixou de estar pendente, organização suspensa) tem texto próprio. Nenhuma alteração é repetida sozinha: a falha é relatada, e as listas são lidas de novo. **Backend:** só a página nova no catálogo de páginas, nos seletores dos alertas e no smoke test; nenhuma migration, rota, permissão ou mudança de contrato. **Executado:** lint sem achados; 1.054 testes de módulos (eram 714); 588 de navegador sobre o build (eram 393) e 22 contra o ambiente real com o Keycloak (eram 15); 60 de 60 mutações detectadas; smoke com 52 verificações (eram 50), nas sete páginas; seis larguras de 1440 a 360 px; axe em cada estado; gate completo do backend com 2.875 testes (eram 2.864). **A revisão independente, antes do primeiro commit, teve 18 achados (1 alto, 4 médios, 13 baixos): 16 corrigidos com teste e 2 aceitos com o motivo registrado.** O alto: um diálogo podia ser fechado com o pedido em curso, e o link de um convite já gravado se perdia. **Herdado do `WEB-03`:** o aviso "Em construção", a legenda da figura e a chamada final da landing foram revistos; a figura da lista de membros **continua ilustração rotulada, por decisão desta entrega** (uma captura dentro da landing não acompanha a largura da página e envelhece a cada mudança da tela), com as capturas reais no README e na documentação da interface. Cabe ao responsável confirmar ou pedir a troca. **Limites:** sem busca por nome e sem nome de quem foi removido (o contrato não os oferece); convite vencido só com backend simulado; leitor de tela e alto contraste não verificados; o risco `R-19` continua aberto e, nesta tela, custa mais na criação de convite. As demais limitações e as decisões tomadas estão no registro |
| WEB-07 | Projetos, detalhes e tarefas | CRUD, estados, conflitos de versão tratados | WEB-04, TSK-03 | `Entregue para revisão` | **Primeira parte, projetos, integrada na `main` em 2026-12-28** pelo responsável (PR 103, merge `cfa8ef4`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-103); [interface web](architecture/WEB_FRONTEND.md), seção 3.4; [registro](#projetos-web-07-primeira-parte)): páginas `/projects` (lista, uso do plano, criação) e `/project` (dados, edição, arquivamento, participantes), sobre os contratos que o backend já tinha, sem alteração neles. Conflito de versão tratado: num `412` o que foi digitado fica, a versão atual é mostrada e nada é reenviado sozinho. **Segunda parte, tarefas, integrada na `main` em 2026-12-28** pelo responsável (PR 104, merge `00a584e`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-104); aceite formal ainda não registrado; [interface web](architecture/WEB_FRONTEND.md), seção 3.5; [registro](#tarefas-web-07-segunda-parte)): quadro e lista equivalente na página do projeto, filtros por responsável e situação, criação, edição, situação, responsável e prazo, com o mesmo tratamento do `412`; nada mudou no backend. Executado na segunda parte: 1.473 testes de módulos, 1.046 de navegador sobre o build, 35 contra o ambiente real, 97 de 97 mutações detectadas, smoke com 56 verificações, gate com 2.893 testes; revisão independente com 1 achado alto, 3 médios e 7 baixos, tratados. **Executado na primeira parte:** 1.290 testes de módulos (eram 1.054), 862 de navegador sobre o build (eram 588), 29 contra o ambiente real (eram 22), 79 de 79 mutações, smoke com 56 verificações, gate com 2.893 testes. Revisão independente: nenhum bloqueador, 7 achados corrigidos. Herdado do `WEB-03`: o aviso "Em construção" foi revisto; a figura do projeto na landing continua ilustração rotulada, com as capturas reais no README |
| WEB-08 | Planos, consumo e limites | Comparação FREE × PRO; consumo real | WEB-04, ENT-05 | `Entregue para revisão` | **Integrado na `main` em 2026-12-29** pelo responsável (PR 106, merge `4180841`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-106); aceite formal ainda não registrado; [interface web](architecture/WEB_FRONTEND.md), seção 3.7; [registro](#plano-e-consumo-web-08)). Página `/plan`, lida por todos os papéis: plano em vigor e vigência, limite, uso, vagas disponíveis e situação acima do limite, comparação FREE × PRO e o lugar da contratação, que diz a quem ela cabe e que ainda não está disponível. Plano e consumo vêm de duas rotas; um par que discorda é mostrado como falha de leitura, e não como dois planos. **Executado:** gate com 2.964 testes, 1.700 de módulos, 1.162 de navegador sobre o build, 42 contra o ambiente real, 64 de 64 mutações detectadas, smoke com 58 verificações; revisão independente sem bloqueador, com 2 achados médios e 7 baixos corrigidos. O preço e o período do PRO, escritos na interface (`GOV-38`), entraram no catálogo do backend com o `PAY-01`, e um teste compara os dois, como já fazia com os limites. **Fica para o `WEB-09`:** o caminho da contratação |
| WEB-09 | Checkout, acompanhamento e histórico | Os meios implementados e validados, até quatro com o boleto (`GOV-44`); retomada após recarga; sem envio duplicado | WEB-08, PAY-10 | `Entregue para revisão` | **Integrado na `main` em 2027-01-02** pelo responsável (PR 125, merge `552c732`; conteúdo igual ao revisado: [verificação](#verificação-da-main-depois-do-pr-125)); aceite formal pendente. A página `/checkout` contrata o PRO por Pix ou cartão de crédito, acompanha a cobrança e a retoma; o histórico está na página do plano ([registro](#contratação-na-interface-web-09), [interface](architecture/WEB_FRONTEND.md), seção 3.11). **Não é homologação:** foi provada com o provedor simulado e com um servidor local no lugar do PagBank (`EXT-03`). O débito pelo PagBank entra na página com o `PAY-09`, e o boleto com o `PAY-12` |
| WEB-10 | Auditoria, configurações e estados de erro | Acesso negado e erros compreensíveis | WEB-04, AUD-03 | `Entregue para revisão` | **Primeira parte, auditoria e configurações, integrada na `main` em 2026-12-29** pelo responsável (PR 107, merge `bfebc70`; conteúdo igual ao revisado e pipeline verde: [verificação](#verificação-da-main-depois-do-pr-107); [interface web](architecture/WEB_FRONTEND.md), seções 3.8 e 3.9; [registro](#auditoria-e-configurações-web-10-primeira-parte)). Páginas `/audit` (quem fez o quê, em qual item e quando, com filtros por recurso, ação e período e o histórico de um item) e `/settings` (dados da organização e alteração do nome com controle de versão), para proprietário e administrador, sobre rotas que o backend já tinha. Inclui a correção do estado de validação dos campos, herdada do `WEB-05`. **Executado:** gate com 2.984 testes, 1.817 de módulos, 1.323 de navegador sobre o build, 49 contra o ambiente real, 69 de 69 mutações detectadas, smoke com 62 verificações; revisão independente sem bloqueador, com 1 achado médio e 8 baixos corrigidos. **Segunda parte, páginas de erro, integrada na `main` no PR 108, em 2026-12-29** ([interface web](architecture/WEB_FRONTEND.md), seção 3.10; [registro](#páginas-de-erro-web-10-segunda-parte)): a falha no retorno do login, o endereço que não existe e a indisponibilidade respondem com uma página a quem está navegando, com o mesmo status de antes; as APIs continuam em JSON. Corrige duas recusas que saíam sem os cabeçalhos de segurança e o método errado no log de uma delas. **Executado:** gate com 3.101 testes, 1.817 de módulos, 1.366 de navegador sobre o build, 51 contra o ambiente real, 54 de 54 mutações detectadas, smoke com 64 verificações; revisão independente sem bloqueador, com 9 achados, 7 corrigidos e 2 mantidos com o motivo. **Fica para o `WEB-09`:** o aviso "Em construção" da landing sai com a contratação do PRO, a última tela que falta |
| WEB-11 | CSP, headers e acessibilidade | CSP sem inline; revisão de acessibilidade | WEB-10 | `Pendente` | Herda do `WEB-03`: conferir de novo o texto da landing contra o produto entregue; modo de alto contraste do sistema (`forced-colors`), marcador das perguntas no Safari e leitura com leitor de tela, que nenhum teste cobre. Herda do `WEB-10`: o campo de nome de um projeto e o de título de uma tarefa cortam em silêncio um texto colado acima do limite; o das configurações já diz o problema. Sobra do `SEC-02`, que depende das páginas. **Entregue antes, no `WEB-01`:** CSP das páginas e cache dos estáticos. **Entregue no `WEB-09`:** política da rota de checkout para o Pix e o cartão de crédito (`GOV-20`). **Continua aqui:** a parte do débito com 3DS nessa política (condicionada a `GOV-22`), `Permissions-Policy` e `Cross-Origin-Opener-Policy`, revisão de segurança e de acessibilidade do conjunto de telas ([proteção da borda HTTP](security/RATE_LIMITING.md), seção 7) |
| WEB-12 | E2E Playwright | Desktop e mobile; jornadas principais e negativas | WEB-09 | `Em andamento` | As 56 jornadas das telas que existem, contra a aplicação e o Keycloak reais, rodam no pipeline ([registro](#auditoria-de-aderência-ao-blueprint-v31)), com as da contratação desde o `WEB-09`. Faltam o celular contra o ambiente real e os cenários da homologação (`VAL-01`) |

### Payment Processing (`PAY`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| PAY-00 | Verificação do contrato oficial do provedor | Os 13 tópicos do contrato respondidos com fonte; limitações de sandbox registradas; provas em sandbox executadas | EXT-03, EXT-04 | `Em andamento` | **Validação documental concluída em 2026-12-20** (31 referências no [ADR-007](adr/ADR-007-payment-integration-strategy.md)) e **reconferida em 2026-12-29**, antes do primeiro código: 278 páginas do portal baixadas, 2 das 31 referências alteradas no intervalo e 11 achados, com a consequência de cada um. Corrigida a divergência sobre a recuperação de uma resposta perdida: os diagramas de checkout e de confirmação consultavam o provedor pela referência interna, consulta que não existe; e a repetição da mesma requisição, prevista para a rotina periódica, só é possível dentro da requisição original, porque os dados do pagador não são guardados (`GOV-19`). Regras de `GOV-38` e `GOV-39` aplicadas ao ADR-007, ao ADR-012, às regras de domínio e às sequências. **Homologação em sandbox pendente**: as provas listadas no ADR dependem de token e de rede (`EXT-03`, `EXT-04`). A integração não está homologada |
| PAY-01 | Domínio de pagamentos | `Payment`, `Money`, estados e transições testados | GOV-04, GOV-05 | `Entregue para revisão` | **Integrado na `main` em 2026-12-29** pelo responsável (PR 109, merge `99c8b14`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-109); [registro](#preço-no-catálogo-e-domínio-de-pagamentos-pay-01)). Preço, moeda e período no catálogo `plans`, com o banco recusando um plano pago sem preço; `Money` em centavos inteiros; `Payment` com a máquina de estados comparada nos 49 pares, o Pix e os cartões com regras próprias e um único caminho para `CONFIRMED`, que exige o valor e a moeda exatos; dinheiro que não cabe na cobrança vira divergência, sem mudar o estado. Só domínio e catálogo: sem tabela de pagamentos, sem chamada ao provedor e sem rota |
| PAY-02 | Persistência | RLS, constraints, idempotência, cobrança única em aberto | PAY-01, ISO-02 | `Entregue para revisão` | **Integrado na `main` em 2026-12-29** pelo responsável (PR 110, merge `a87438c`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-110); [registro](#persistência-de-pagamentos-pay-02), [desenho](architecture/PAYMENTS.md)). Três tabelas com RLS forçado: pagamentos, histórico de estados escrito pelo próprio banco e divergências financeiras; a mesma chave nunca cria dois pagamentos, uma organização tem uma cobrança em aberto por vez, o desfecho não volta atrás e nada financeiro é apagado. Sem caso de uso, rota, evento de auditoria ou chamada ao provedor |
| PAY-03 | Criação de cobrança (gateway simulado) | Três passos sem transação aberta em HTTP; somente OWNER | PAY-02 | `Entregue para revisão` | **Integrado na `main` em 2026-12-29** pelo responsável (PR 111, merge `a0a4372`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-111); [registro](#criação-de-cobranças-com-provedor-simulado-pay-03), [desenho](architecture/PAYMENTS.md)). Contratar e consultar uma cobrança, só para o Proprietário, pelo preço do servidor; nenhuma transação aberta durante a chamada; clique duplo e corrida não cobram duas vezes; uma resposta perdida bloqueia outra cobrança. O provedor é simulado, não move dinheiro e não sobe em endereço público. A contratação ainda não ativa o plano (`PAY-04`) |
| PAY-04 | Confirmação e ativação | Transação única; ativação idempotente | PAY-03, ENT-04 | `Entregue para revisão` | **Integrado na `main` em 2026-12-29** pelo responsável (PR 112, merge `b59798d`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-112); [registro](#confirmação-do-pagamento-e-ativação-do-pro-pay-04), [desenho](architecture/PAYMENTS.md), seção 3). O provedor é consultado sem transação aberta; confirmação, período PRO de 30 dias e auditoria são gravados juntos ou nenhum é; doze confirmações simultâneas geram uma ativação. Pagamento duplicado, tardio ou de outro valor fica registrado e não ativa nada. Organização suspensa recebe o que pagou e continua suspensa. Quem dispara a confirmação é a reconciliação (`PAY-06`) e, depois, a notificação (`PAY-05`). O provedor é simulado |
| PAY-05 | Notificações financeiras | Autenticidade oficial; lookup restrito; consulta autenticada antes de ativar | PAY-04, PAY-00 | `Entregue para revisão` | **Integrado em 2026-12-30** (PR 118, merge `fe5b28b`); aceite formal pendente ([registro](#notificações-do-provedor-de-pagamento-pay-05), [desenho](architecture/PAYMENTS.md), seção 4.8). O endereço só aceita o que traz a prova oficial de origem; a mensagem é um motivo para perguntar, e nunca evidência; a cobrança cuja resposta se perdeu é encontrada por ela. Tabela por cobrança, e não por evento, porque a mensagem oficial não identifica o evento. **Nenhuma notificação verdadeira chegou:** depende da conta e de uma URL pública (`EXT-03`, `EXT-04`) |
| PAY-06 | Reconciliação | Resultado desconhecido resolvido por consulta; sem cobrança duplicada | PAY-04 | `Entregue para revisão` | **Primeira parte integrada na `main` em 2026-12-29** pelo responsável (PR 113, merge `6f5acb0`; conteúdo igual ao revisado: [verificação](#verificação-da-main-depois-do-pr-113); [registro](#reconciliação-dos-pagamentos-sem-desfecho-pay-06-primeira-parte), [desenho](architecture/PAYMENTS.md), seção 4): uma rotina da aplicação pergunta ao provedor por todo pagamento sem desfecho, com a concorrência resolvida no banco; o Pix que ninguém pagou libera a organização; quem espera com a página aberta tem resposta em segundos; dois alertas e o [runbook](operations/runbooks/payment-without-outcome.md). **Tratamento operacional auditado integrado na `main` em 2026-12-30** (UTC) pelo responsável (PR 115, merge `6e93829`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-115); [registro](#tratamento-operacional-dos-pagamentos-pay-06), [runbook](operations/runbooks/payment-treatment.md)): divergência, devolução, chargeback e o cartão cuja resposta se perdeu, registrados por um operador com o próprio login, sem mover dinheiro, com dois alertas novos. **Fim do PRO na auditoria** (decisão D2) integrado na `main` em 2026-12-30 (UTC) pelo responsável (PR 116, merge `fb1aaa1`; conteúdo igual ao revisado e pipeline do merge verde: [verificação](#verificação-da-main-depois-do-pr-116); [registro](#fim-do-pro-na-auditoria-pay-06-decisão-d2)): não falta mais nada a implementar neste item. O `R-20` não está incluído: foi aprovado depois (`GOV-43`) e tem [registro próprio](#troca-de-meio-de-pagamento-r-20-gov-43). Os indicadores, o alerta do pagamento que o provedor passa a negar e a proteção dos dados de quem paga vieram depois (PR 122, merge `0d9adee`: [registro](#privacidade-e-observabilidade-financeira)) |
| PAY-07 | Adapter PagBank — Pix | QR Code, copia e cola, validade, status | PAY-05, PAY-00 | `Entregue para revisão` | **Integrado na `main` em 2027-01-02** pelo responsável (PR 123, merge `bb68b79`; conteúdo igual ao revisado: [verificação](#verificação-da-main-depois-do-pr-123)); aceite formal pendente. Adaptador pronto e provado contra um servidor local que responde como a documentação do PagBank ([registro](#pix-pelo-pagbank-pay-07), [desenho](architecture/PAYMENTS.md), seção 2.7). **Não é homologação:** nenhuma chamada chegou ao PagBank, o que depende do `EXT-03`. A tela que mostra o QR Code veio com o `WEB-09`. Antes de ligar o provedor real num ambiente que usou o simulado, zero pagamentos em aberto do anterior ([pagamentos](architecture/PAYMENTS.md), seção 4.7, traz a consulta): o novo não conhece aquelas cobranças |
| PAY-08 | Adapter PagBank — crédito | Aprovação, recusa, consulta após timeout | PAY-07 | `Entregue para revisão` | **Integrado na `main` em 2027-01-02** pelo responsável (PR 124, merge `60aa365`; conteúdo igual ao revisado: [verificação](#verificação-da-main-depois-do-pr-124)); aceite formal pendente. Adaptador pronto e provado contra um servidor local que responde como a documentação do PagBank ([registro](#cartão-de-crédito-pelo-pagbank-pay-08), [desenho](architecture/PAYMENTS.md), seção 2.8). **Não é homologação** (`EXT-03`). A cifragem do cartão na página veio com o `WEB-09` |
| PAY-09 | Adapter PagBank — débito com 3DS | Desafio, recusa, alternativa de método | PAY-08 | `Entregue para revisão` | **Integrado na `main` em 2027-01-02** pelo responsável (PR 126, merge `0fc3072`; conteúdo igual ao revisado: [verificação](#verificação-da-main-depois-do-pr-126)); aceite formal pendente. Vem com a página e desligado por padrão, provado contra um servidor local e uma biblioteca substituta ([registro](#cartão-de-débito-pelo-pagbank-pay-09), [desenho](architecture/PAYMENTS.md), seção 2.9). O sandbox ainda precisa dizer o que o desafio abre (`EXT-03`, `GOV-22`) |
| PAY-10 | Histórico de pagamentos | Consulta autorizada ao OWNER | PAY-04 | `Entregue para revisão` | **Integrado na `main` em 2026-12-30** pelo responsável (PR 117, merge `b6a46f5`; conteúdo igual ao revisado: [verificação](#verificação-da-main-depois-do-pr-117)). [Registro](#histórico-de-pagamentos-pay-10), [desenho](architecture/PAYMENTS.md), seção 2.6. O Proprietário lista tudo o que a organização contratou, em páginas, com situação, meio, valor, datas e o identificador. Cada pagamento traz também o dinheiro que chegou e não comprou nada e o que voltou, porque a situação sozinha engana. Nenhum código que paga, nenhuma referência do provedor e nada de quem tratou. A tela veio com o `WEB-09` |
| PAY-11 | Homologação em sandbox | Três meios homologados; evidências; limitações reais. Com a `GOV-44`, também o boleto | PAY-09, PAY-12, EXT-03, EXT-04, autorização | `Pendente` | — |
| PAY-12 | Boleto (extensão de escopo, `GOV-44`) | Linha digitável, vencimento, visualização protegida, confirmação só pelo provedor, retomada, vencido e pago com atraso | PAY-07, PAY-00 | `Pendente` | Acrescentado em 2026-12-30. Não conta nos percentuais do escopo original: o impacto é apresentado à parte |

### Observability & Operations (`OBS`), Security (`SEC`), Homologation (`VAL`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| OBS-01 | Actuator, logs estruturados, correlation id | Health com liveness/readiness; logs JSON com redação | FND-02 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/observability-stack`, [observabilidade](operations/OBSERVABILITY.md)). Redação de dados sensíveis em todo valor de texto dos logs estruturados (`RedactingJsonMembersCustomizer`, `SensitiveDataRedactor`): `Bearer`, JWT, chaves de segredo, cookies, tokens de convite, cartões com Luhn, e-mails mascarados; vale para o console e para o Loki. `traceId` e `spanId` em cada linha. Antes: Actuator só com `health`, probes, logs ECS e correlation id (`API-01`). Provas: `SensitiveDataRedactorTest` (7); laboratório sem nenhuma credencial, JWT ou e-mail no Loki |
| OBS-02 | Métricas técnicas e de negócio | RED, pool, quota, pagamentos; sem labels de alta cardinalidade | PAY-04 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/observability-stack`, [observabilidade](operations/OBSERVABILITY.md)). RED por rota com histograma (p50, p95, p99), pool HikariCP, JVM e processo, via OTLP; medidores próprios `nexus_http_problems_total{status,code}`, `nexus_rate_limit_refused_total{limit}` e `nexus_audit_events_total{action}` contado depois do commit (`AfterCommit`). Nenhum rótulo de tenant, identidade ou identificador (`TelemetryIntegrationTest`, guarda de cardinalidade). **Métricas de pagamentos entregues para revisão em 2026-12-31** ([registro](#privacidade-e-observabilidade-financeira)) |
| OBS-03 | Pipeline de telemetria | Collector, Prometheus, Tempo e Loki no profile `observability` | OBS-02 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/observability-stack`, [observabilidade](operations/OBSERVABILITY.md)). Profile `observability` do Compose: OTel Collector, Prometheus, Tempo, Loki e Grafana, imagens fixadas, limites de memória, portas em `127.0.0.1`. A aplicação empurra métricas e traces por OTLP (exportação desligada sem o profile) e não expõe `/actuator/prometheus`; o collector lê o arquivo JSON redigido para o Loki. `promtool` e `otelcol validate` aprovados; laboratório `scripts/observability-demo.sh`, que prepara os próprios dados |
| OBS-04 | Dashboards Grafana | Versionados no repositório | OBS-03 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/observability-stack`, [observabilidade](operations/OBSERVABILITY.md)). Quatro dashboards provisionados como código, só leitura: saúde e RED por rota, recusas e abuso, banco/pool/JVM, eventos de negócio. Cada painel com a sua pergunta; `ObservabilityConfigurationFilesTest` cobra descrição, ids e rótulos de baixa cardinalidade. **Dashboard de pagamentos entregue para revisão em 2026-12-31** ([registro](#privacidade-e-observabilidade-financeira)) |
| OBS-05 | Runbooks | Lista de `.junie/guidelines_observability.md` coberta | OBS-04 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Cobertura das capacidades existentes completa em 2026-12-26** (revisão final do backend). São 14 runbooks em [`operations/runbooks/`](operations/runbooks/README.md), cada um executado contra o Compose. Entraram problemas de autorização e falha de quota, validados com `403 authorization.permission_denied`, `404 tenant.not_found` e `409 entitlements.quota_exceeded` reais. A revisão achou essas duas entradas marcadas como "dependem de capacidades futuras", embora `ACC-01`, `ISO-06` e `ENT-02` já existissem, e backup e restore listados como pendentes, embora o runbook de recuperação os cubra. Da lista obrigatória restam pagamentos, webhooks, Redis, RabbitMQ (backlog e DLQ) e rollback de release, todos dependentes de capacidades que não existem (`OBS-06`) |
| OBS-06 | Runbooks das capacidades futuras | Cada runbook da lista obrigatória entra na mesma entrega da capacidade de que depende, executado em ambiente de teste: problemas de autorização (`ACC-01`, `ISO-06`), noisy neighbor (`SEC-02`, `OBS-02`), falha de quota (`ENT-02`), pagamento não confirmado (`PAY-04`, `PAY-06`), webhook indisponível (`PAY-05`, `WHK`), Redis indisponível (`CCH`), RabbitMQ indisponível, backlog elevado e DLQ (`MSG`), backup e restore (`VAL-03`), rollback e recuperação (`REL-04`) | As capacidades citadas | `Em andamento` | Lista em [runbooks](operations/runbooks/README.md#runbooks-ainda-não-escritos). **Vizinho barulhento entregue em 2026-12-26** (`SEC-02` + `OBS-02`), validado em runtime com o laboratório de abuso. **2026-12-26:** problemas de autorização, falha de quota, noisy neighbor, backup e restore cobertos. **2026-12-29:** [pagamento sem desfecho](operations/runbooks/payment-without-outcome.md) (`PAY-06`) e [tratamento de pagamentos](operations/runbooks/payment-treatment.md) (`PAY-06`), executados no laboratório. **2026-12-30:** as notificações do provedor (`PAY-05`) entraram no de pagamento sem desfecho, passo 4, com as consultas executadas no laboratório. Restam os de `WHK`, `CCH`, `MSG` e `REL-04`. **O que depende de capacidade futura:** todos os quatro grupos; o runbook exige provocar a falha, e o componente não existe. Da capacidade atual nada falta |
| OBS-07 | Sinais de operação que faltam | (a) rejeição `401` localizável pelo correlation id sem mudar o nível de log, por métrica ou linha resumida; (b) motivo da falha do Liquibase no evento `ERROR`, com o changeset; (c) lock de changelog preso detectável; (d) credencial de runtime errada detectada na subida local, que hoje termina verde com readiness `503`; (e) ciclo de reinício visível sem consultar `restartCount` | OBS-02 | `Concluído` | **Implementado em 2026-12-26** (branch `feat/observability-stack`, [observabilidade](operations/OBSERVABILITY.md)). (a) `401` achado no Tempo pelo correlation id (atributo `nexus.correlation_id`, nunca rótulo de métrica) e contado por código; (b) e (d) resolvidos pelo `GOV-36`; (e) alerta `NexusRestartLoop` e painel de tempo no ar; (c) **resolvido**: `NexusMigrationLockHeld`, pela função restrita `lookup.migration_lock_held()`, que devolve só um booleano. **Correções de 2026-12-26** (branch `fix/backend-closure`): `NexusTelemetryMissing` dispara em cerca de 3 min (eram mais de 8); a primeira rajada de recusas depois da subida é contada; a pilha se vigia (`NexusObservabilityTargetDown`, `NexusTelemetryDataLost`); o laboratório prepara os próprios dados. Dez alertas, cada um com runbook, cenários sintéticos que disparam e que ficam em silêncio (`AlertRulesIntegrationTest`) e disparo real medido (`scripts/observability-alerts-demo.sh`; tempos na [observabilidade](operations/OBSERVABILITY.md), seção 5). Alerta disparado não é notificação entregue: não há canal configurado. **Aceito em 2026-12-27** pelo responsável, mantendo documentadas três limitações: nenhuma notificação externa está configurada, o próprio Prometheus não é vigiado por outro sistema, e a recuperação do alerta de reinício ainda não foi medida. **Precisão registrada em 2026-12-27:** a tabela de tempos da observabilidade (seção 5.1) traz uma observação dessa recuperação (691 s depois da última subida, na repetição sobre a `main`), anterior ao aceite; o que continua faltando é o laboratório conferi-la, porque `scripts/observability-alerts-demo.sh` só verifica o disparo de `NexusRestartLoop` |
| SEC-01 | Modelo de ameaças mantido | Atualizado a cada capacidade | — | `Em andamento` | Versão inicial em [`security/threat-model/`](security/threat-model/README.md). **Revisado contra o código em 2026-12-26** (branch `fix/backend-closure`): 17 ameaças com controle já implementado, e uma com controle parcial, ainda diziam "Planejado", e faltavam o operador da plataforma, a API de integração, o job de migração e a telemetria (T-30 a T-34). Cada controle cita o teste que o prova. **Depende de capacidade futura:** ameaças de pagamentos (`PAY`), das páginas (`WEB`) e do P1 |
| SEC-02 | Headers, limites de corpo e rate limiting | Verificados por teste | WEB-10 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Implementado em 2026-12-26** (branch `feat/http-abuse-protection`; dependência de `WEB-10` reduzida ao que é de página, que fica no `WEB-11`). Limitação por chamador em dois estágios, chaves por identidade e nunca por organização, `429 request.rate_limited` com `Retry-After` ([ADR-019](adr/ADR-019-http-rate-limiting.md), aceito para uma instância, com revisão obrigatória antes de escalar); limite de corpo de 64 KB com `413 request.body_too_large`, declarado ou chunked; CSP de API, `Referrer-Policy` e `Cross-Origin-Resource-Policy` em todas as cadeias; sessão de login não concluído com 30 min em vez de 8 h. Provas: 19 testes unitários, 13 de integração novos, 4 superfícies de headers, 5 mutações reprovadas, laboratório `scripts/http-abuse-protection-demo.sh` com o Keycloak real. **Limite de criação de organizações decidido em 2026-12-26:** rajada de 5 e reposição de 10 por hora; `ProductionRateLimitsIntegrationTest` (5) prova esgotamento, `Retry-After`, recuperação, concorrência e isolamento com os valores do `application.yaml` empacotado. [Proteção da borda HTTP](security/RATE_LIMITING.md) |
| SEC-03 | Campanha adversarial | Findings classificados e corrigidos | WEB-12 | `Em andamento` | **Parte do backend entregue para revisão em 2026-12-26** (branch `feat/security-hardening`, [campanha adversarial](security/ADVERSARIAL_CAMPAIGN.md)): 49 ataques, 63 verificações reproduzíveis (`scripts/adversarial-campaign.sh`) contra a pilha real, com o Keycloak. Dois achados, ambos baixos e corrigidos com teste e mutação: erros do próprio Tomcat em HTML sem cabeçalhos de segurança (F-01) e membro JSON repetido aceito (F-02). Seis observações registradas. A mesma campanha na imagem da `main` falha exatamente nas 4 verificações dos achados. A parte das páginas (XSS renderizado, CSP de páginas, tokens no navegador) depende do `WEB-12` |
| SEC-04 | Triagem de scanners | Sem achado alto ou crítico aberto sem justificativa | FND-09 | `Em andamento` | Primeira triagem registrada em [STACK](architecture/STACK.md) 7.6: Guava no classpath de build (corrigido) e pacotes de sistema da imagem base (corrigido trocando a base e aplicando patches). Em acompanhamento: `commons-lang3` 3.16.0 MEDIUM no classpath de build. **2026-12-26 (`L4`):** PostgreSQL e Keycloak passaram a ser varridos no CI (job `Infrastructure image scan`); Keycloak atualizado para 26.8.4 (11 → 0); os 33 achados do PostgreSQL, sem imagem corrigida publicada, analisados um a um e declarados em OpenVEX presos ao digest (gate em 0, declaração removida reprova o job). **VEX reavaliado em 2026-12-26** (branch `fix/backend-closure`): a afirmação sobre a execução do `gosu` estava errada e foi corrigida; as 31 CVEs foram conferidas uma a uma, com reavaliação marcada ([evidência](../infra/security/vex/README.md)). **VEX aceito em 2026-12-27, de forma condicionada:** vale só para o digest analisado; as evidências originais e os resultados com e sem VEX ficam preservados; reavaliação até 2027-01-25; mudança de digest, vulnerabilidade nova ou evidência divergente exige nova avaliação. Achado suprimido não é vulnerabilidade corrigida. **Depende de ação administrativa, não de funcionalidade futura:** a triagem dos alertas do CodeQL (`EXT-07`). Imagens de observabilidade atualizadas (540 → 40 achados restantes, em acompanhamento, fora do gate por serem opcionais e locais) ([triagem](architecture/STACK.md), seção 7.6) |
| SEC-05 | Metadados de recurso protegido (RFC 9728) | Decidir se a API de integração publica `/.well-known/oauth-protected-resource`. Se publicar: URL vinda de configuração, nunca do cabeçalho `Host`; desafio passa a anunciar `resource_metadata`; teste que fixa a escolha | IAM-03 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Decidido e fixado por teste em 2026-12-26** (branch `feat/security-hardening`): a API de integração **não** publica `/.well-known/oauth-protected-resource` e o desafio nunca anuncia `resource_metadata`. Os clients de integração são cadastrados por um administrador com issuer e escopos do catálogo, e o Blueprint não pede descoberta. `ProtectedResourceMetadataIntegrationTest` (3) prova os dois documentos na negação padrão e um `Host`/`X-Forwarded-Host` hostil sem eco; campanha ADV-17 e ADV-18. Publicar depois é extensão com decisão própria, com URL de configuração |
| SEC-06 | Busca de chaves do provedor de identidade com limites | Token com `kid` desconhecido não dispara uma busca de JWKS por requisição; timeouts de conexão e de leitura curtos e configurados; corpo da resposta do provedor fora da mensagem de log; provado por teste de integração com provedor lento e com provedor respondendo erro | IAM-03 | `Concluído` | **Aceito em 2026-12-26** pelo responsável no aceite em lote D-B, com o critério reconferido: `BoundedKeySetSourceTest` (8), `HttpKeySetFetcherTest` (6), `IdentityProviderKeyConfigurationTest` (4) e `IdentityProviderKeySettingsTest` (4) no gate de 2026-12-26. Defeito reproduzido antes da correção, em teste (10 `kid` desconhecidos → 10 buscas; provedor travado → requisição acima de 10 s; corpo do provedor no log) e em runtime (Keycloak pausado: `503` em 30,05 s por `kid` forjado). Depois: no máximo uma tentativa a cada 30 s, limitada a 2 s + 3 s; `kid` forjado → `401` em cerca de 4 ms com o Keycloak pausado; corpo do provedor ausente do log. `BoundedKeySetSource`, `HttpKeySetFetcher`, `IdentityProviderKeyConfiguration`; 25 testes novos (21 unitários, 4 de integração). Ver [registro](#busca-de-chaves-do-provedor-de-identidade-sec-06) |
| VAL-01 | Homologação E2E | Os 24 cenários e os negativos do [plano de homologação](fde/HOMOLOGATION_PLAN.md) | WEB-12, SEC-03, PAY-11 | `Pendente` | — |
| VAL-02 | Performance (k6) | Medição documentada; metas tratadas como hipótese | VAL-01 | `Concluído` | **Aceito pelo responsável em 2026-12-26**, depois da conferência dos critérios (PR de correções `fix/backend-closure`). **Medido em 2026-12-26** (branch `test/load-and-memory-validation`, [performance](testing/PERFORMANCE.md)). Duas execuções k6 de 10 min a 50 req/s, mais 1 min de aquecimento, sobre a `main` em `0c24a6f`: p95 de leitura de 3,8 e 3,5 ms (cliente) e 3,0 e 2,8 ms (servidor), contra a hipótese de 200 ms. 0 falhas em 64.897 requisições (soma das duas execuções com o aquecimento; [contagem](testing/PERFORMANCE.md), seção 3.3), 0 iterações descartadas, 0 recusas por limite, pool sem espera, aplicação a ~2% de 4 vCPU. Configuração pessimista: 100% de rastreamento. Achado: o Tempo morria por memória em ciclo (66 reinícios); corrigido e validado em 13 min sem reinício. A capacidade máxima não foi medida (os limites de taxa por pessoa são parte do produto). Dependência de `VAL-01` reduzida: a medição é da API, não das jornadas E2E |
| VAL-03 | Backup e restore | Restore em ambiente isolado; RLS validado; RTO e RPO medidos | VAL-01 | `Concluído` | **Aceito** em 2026-12-21 como procedimento validado em laboratório (PR 32, `a452e04`; `main` em `5b7d24a` com CI e CodeQL verdes). **Não homologado** em ambiente alvo: RTO e RPO de produção seguem indefinidos. Repetido no `ORG-06` com memberships (81 fatos de catálogo, isolamento e lookup de memberships aprovados no banco restaurado). Scripts `backup-postgres.sh`, `restore-postgres.sh`, `verify-restored-database.sh` e o exercício `recovery-lab.sh` ([runbook](operations/runbooks/database-recovery.md)). Backup do banco inteiro com checksum e impressões digitais de catálogo e dados; restore pelo administrador do cluster, num destino provisionado e vazio, em uma transação, sem `--no-owner`; verificação que compara catálogo (61 fatos) e dados e testa o isolamento como `nexus_app`. Exercício em laboratório descartável: origem migrada pela aplicação, dados sintéticos pelas tabelas reais, backup, destino independente, restore, verificação aprovada, aplicação de pé com Liquibase `Run: 0`; 10 de 10 recusas de restore pela causa certa (inclusive falha no meio, desfeita por inteiro) e 3 de 3 restaurações adulteradas reprovadas. Dois defeitos achados pelo próprio exercício e corrigidos: privilégios padrão da role de migrations fora do dump por schema, e dump com permissão `0644`. **Dependência de `VAL-01`:** o procedimento só precisa de provisionamento, migrations e aplicação, exercitados no laboratório; a homologação E2E fica como regressão pós-restore quando houver fluxos de negócio. **RTO e RPO:** duração observada ~10 s para 14 KB; ponto de recuperação = início do dump (escrita posterior ausente no destino, demonstrado); RTO e RPO de produção não definidos. **Não coberto:** volume real, PITR/WAL, agendamento, retenção e criptografia dos backups; verificações de tabelas futuras. **Regressão em 2026-12-22 (PR 45, em `main`):** laboratório com planos, consumo, auditoria e idempotência; impressão digital passa a incluir triggers e seu estado; 4 verificações novas; nova recusa esperada (trigger da auditoria desabilitado). **Regressão com tarefas (`TSK-04`, na `main`):** três tarefas sintéticas (aberta, concluída, de projeto arquivado) restauradas idênticas; 25 verificações `PASS`, entre elas três novas: cada organização vê só as próprias tarefas, alteração move a versão e nada é excluído, e nenhuma tarefa aberta de projeto ativo tem VIEWER responsável (controle negativo: 600 desvios apontados num rebaixamento injetado e desfeito) **Regressão com a leitura da auditoria (`AUD-03`, em PR):** 54 changesets, catálogo idêntico (288 fatos), 27 verificações `PASS`, duas novas: cada organização lê só os próprios eventos; a runtime não lê `correlation_id` nem altera ou apaga eventos |
| VAL-04 | UAT simulado | Casos de [`fde/UAT_PLAN.md`](fde/UAT_PLAN.md) executados e registrados | VAL-01 | `Pendente` | — |

### Documentação de entrega (`DOC`) e Release (`REL`) — P0

| ID | Microtarefa | Critérios de aceite | Depende de | Status | Evidência |
|---|---|---|---|---|---|
| DOC-01 | Consolidação de produto | Métricas com dados medidos (tempo de onboarding, sucesso de convite, tarefas concluídas, adoção, consumo); modelo de custos com custo por tenant e por plano; MRR, ARR e churn apenas com dataset hipotético declarado; plano de adoção | VAL-01 | `Pendente` | — |
| DOC-02 | Entregáveis de cliente | Troubleshooting, handoff operacional, plano e relato do piloto, feedback registrado, retrospectiva; nada apresentado como experiência com cliente real | VAL-04 | `Pendente` | — |
| DOC-03 | Documentação visual | Diagramas com fonte versionada e imagem renderizada (SVG e PNG, tema claro e escuro); estado de cada elemento marcado como implementado, planejado, em validação ou futuro; README com seleção, legenda e índice; cada visão prevista entra na mesma entrega da capacidade que a implementa; capturas de tela só reais | — | `Em andamento` | 41 das 51 visões do [índice](architecture/diagrams/README.md) disponíveis; [README](../README.md) por jornada, com [todas as telas](product/VISUAL_TOUR.md) e o [guia da arquitetura](architecture/VISUAL_GUIDE.md) em documentos próprios (`GOV-48`); [política de capturas](assets/screenshots/README.md). Falta desenhar as dez visões ainda previstas. A pendência de 2026-12-27, sete fontes que marcavam código existente como planejado, foi conferida e não existe mais |
| REL-01 | README de portfólio | PT-BR com resumo em inglês; evidências reais; limitações | VAL-01 | `Em andamento` | O README já tem a forma final (`GOV-48`). Falta revisá-lo com as evidências da validação final, que dependem do `VAL-01` |
| REL-02 | Estudo de caso técnico | Decisões, trade-offs, resultados reais | REL-01 | `Pendente` | — |
| REL-03 | Roteiro e vídeo de demonstração | Vídeo de aproximadamente quatro minutos na ordem problema → decisão → demo → evidência → limites; roteiro de entrevista com os 12 pontos da narrativa | REL-01 | `Pendente` | — |
| REL-04 | Release | Revisões, smoke, E2E, tag mediante autorização e sem prometer produção, riscos residuais | VAL-02, VAL-03 | `Pendente` | — |
| REL-05 | Publicação no LinkedIn | Texto revisado pelo responsável; só resultados medidos; nenhuma alegação de cliente real, produção ou certificação; publicação feita pelo responsável | REL-02, REL-03 | `Pendente` | — |

### Evoluções P1

| ID | Capacidade | Pré-condição | Status |
|---|---|---|---|
| MSG | Transactional Outbox, relay, consumers, DLQ, replay | P0 aprovado; ADR-008 aceito | `Pendente` |
| CCH | Cache Redis tenant-scoped | P0 aprovado; ADR-009 aceito; medição que justifique | `Pendente` |
| IMP | Importação CSV | `MSG`; ADR de atomicidade | `Pendente` |
| WHK | Webhooks de integração | `MSG`; ADR de segurança de saída | `Pendente` |
| FLG | Feature flags por organização | P0 aprovado | `Pendente` |
| OBS+ | Observabilidade ampliada (filas, DLQ, Redis) | `MSG`, `CCH` | `Pendente` |

### Evoluções P2

| ID | Capacidade | Pré-condição | Status |
|---|---|---|---|
| ENX-01 | SSO por tenant | ADR específico | `Pendente` |
| ENX-02 | ABAC avançado | Necessidade real + ADR | `Pendente` |
| ENX-03 | Amazon S3 | ADR; sem recurso faturável sem autorização | `Pendente` |
| ENX-04 | Terraform | ADR; sem provisionamento sem autorização | `Pendente` |
| ENX-05 | Kubernetes (experimento) | ADR; não é requisito do ambiente local | `Pendente` |

## Riscos do projeto

| ID | Risco | Probabilidade | Impacto | Mitigação | Status |
|---|---|---|---|---|---|
| R-01 | Divergência entre esta documentação e o Blueprint v3.1 | Baixa (era média) | Alto | Conciliação feita (`GOV-17`); `GOV-15` e `GOV-16` decididas em 2026-12-20. Residual: o MANAGER mais restrito que o texto literal (decisão registrada) e os pontos de `GOV-21` | Mitigado |
| R-02 | Integração com o provedor de pagamento diferente do previsto; limitação de sandbox para débito com 3DS | Alta | Alto | `PAY-00` imediato; gateway simulado; contingência de checkout hospedado | Aberto |
| R-03 | Prazo incompatível com o escopo e os gates | Alta | Alto | `GOV-12`; datas como metas | Aberto |
| R-04 | Majors recentes na base (Boot 4.1, JUnit 6, Testcontainers 2, Jackson 3, google-java-format 2) | Baixa (era média) | Médio | Validado no build: 93 testes com essas versões. Residual: springdoc e serialização de DTOs ainda sem uso | Mitigado |
| R-05 | Conjunto core do Compose não caber em 4 GB | Média | Médio | Limites somam 1.664 MiB; medido em repouso: app 197 MiB, PostgreSQL 32 MiB, **Keycloak 563–629 MiB de 768 (até 82%)**. Não medido no notebook alvo (`FND-10`). Se o Keycloak for encerrado por memória, subir o limite ou usar perfil de build otimizado | Aberto |
| R-06 | Lookup antes do contexto revelar vínculos de outra identidade: por defeito no corpo de uma função `SECURITY DEFINER` (risco da função) ou porque o código chamador passa `issuer` e `subject` que não vieram do token validado (risco do chamador; o banco não sabe quem chama). É o risco funcional; o de propriedade e configuração era o `R-13` | Baixa | Alto | Função: entrada exata, `STRICT`, saída mínima, `search_path` fixado e leitura declarada por coluna, exigidos no build (`RestrictedLookupCatalog`, 17 regras); testes adversariais com fixture. A função de produção (`ORG-06`, em `main`) passou pela mesma verificação e por 9 testes no schema real. Chamador (`ISO-06`, em `main`): o único chamador é o Tenant Resolver, que lê `issuer` e `subject` da sessão do BFF; uma regra ArchUnit impede outros módulos de construir `AuthenticatedIdentity`; testes provam que cabeçalho, query e identidade de sessão divergente não mudam o resultado, e as mutações correspondentes são reprovadas | Fechado em 2026-12-22, com o aceite do `ISO-06` (PR 38, em `main`): função e chamador mitigados e provados |
| R-07 | Frontend sem framework acumular duplicação | Média | Médio | Componentes compartilhados; lint; revisão | Aberto |
| R-08 | Estorno e chargeback sem automação | Certa (no P0) | Médio | Runbook manual; risco declarado no release | Aceito para o P0 |
| R-09 | Licença FSL do Liquibase 5 | Baixa | Baixo | Registrado em `STACK.md` | Aceito |
| R-10 | `main` sem proteção e sem ser o branch padrão: um PR pode ser integrado com check vermelho, sem revisão ou fora de ordem. Já ocorreu: o PR do pacote base foi integrado ao branch da fundação depois de a fundação entrar em `main`, e o conteúdo não chegou a `main` (corrigido por um novo PR contra `main`) | Média (era certa: `main` não existia) | Alto | `GOV-18` cumprida: `main` existe e os gates rodam em todo PR. `EXT-06` aplicado: `main` é a branch padrão e exige PR, oito checks e branch atualizada, sem exceções. PRs empilhados declaram a ordem de integração na descrição | Mitigado (2026-12-27) |
| R-11 | Imagem base fixada por digest envelhece: correções de segurança do sistema só chegam pelo passo de patch ou por troca de digest | Média | Médio | Passo `apt-get upgrade` que falha fechado; scan de imagem como gate no CI; atualização periódica do digest; com o cache de camadas (`FND-13`), o passo de patches é refeito no primeiro build de cada dia (`OS_PATCH_DATE`), para não congelar o nível de patch | Aberto |
| R-12 | Proteção CSRF desabilitada nas cadeias stateless. Esquecer de habilitá-la na cadeia do BFF abriria falha real | Baixa | Alto | Javadoc da configuração; [revisão das cadeias](security/HTTP_SECURITY_CHAINS.md); tripwire `everyChainThatAcceptsBrowserCredentialsHasCsrfProtection` falha o build se uma cadeia ganhar login de navegador, Basic, remember-me ou certificado sem `CsrfFilter` (verificado por mutação); critério de `IAM-02`; `IAM-06` testa CSRF | Mitigado no `IAM-02` (PR 23, em `main`): a cadeia do BFF tem CSRF; o tripwire exige `CsrfFilter` em toda cadeia com credencial de navegador e que a cadeia de login o tenha; uma mutação com a sessão verdadeira de uma pessoa e sem o token é recusada |
| R-13 | Padrão de função de lookup (`SECURITY DEFINER` com dono `nexus_lookup`) não funciona como estava descrito: trocar o dono exige que `nexus_lookup` tenha `CREATE` no schema da função (reproduzido em PostgreSQL 17.12: `permission denied for schema public`). A investigação encontrou um segundo defeito: o `search_path = pg_catalog, public` do exemplo é sequestrável por tabela temporária | Baixa (era certa) | Médio | Investigado em PostgreSQL real e decidido no [ADR-013](adr/ADR-013-lookup-function-ownership.md) (alternativa A2, direção aprovada em `GOV-23`): schema dedicado de propriedade da role de migrations, com `CREATE` transitório para a transferência. Receita implementada no `ISO-03` e executada pelo Liquibase 5.0.5 (transferência, falha no meio sem resíduo, substituição); qualquer desvio, inclusive `search_path` sem `pg_temp` por último, reprova o build (`RestrictedLookupCatalog`). Fechado no `IAM-04`: a primeira função real, `lookup.identity_of_principal`, foi criada pela receita num changeset de produção e passa pela verificação no schema da aplicação (`RestrictedLookupCatalogIntegrationTest` com `ApprovedLookupAccess.APPLICATION`) | Fechado (PR 19, em `main`). Revisto em 2026-12-21: o fechamento cobre o risco de propriedade e configuração; o risco funcional é o `R-06`, aberto |
| R-14 | Requisição não autenticada com `kid` desconhecido força uma busca de chaves no provedor de identidade. Com o provedor travado, cada requisição retém uma thread por 30 s: poucas requisições por segundo bastam para esgotar as threads do Tomcat e derrubar também quem tem token válido | Média | Alto (disponibilidade; não expõe dado) | Limite de taxa na busca, timeouts curtos e teste com provedor lento (`SEC-06`) | Mitigado em `SEC-06` (entregue para revisão): uma tentativa a cada 30 s, no máximo 5 s cada. Resta o custo de verificar cada token forjado localmente (CPU), coberto por `SEC-02` (limite de taxa) |
| R-15 | Indisponibilidade do registro de imagens no pipeline: em 2026-12-24 o Docker Hub respondeu com desafio da Cloudflare ao baixar a imagem do Gitleaks, e o job falhou antes de examinar o código (run 51485030562); a reexecução passou | Baixa (uma ocorrência) | Médio: um job de segurança vermelho sem achado real, ou merge atrasado | Uma reexecução quando o log mostra falha de download; não trocar de registro nem criar fallback por uma ocorrência. Se repetir, investigar com evidências antes de propor mudança | Aberto |
| R-16 | Recusas do container antes do Spring (cabeçalhos acima de 8 KB, linha de requisição inválida) saem como página HTML mínima do Tomcat, sem Problem Details nem `correlationId` | Baixa | Baixo | Medido em 2026-12-24 com um `If-Match` de 20 KB: `400 text/html`, sem versão do servidor nem dado do pedido. Vale para todas as rotas e já existia antes do `API-04`. Correção proposta para o `API-05`: uma página de erro do container que responda `application/problem+json` com `request.rejected` | **Resolvido** na campanha adversarial (`SEC-03`, PR 91, commit `bc88894`): o container responde `application/problem+json` com `correlationId` e os cabeçalhos de segurança (`ContainerProblemReportValve`, `ContainerLevelRejectionIntegrationTest`). A linha tinha ficado aberta por engano; reconferido no `WEB-10` |
| R-17 | O `statement_timeout` por transação, previsto no critério original do `ENT-02` e no ADR-006, ainda não existe; só o `lock_timeout` de 5 s é aplicado, localmente, pela reserva de quota, pela administração de membros e pela alteração de projetos | Média | Médio | Uma consulta lenta presa a uma conexão ocupa o pool de 8 até terminar. Proposta: aplicar `lock_timeout` e `statement_timeout` no executor de transação, com valores medidos, numa microtarefa própria (fundação de persistência) | **Resolvido em 2026-12-26** (branch `fix/statement-timeout`): `statement_timeout` de 8 s como padrão de sessão do pool de runtime, valor medido; registro "Limite de execução das instruções (`R-17`)" **Aceito pelo responsável em 2026-12-26** (8 s no pool); cobertura confirmada para M2M, leitura e escrita, fora do executor e fora do pool administrativo ([STACK](architecture/STACK.md), seção 7.8) |
| R-18 | Carimbos de alteração com `now()` (início da transação) recusados pelas constraints de criação quando a transação esperou um lock e alterou uma linha criada depois que ela começou: um membro removido enquanto uma tarefa era criada para ele tinha a remoção recusada (`500`) e a tarefa ficava atribuída a quem saía. Achado pelo gate do `API-03` (`TaskCreationConcurrencyIntegrationTest`, intermitente: 2 de 2 gates completos, cerca de 1 em 30 isolado) | Média | Alto | Quatro triggers passam a usar `clock_timestamp()` (`tasks`, `projects` alteração e arquivamento, `memberships` revogação), em changesets novos; prova determinística sem threads (`RevisionStampClockIntegrationTest`: 3 de 3 falham antes, 3 de 3 passam depois); a classe que falhava passou 120 de 120 em 10 reexecuções e o gate completo passou 2 de 2 | **Corrigido**: integrado na `main` em `1fe90b9` (PR 77), CI 51889716094 e CodeQL 51889716087 verdes |
| R-19 | Uma alteração pode ser gravada sem que a aplicação, ou a pessoa, receba a confirmação: a conexão com o banco cai durante o `COMMIT`, ou a resposta HTTP se perde. A resposta e as telas não diziam que o resultado era desconhecido, e algumas afirmavam que nada tinha sido alterado. Achado por leitura de código na revisão do `WEB-02`. **A premissa registrada estava errada:** a leitura dizia que essa falha respondia `503`, "nada foi alterado"; com a conexão cortada de verdade, a resposta era `500 platform.internal_error` | Baixa | Médio | **Correção:** código próprio, `500 platform.outcome_unknown`, só quando o banco não respondeu ao `COMMIT`; `503` só com rollback comprovado; a interface lê o estado real, não envia de novo e diz se repetir é seguro ([catálogo de erros](api/ERROR_CATALOG.md), seção 3; [interface](architecture/WEB_FRONTEND.md#resultado-desconhecido-r-19)). **Residual:** criar projeto e criar tarefa não têm chave de idempotência; quem repetir depois de conferir a lista pode criar um segundo. Uma compra por cartão gravada sem resposta não é cobrada e segura novas compras até um operador agir ([runbook](operations/runbooks/payment-treatment.md#cartão-cuja-resposta-se-perdeu)) | **Encerrado** em 2026-12-31, com a integração do PR 120 ([registro](#resultado-desconhecido-de-uma-gravação-r-19), [verificação](#verificação-da-main-depois-do-pr-120)) |
| R-20 | Trocar de meio de pagamento cancela o Pix sem perguntar ao provedor se ele acabou de ser pago. Se foi, e o cartão passar, o cliente paga duas vezes; o primeiro dinheiro vira divergência a devolver (`GOV-39`). Achado na revisão do `PAY-03` | Baixa | Alto | Com o `PAY-06`, o Pix trocado continua a ser consultado por 24 horas e o dinheiro é achado sozinho; a cobrança dupla em si não é evitada. **Correção** (`GOV-43`): nenhuma cobrança é cancelada por um pedido de compra; o provedor é consultado fora de transação, e a nova só é feita se a anterior terminou sem dinheiro (ADR-007, seção 5) | **Corrigido** e integrado em 2026-12-30 (PR 119, merge `6ad266b`; [registro](#troca-de-meio-de-pagamento-r-20-gov-43)). Sobra o que só o sandbox mostra: se existe um modo de invalidar um Pix não pago |

## Registro de testes e verificações executados

Ambiente de todas as linhas, salvo indicação: sessão remota efêmera, Linux 6.18, 4 vCPU, 16 GB,
OpenJDK 21.0.13.1, Docker 29.9.3, Compose 5.7.1. **Nada foi executado no notebook de 4 GB.**

### Documentação

| Data | Escopo | O que foi executado | Resultado |
|---|---|---|---|
| 2026-12-20 | Compatibilidade de versões | Consultas somente leitura a Maven Central, Gradle, npm e Docker Hub | Baseline compatível por metadados; ver [`STACK.md`](architecture/STACK.md) |
| 2026-12-20 | Conciliação com o blueprint | Leitura integral do Blueprint v3.1 e comparação requisito a requisito | 128 requisitos rastreados em [`BLUEPRINT_TRACEABILITY.md`](BLUEPRINT_TRACEABILITY.md) |
| 2026-12-20 | Referências entre ADRs | Script que confere título, numeração e destino de cada link para ADR | ADR-000 a ADR-012 presentes; 13 títulos iguais ao índice; 182 links, 0 divergências |
| 2026-12-20 | Diagramas | `mermaid.parse` e `mermaid.render` (Mermaid 13.0.0, Chromium headless) sobre os blocos de `docs/` | 56 blocos, 56 aprovados. A versão usada pelo GitHub não foi verificada |
| 2026-12-20 | Nomenclatura | `scripts/check-naming.sh` | `no numbered chronological label found` |
| 2026-12-20 | Links internos | Script que resolve links relativos e âncoras de todos os arquivos Markdown | 750 links verificados, nenhum quebrado |
| 2026-12-20 | Contrato PagBank | Leitura da documentação oficial em `developer.pagbank.com.br` | 13 tópicos respondidos com 31 referências; nenhuma chamada à API |

### Atualização do Spring Boot para 4.1.4 (`GOV-02`)

Executada em 2026-12-20, no branch `build/spring-boot-4.1.4` (sobre o PR de governança).

| Verificação | Resultado |
|---|---|
| Release, requisitos e BOM | 4.1.4 publicada no Maven Central; Java 17 a 27 e Gradle 8.14+ (tag `v4.1.4`); 29 versões gerenciadas mudam |
| Versões resolvidas e carregadas | Boot 4.1.4, Framework 7.0.12, Security 7.1.4, Tomcat 11.0.30, Liquibase 5.0.5, pgjdbc 42.7.15 (lockfile, `dependencyInsight` e jars da imagem) |
| Vulnerabilidades | Trivy `rootfs`, todas as severidades: 0 avisos antes e depois nos cinco jars afetados; controle positivo com Guava 33.7.1 |
| `./gradlew clean check --no-build-cache` | 311 testes, 0 falhas, 0 ignorados |
| Migrations | Banco existente: 0 executados, 1 já aplicado; volume novo: 1 executado |
| Imagem e smoke | 18 de 18 |
| Trivy `filesystem` e `image`, Gitleaks | Sem achados |
| `SEC-06` e CSRF sobre 4.1.4 | Worktree descartável com este branch e os PRs de `SEC-06` e CSRF: `clean check` com **346 testes, 0 falhas** (os 25 de `SEC-06` incluídos, sobre `spring-security-oauth2-jose` 7.1.4); imagem com as classes de `SEC-06`: smoke 18 de 18, 10 `kid` forjados com o Keycloak pausado → `401` em cerca de 4,5 ms, e após o intervalo uma única tentativa de 3,01 s |

### Fundação executável

| Data | Escopo | Comando | Resultado |
|---|---|---|---|
| 2026-12-20 | Build completo | `./gradlew clean build --no-build-cache` | `BUILD SUCCESSFUL`, 13 tasks executadas; `nexus-backend.jar` (36 MB) com SBOM em `META-INF/sbom/application.cdx.json` |
| 2026-12-20 | Gate do CI | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`, 11 tasks; **93 testes, 0 falhas, 0 erros, 0 ignorados** |
| 2026-12-20 | Unitários e arquitetura | `./gradlew :backend:test` | 47 testes: `ArchitectureRulesDetectionTest` 25, `ModularMonolithArchitectureTest` 14, `InfrastructureImagePinningTest` 8 |
| 2026-12-20 | Integração (PostgreSQL 17.12 real, Testcontainers) | `./gradlew :backend:integrationTest` | 46 testes: `HttpSecurityIntegrationTest` 28, `DatabaseFoundationIntegrationTest` 15, `ApplicationHealthIntegrationTest` 3 |
| 2026-12-20 | Migrations | Liquibase na inicialização, com a role `nexus_migrator` | Primeira subida: 1 changeset executado; reinício: 0 executados, 1 já aplicado |
| 2026-12-20 | Formatação | `spotlessCheck` (parte do `check`) | Aprovado |
| 2026-12-20 | Revisão independente do código | Segunda leitura de todos os arquivos da fundação por um revisor sem acesso às conclusões do autor | Nenhum bloqueador; 2 achados importantes e 8 menores. Corrigidos e retestados: fim de linha em checkout Windows (`.gitattributes`), `EXECUTE` de funções novas aberto a `PUBLIC`, conexão do runtime aos bancos de manutenção, audiência do token removível por variável vazia, duas regras de arquitetura ausentes, portas fixas no profile `dev`, comentários imprecisos. Registrado para `ISO-03`: onde ficam as funções de lookup |
| 2026-12-20 | Detecção de deriva | Alteração proposital de `versions.lock` seguida de `:backend:test` | Build falhou como esperado; restaurado e aprovado |
| 2026-12-20 | Comparação com Boot 4.1.4 | Catálogo e lockfiles alterados temporariamente; `clean check --no-build-cache` | `BUILD SUCCESSFUL`, 80 testes (suíte da data), 0 falhas; arquivos restaurados e conferidos por SHA-256 |
| 2026-12-20 | Imagem | `docker build` do `Dockerfile` (com proxy e CA da sessão) | Sucesso; 492 MB; usuário `10001:10001` |
| 2026-12-20 | Patch da imagem falha fechado | `docker build --network none` | Build falhou no passo de atualização, como esperado |
| 2026-12-20 | Containers | `docker compose up --detach --no-build --wait` | `postgres`, `keycloak` e `app` em estado `healthy` |
| 2026-12-20 | Smoke test HTTP | `scripts/smoke-test.sh` | 12 de 12 verificações aprovadas (probes 200; rotas desconhecidas, actuator sensível, API sem token e `POST` anônimo → 401; token real do Keycloak aceito; token adulterado → 401) |
| 2026-12-20 | Falha de dependência | `docker compose stop postgres` e `stop keycloak`, lendo as probes | Sem banco: liveness 200, readiness 503, recuperação em ~4 s. Sem Keycloak: readiness permanece 200 |
| 2026-12-20 | Profile `dev` | `SPRING_PROFILES_ACTIVE=dev ./gradlew :backend:bootRun` contra a infraestrutura do Compose | Readiness 200; logs legíveis; `/` → 401 |
| 2026-12-20 | Segredos | Gitleaks 8.30.1 na árvore de trabalho e no histórico | Nenhum vazamento |
| 2026-12-20 | Dependências e Dockerfile | Trivy 0.77.0 `filesystem --scanners vuln,misconfig --severity HIGH,CRITICAL --ignore-unfixed` | 1 HIGH na primeira execução (Guava, classpath de build); 0 após a correção |
| 2026-12-20 | Imagem | Trivy 0.77.0 `image --severity HIGH,CRITICAL --ignore-unfixed` | 19 HIGH na base Alpine; 2 HIGH na base Ubuntu sem patch; **0 na imagem final**; 67 jars sem achados |

### Contrato de erros HTTP e correlation id (`API-01`)

Executado em 2026-12-20, no branch `feat/http-problem-details`.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`; **221 testes, 0 falhas, 0 erros, 0 ignorados**. Em relação à fundação (93): 128 adicionados, 0 removidos |
| Testes adicionados | relatórios JUnit | `ErrorCodeTest` 20, `NexusExceptionTest` 2, `CorrelationIdFilterTest` 20, `ProblemCatalogTest` 11, `GlobalProblemHandlerValidationTest` 5, `ProblemDetailFactoryTest` 10, `ProblemTranslationFilterTest` 8, `ContainerErrorControllerTest` 4, `ProblemSecurityBridgesTest` 7, `ProblemDetailsIntegrationTest` 34, `IdentityProviderOutageIntegrationTest` 4, `ContainerLevelRejectionIntegrationTest` 3 |
| Testes alterados | `HttpSecurityIntegrationTest` (28, mesma quantidade) | As asserções de corpo vazio em `401` e `404` foram **substituídas por asserções mais fortes**: documento de problema completo, `code` esperado e correlation id igual no header e no corpo |
| Verificação por mutação | Handler de `500` alterado para publicar a mensagem da exceção; limpeza do MDC removida; filtro de tradução desativado | 3 testes de integração e 3 testes do filtro de correlação falharam nos dois primeiros casos; 3 testes de integração falharam no terceiro. Código restaurado e suíte verde de novo |
| Imagem e ambiente | `docker build` + `docker compose up --detach --no-build --wait` | Três containers `healthy` |
| Smoke test | `scripts/smoke-test.sh` | 18 de 18: probes, negação padrão, contrato de erro (`401`, `404`, token adulterado), correlation id preservado quando bem formado e substituído quando malformado, desafio `WWW-Authenticate` literal sem e com token recusado, fluxo de token com o Keycloak real |
| Nomenclatura | `scripts/check-naming.sh` | sem rótulo cronológico numerado |

Observado em runtime e registrado como limite: requisição que o container rejeita antes da
aplicação (linha de requisição malformada) recebe `400` com página HTML genérica, sem versão do
servidor.

#### Revisão independente do contrato de erros

Feita depois da primeira versão verde (184 testes), por um revisor sem acesso às conclusões do
autor. Cada achado foi reproduzido antes da correção, em runtime ou por leitura do bytecode do
framework, e tem teste que falha sem ela.

| # | Severidade | Achado | Como foi confirmado | Correção |
|---|---|---|---|---|
| 1 | Alta | `details[].message` copiava a mensagem de falha de conversão do framework, que cita o valor enviado e tipos Java | Leitura do código e teste com a mensagem real | Texto fixo `has an invalid format` para falha de conversão |
| 2 | Média | Exceções que o framework classifica como `500` (variável de caminho ausente, valor de retorno reprovado) eram respondidas como `400` | Teste que entra pelo dispatch do framework | Catálogo de erros do cliente só é consultado para status `4xx` |
| 3 | Média | `4xx` fora do catálogo saía sem `type`; sem `title` quando o código não tem frase registrada | Bytecode do `ProblemDetail` (campo `type` nulo por padrão) | `about:blank` e `title` escritos explicitamente |
| 4 | Média | Exceção lançada em filtro era registrada duas vezes, uma delas pelo container, com stack trace e sem correlation id; ocorria em toda requisição autenticada durante indisponibilidade do provedor de identidade | Teste de controle que captura o log do container | `ProblemTranslationFilter`: tradução antes do container, um único log correlacionado |
| 5 | Média | Query string com percent-encoding inválido (`?limit=%zz`) respondia `500` com log de erro em rota que lê parâmetros | Reproduzido por socket: `500 platform.internal_error` | Tratada como `400 request.invalid_parameter` |
| 6 | Média | `WWW-Authenticate` explicava o motivo da recusa (`error_description`) e refletia o cabeçalho `Host` em `resource_metadata` | `curl` na imagem em execução | Desafios fixos (`BearerChallenge`) |
| 7 | Média | `instance` ecoava parâmetros de caminho (`;jsessionid=...`) | `curl` na imagem em execução | Parâmetros de caminho e barras iniciais repetidas removidos |
| 8 | Baixa | Pontes de segurança e ramos de falha fechada sem teste | Leitura dos testes existentes | `ProblemSecurityBridgesTest` |
| 9 | Baixa | Sem tratamento para resposta já iniciada ou cliente desconectado | Leitura do código; sem reprodução determinística | Filtro devolve esses casos ao container; classificação da desconexão registrada como `API-06` |
| 10 | Baixa | `server.error.*` não é mais lida pelo Spring Boot 4 | Metadados de configuração do Boot 4.1.3 | `spring.web.error.*` |
| 11 | Baixa | Javadoc de `NexusException` prometia que a causa ia para o log em qualquer caso | Leitura do `ProblemLogger` | Javadoc corrigido |
| 12 | Baixa | Catálogo afirmava que todo o documento era verificado por teste | Leitura do `ProblemCatalogTest` | Texto restrito às seções 2 e 3, com tabela regra → teste |
| 13 | Baixa | Smoke test: captura do `code` podia pegar o de `details`; verificação fraca do id substituído | Leitura do script | Primeira ocorrência de `code`; formato UUID exigido |

### Revisão de CSRF das cadeias HTTP (`EXT-07`)

Executada em 2026-12-20, no branch `test/csrf-exposure-of-security-chains`, sobre `main` em
`5683e33`. Detalhe e alternativas em [`HTTP_SECURITY_CHAINS.md`](security/HTTP_SECURITY_CHAINS.md).

| Verificação | Como | Resultado |
|---|---|---|
| Credenciais que o navegador anexa sozinho, nas três cadeias | `POST` de formulário com `Origin` de outro site, carregando cookies (`JSESSIONID`, `SESSION`, `KEYCLOAK_SESSION`, `AUTH_SESSION_ID`), `Authorization: Basic` ou `Authorization: Negotiate` | `401` `auth.authentication_required` em todos os casos; nenhum `Set-Cookie` |
| Token fora do cabeçalho | Token **válido** em corpo de formulário (`access_token=`) e em query string | `401` nos dois |
| Preflight CORS de outra origem | `OPTIONS` com `Origin` e `Access-Control-Request-Headers: authorization` | Sem `Access-Control-Allow-Origin` nem `Access-Control-Allow-Credentials` |
| Sessão após autenticação | Token válido com cookies forjados | `404` (token aceito, rota inexistente), nenhum `Set-Cookie` |
| Tripwire | Filtros de cada uma das 3 cadeias carregadas | Nenhum filtro de credencial de navegador sem `CsrfFilter` |
| Mutação do tripwire | `httpBasic` acrescentado de propósito à cadeia da API | Tripwire falhou; arquivo restaurado byte a byte |
| Detecção isolada | `BrowserCredentialFiltersTest` (3) | Basic e form login sem CSRF acusados; mesma cadeia com `CsrfFilter` aceita |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`; **321 testes, 0 falhas, 0 erros, 0 ignorados** (186 unitários e de arquitetura, 135 de integração). Em relação aos 311 anteriores: 10 adicionados, 0 removidos |

Conclusão: os três alertas descrevem uma configuração intencional, sem credencial ambiente a
explorar. Não houve supressão, exclusão de consulta nem mudança de código para contornar o
scanner. A dispensa fica com o responsável (`EXT-07`).

### Contexto de tenant por transação (`ISO-01`)

Executado em 2026-12-20, no branch `feat/tenant-transaction-context`.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`, 11 tasks; **308 testes, 0 falhas, 0 erros, 0 ignorados** (180 unitários e de arquitetura, 128 de integração). Em relação a `API-01` (221): 87 adicionados, 0 removidos. Em relação à fundação (93): 215 adicionados, 0 removidos |
| Testes unitários adicionados (36) | relatórios JUnit | `TenantIdTest` 24, `IdentityIdTest` 4, `TenantContextTest` 2, `TenantTransactionRunnerTest` 2, `JdbcTenantTransactionRunnerConstructionTest` 4 |
| Testes de arquitetura adicionados (10) | relatórios JUnit | `ModularMonolithArchitectureTest` 14 → 16 (duas regras novas), `ArchitectureRulesDetectionTest` 25 → 31 (violações propositais das regras novas e da API do driver fora da persistência), `TenantSettingOwnershipTest` 2 |
| Testes de integração adicionados (41) | relatórios JUnit; PostgreSQL 17.12 real, role `nexus_app` | `JdbcTenantTransactionRunnerIntegrationTest` 16, `TenantTransactionNestingIntegrationTest` 12, `TenantSettingPostgresBehaviourIntegrationTest` 8, `TenantTransactionWiringIntegrationTest` 3, `TenantTransactionConcurrencyIntegrationTest` 2 |
| Testes alterados | — | Nenhum teste existente foi removido ou teve asserção enfraquecida. `ArchitectureRulesDetectionTest` e `ArchitectureRules` ganharam casos |
| Verificação por mutação | Nove alterações do adapter, uma por vez, seguidas de `:backend:integrationTest --tests '*shared.adapter.outbound.persistence*'` | Testes que falharam, de 41: parâmetro com escopo de sessão 9; `set_config` não executado 22; participação em transação de outro tenant 2; marca em memória não removida 28; guarda ignorando o tenant 1; sem verificação antes do commit 4; conexão que não expõe o driver ignorada 1; violação sem condenar a transação 4; `read` sem modo somente leitura 2. Código restaurado e conferido byte a byte |
| Comportamento do PostgreSQL | `psql` no banco do Compose e `TenantSettingPostgresBehaviourIntegrationTest` | Sessão nova: parâmetro `NULL`. Depois de transação que o definiu: string vazia. `set_config(..., true)` funciona em transação somente leitura. Em autocommit o valor não alcança o comando seguinte. Com `false`, sobrevive ao commit. Valor malformado: `22P02` na avaliação da policy |
| Scripts de diagnóstico | `infra/postgres/diagnostics/*.sql` em PostgreSQL 17.12 descartável, provisionado pelo script do projeto | Estado saudável sem achados; sete defeitos provocados (entre eles `BYPASSRLS`, valor persistente na role, tabela sem `FORCE`) apontados cada um pelo bloco correspondente; estado saudável de novo depois de desfeitos |
| Imagem e ambiente | `docker build` a partir deste branch + `docker compose up --detach --no-build --wait` | Três containers `healthy`; a aplicação sobe com o adapter de transação ligado ao pool de runtime |
| Smoke test | `scripts/smoke-test.sh` | 18 de 18 verificações aprovadas, as mesmas de `API-01` (nenhum endpoint novo) |
| Runbook de vazamento de contexto | Comandos dos passos 3.1, 3.2 e 4.3 de [`tenant-context-leak-investigation.md`](operations/runbooks/tenant-context-leak-investigation.md) no ambiente do Compose | Resultado saudável em todos os blocos |
| Nomenclatura, links e diagramas | `scripts/check-naming.sh`; verificador de links; `mermaid.parse` e `mermaid.render` sobre `docs/` | Sem rótulo cronológico; nenhum link quebrado; 58 blocos Mermaid, 58 aprovados |

Achado relevante durante a implementação, encontrado por teste que falhou: quando o trabalho
engole a falha de um comando, o PostgreSQL responde ao `COMMIT` com rollback e o pgjdbc 42.7.14 não
sinaliza. A chamada retornava com sucesso sem nada persistido. Corrigido no adapter, com três
testes ([STACK](architecture/STACK.md) 4.9).

### Linha de base de Row-Level Security (`ISO-02`)

Executado em 2026-12-20, no branch `feat/tenant-row-level-security-baseline`, a partir de `main`
(`5683e33`). Detalhe em [`TENANT_ROW_LEVEL_SECURITY.md`](architecture/TENANT_ROW_LEVEL_SECURITY.md).

| Verificação | Como | Resultado |
|---|---|---|
| Schema migrado conforme | `TenantIsolationCatalogIntegrationTest`, schema `public` depois de todas as migrations | 0 violações; nenhuma relação de aplicação fora de `public` |
| A verificação enxerga o que promete | 28 objetos de fixture: 23 quebrados (cobrindo as 18 regras, incluindo grant por coluna, só policy restritiva e uma função) e 5 conformes | Cada objeto quebrado acusado exatamente pela sua regra; nenhum conforme acusado |
| Isolamento entre duas organizações | `TenantRowLevelSecurityIntegrationTest`: 15 testes cobrindo os 18 cenários pedidos (o de troca de tenant é o teste de `ISO-01`) | 15 de 15; leituras positivas exatas das duas organizações em cada caso negativo |
| Mutação: policy `USING (true) WITH CHECK (true)` | Fixture alterado de propósito | 13 de 15 falharam |
| Mutação: FK só em `id` | Fixture alterado de propósito | Teste da FK cruzada falhou (e a leitura exata de A, contaminada pelo filho cruzado) |
| Mutação: verificador sem a regra de `FORCE` | Verificador alterado de propósito | Prova de detecção falhou. Arquivos restaurados byte a byte nas três mutações |
| Plano de execução | 50 organizações × 400 linhas, `ANALYZE`, `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` | Predicado da policy como `Index Cond`; contagem: 400 de 20.000 linhas, 0,13 ms; busca por pai: `Index Scan` no índice `(tenant_id, parent_id)`, 0,04 ms. Laboratório |
| Gate completo | `./gradlew clean check --no-build-cache` | **331 testes, 0 falhas, 0 erros, 0 ignorados** (183 + 148). Em relação aos 311 de `main`: 20 adicionados, 0 removidos, 0 alterados |

O risco `R-13` segue com o texto anterior até `ISO-03`, que o fecha com a implementação validada; a
aprovação da direção está em `GOV-23` (decisões tomadas).

Limites: nenhuma tabela de negócio existe, então o isolamento está provado sobre tabelas de
teste com a forma exigida, não sobre dados reais; custo isolado do `set_config` não medido;
nada executado no notebook de 4 GB.

### Integração entre sistemas com scopes mínimos (`IAM-01`, `IAM-03`)

Executado em 2026-12-21 no branch `feat/integration-api-scopes`, a partir de `main` em `69dbf07`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| CI de `main` em `69dbf07` | API do GitHub | `CI` [50759414709](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50759414709) e `CodeQL` [50759414849](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50759414849) `success`, tentativa 1; 7 checks verdes, nenhum cancelado ou reexecutado |
| Token M2M antes da mudança | Keycloak real do ambiente local, payload decodificado sem imprimir o token | Audiência `account` com `manage-account`, `manage-account-links`, `view-profile`; papéis de realm; `scope` `profile email`; `clientHost`/`clientAddress` |
| Realm novo em Keycloak descartável | `docker run` isolado na porta 18081 | Sem scope: só `iss`, `sub`, `aud` (`nexus-api`), `azp`, `scope`, `typ`, `iat`, `exp`, `jti`; `projects:read`, `tasks:read` e os dois emitidos como pedidos; `projects:write` e `profile`: `invalid_scope`; segredo errado e client desconhecido recusados; password grant recusado nos dois clients; Client Credentials recusado no BFF |
| Gate completo | `./gradlew clean check --no-build-cache` | **626 testes, 0 falhas, 0 ignorados**: 327 em `test` (310 de base + 17 novos: 12 do realm, 5 do catálogo) e 281 + 18 = 299 em `integrationTest` (14 de autorização por scope, 4 de negócio bloqueado). Nenhum teste removido; 4 classes ajustadas porque "token válido + rota inexistente" passou de `404` a `403` (`HttpSecurityIntegrationTest`, `CrossSiteRequestExposureIntegrationTest`, `IdentityProviderKeyRefreshIntegrationTest`, `ProblemDetailsIntegrationTest`) |
| Mutações | Script local, uma por vez | 4 de 4 reprovadas: sem negação por padrão; scope não verificado; qualquer scope aceito; método ignorado |
| Smoke com Keycloak real recriado | `scripts/smoke-test.sh` | 34 de 34 (27 anteriores + 7 novos: claims mínimas, scopes emitidos, sem scope `403`, desafio `insufficient_scope`, negócio bloqueado com todos os scopes, Bearer ignorado no BFF, `invalid_scope`, segredo errado `401`) |
| Queda e volta do Keycloak | `docker compose stop/start keycloak` | Durante a queda: token emitido segue validado (`403`, autenticado), token adulterado `401`, nenhum token novo. Na volta (chave nova): token novo aceito na 3ª tentativa, dentro dos 30 s do `SEC-06`; token antigo `401`. Nenhuma assinatura de token nos logs |

### Organização e raiz do tenant (`ORG-01`)

Executado em 2026-12-21 no branch `feat/organization-domain-and-persistence`, empilhado sobre
`docs/global-table-access-and-planning` (PR 28, `68ec8bd`), que parte de `main` em `9283426`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **591 testes, 0 falhas, 0 ignorados**: 310 em `test` (254 de base + 56 novos do domínio) e 281 em `integrationTest` (253 de base + 28 novos: 11 de isolamento da raiz, 10 do repositório, 5 do verificador, 2 de paridade). Nenhum teste removido |
| Mutações | Script local, uma por vez, arquivo restaurado depois | 9 de 9 reprovadas: sem `FORCE`; `UPDATE` concedido; `USING (true)`; toda duplicidade como slug ocupado; sem guarda de transação; `CHECK` de nome sem direção de texto; slug com 2 caracteres; `INSERT (status)` concedido; leitura do `nexus_lookup` |
| Upgrade a partir do schema da `main` | Ambiente Compose com volume da `main`, imagem do branch | Liquibase: `Run: 1`, `Previously run: 4`; identidades existentes preservadas |
| Reexecução | Reinício da aplicação | `Run: 0`, `Previously run: 5` |
| Falha no meio do changeset | Banco descartável, script do changeset + `GRANT` para role inexistente, `--single-transaction` | Erro; tabela ausente e nenhuma policy. Sem a linha de falha: tabela e 1 policy |
| Catálogo real | `pg_class`, `pg_policy`, `pg_attribute`, `pg_constraint`, `pg_indexes` | Dono `nexus_migrator`, RLS `t`/`t`, ACL `nexus_app=r`, `INSERT` só em `id`, `slug`, `name`; policy canônica sobre `id`; 7 constraints; 2 índices (PK e slug) |
| Sonda como `nexus_app` no ambiente | `psql` com a role de runtime | Sem contexto: 0 linhas; A vê só A (`ACTIVE`, versão 0); criar outra organização no contexto de A: `42501`; `UPDATE`: `42501`. Linhas da sonda removidas depois |
| Smoke test HTTP | `scripts/smoke-test.sh` | 27 de 27 |
| Diagramas | `scripts/render-diagrams.sh 04-c4-component 17-entity-relationship 38-organization-concepts`, `--check` | 3 visões renderizadas nos dois temas e inspecionadas; índice completo e atual |
| Nomenclatura | `scripts/check-naming.sh` | Nenhum rótulo cronológico |

### Estabilização da `main` depois do PR 45 (`INC-01`)

Executado em 2026-12-22 sobre a `main` em `7adf83d` (branch `fix/ci-secret-scanning`, sem mudança
de código de produção).

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Estado dos PRs | API do GitHub | 39, 40, 41, 43, 44 e 45 integrados (merge commits `d24f032`, `487e416`, `7adf83d`; 40, 43 e 44 marcados como integrados pelo GitHub porque seus commits chegaram por 41 e 45); 42 fechado sem merge; nenhum PR aberto |
| Conteúdo | `git diff` do head de cada PR contra o merge | Árvores idênticas; commits do 43, 44 e 45 alcançáveis pela `main`; `96f6182` fora da `main` |
| CI da `main` | Runs 51023353183 (`d24f032`), 51023464343 (`487e416`), 51023687100 (`7adf83d`) | Gitleaks vermelho nos três (`INC-01`); em `7adf83d`, `Backend build and tests` vermelho por `429 Too Many Requests` do Maven Central ao baixar as dependências novas de validação, e imagem pulada; demais jobs verdes |
| CodeQL da `main` | Runs 51023353290, 51023464258, 51023686966 | Verdes |
| Gitleaks no modo do CI | Clone limpo com todas as branches, imagem fixada por digest | 1 achado: `generic-api-key`, `AuditTrailIntegrationTest.java:71`, commit `96f6182`, alcançável só por `feat/transactional-audit`; sem tags; valor redigido |
| Gate completo | `./gradlew clean check --no-build-cache` | **1.182 testes, 0 falhas, 0 erros, 0 ignorados** (762 em `test`, 420 em `integrationTest`); SBOM CycloneDX 1.6 com 144 componentes |
| Migrations | Compose: imagem da `main` anterior em banco vazio, upgrade para `7adf83d`, reexecução, `7adf83d` em banco vazio | `Run: 8`; `Run: 7` sobre 8; `Run: 0` sobre 15; `Run: 15` |
| Smoke e laboratório | `scripts/smoke-test.sh`, `scripts/onboarding-demo.sh` | 34 de 34; 24 de 24 (7 HTTP, 17 de banco). Falha controlada (slug ocupado) sem resíduo: 2 linhas em cada uma das seis tabelas, nenhum órfão |
| Recuperação | `scripts/operations/recovery-lab.sh` com a imagem de `7adf83d` | 16 `PASS`, 0 `FAIL`, 14 recusas esperadas; catálogo (155 fatos) e dados idênticos; aplicação com `Run: 0` |
| Trivy | Como no CI | 0 achados altos ou críticos |

### Encerramento do incidente do secret scan (`INC-01`)

Executado em 2026-12-23 sobre a `main` em `5db4de7` (PR 47 integrado; nenhuma mudança de código de
aplicação desde `35aa268`, nem desde `7adf83d` fora de workflow e documentação).

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Branch obsoleta | `git fetch --all --prune`, `git ls-remote --heads`, API de branches | Excluída pelo responsável; `ls-remote` vazio; API `Branch not found`; nenhuma outra branch removida |
| Gitleaks no modo do CI | Clone limpo com todas as branches e tags, imagem fixada por digest, `--redact` | 40 branches, 0 tags, `96f6182` inexistente no clone; 87 commits, nenhum achado, saída 0 |
| CI da `main` | Run 51230798983, tentativa 2 (só o job que falhou) | `Secret scan (Gitleaks)`: 87 commits, `no leaks found`; os outros quatro jobs verdes na tentativa 1; run `success` |
| CodeQL da `main` | Run 51230799017 | `Analyze (java-kotlin)` verde |
| Gate completo | `./gradlew clean check --no-build-cache` em `5db4de7` | **1.182 testes, 0 falhas, 0 erros, 0 ignorados** (762 + 420); SBOM com 144 componentes |
| Smoke, laboratório e recuperação | Medidos em `7adf83d` | Válidos para `5db4de7`: `git diff --name-only 7adf83d 5db4de7` sem arquivo em `backend`, `infra`, `scripts`, `compose.yaml`, `Dockerfile` ou Gradle; job de imagem e smoke do CI verde em `5db4de7` |

### Isolamento adversarial e regressão de recuperação (`ISO-05`, `VAL-03`)

Executado em 2026-12-22 no branch `test/tenant-isolation`, empilhado sobre `feat/organization-provisioning`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **1.182 testes, 0 falhas, 0 ignorados**: 762 em `test` e 420 em `integrationTest` (+9). Nenhum teste removido |
| Suíte adversarial | `BusinessTablesIsolationIntegrationTest` | 9 de 9. A primeira execução falhou numa asserção do próprio teste (mensagem do wrapper do Spring em vez do SQLSTATE); o banco já recusava `row_security = off` com `42501` |
| Mutação | Policy de `subscriptions` com `WITH CHECK (true)`, arquivo restaurado por hash | Reprovada por `aCannotAttachAnythingToB` e pelo verificador de isolamento |
| Laboratório de recuperação | `scripts/operations/recovery-lab.sh` com a imagem da pilha | Origem com 15 changesets, 2 identidades, 2 organizações, 3 memberships, 2 períodos de plano, 2 eventos de auditoria, 2 registros de idempotência; catálogo idêntico (155 fatos); dados idênticos (10 tabelas); 16 verificações `PASS`, inclusive as 4 novas; aplicação sobe no banco restaurado com `Run: 0`; 14 recusas esperadas, inclusive a nova (trigger da auditoria desabilitado: 2 verificações falham) |

### Provisionamento atômico de organizações (`ORG-02`)

Executado em 2026-12-22 no branch `feat/organization-provisioning`, empilhado sobre `feat/business-audit-trail`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **1.173 testes, 0 falhas, 0 ignorados**: 762 em `test` (+16) e 411 em `integrationTest` (+23). Nenhum teste removido; `BrowserSession` ganhou envio de corpo JSON e as declarações de catálogo ganharam `provisioning_requests` e a função nova |
| Banco real | `OrganizationProvisioningIntegrationTest` | 15 de 15: seis tabelas conferidas linha a linha; resolvedor acha o criador como OWNER e só ele; replay; conflito; outra pessoa com a mesma chave; 8 concorrentes com a mesma chave (1 organização, 1 execução); 6 concorrentes com o mesmo slug (1 vence, sem resíduo); falha depois da organização, depois do OWNER, no plano, na auditoria e depois de tudo antes do commit, sem resíduo e com retry; aninhamento recusado; privacidade do registro |
| HTTP real | `OrganizationProvisioningHttpIntegrationTest` | 8 de 8: `201` com `Location`; replay idêntico; `409` (2); `400` (6 casos); `401` com token CSRF; `403` sem token (CSRF antes da autenticação); campos extras ignorados |
| Descobertas dos testes, corrigidas | — | `ON CONFLICT (colunas)` exige `SELECT` nas colunas do alvo: trocado por `ON CONFLICT DO NOTHING` sem alvo, sem dar `SELECT` à runtime. O verificador de isolamento trata toda tabela com `tenant_id` como tenant-scoped: a coluna da organização criada virou `organization_id`, sem enfraquecer o verificador |
| Mutações | Uma por vez, arquivos restaurados e conferidos por hash | **3 de 3 reprovadas**: conflito ignorado no registro (3 testes); impressão digital ignorada (unitário e banco); OWNER omitido (10 testes) |
| Migrations no Compose | Imagem da `main` em banco vazio, depois imagem da pilha, depois reinício | Banco vazio com `main`: `Run: 8`; upgrade: `Run: 7`, `Previously run: 8`; reexecução: `Run: 0`, `Previously run: 15`; pilha nova em banco vazio: `Run: 15` |
| Smoke com Keycloak real | `scripts/smoke-test.sh` | 34 de 34 |
| Laboratório | `scripts/onboarding-demo.sh` | 24 de 24: Ana e Bruno pelo Keycloak real; criação, replay, chave reutilizada, slug alheio (HTTP); seis tabelas por organização, uma só gravação no replay, isolamento pela role de runtime (banco) |
| Latência de laboratório | 30 criações e 30 replays por HTTP | Criação p50 4,7 ms, p95 7,5 ms; replay p50 3,5 ms, p95 4,5 ms. Ambiente local, não produção |
| Logs | Logs da aplicação no laboratório | Replay em `INFO` só com o id da organização; 0 ocorrências de nome ou slug |

Não executado neste PR: a regressão de recuperação (`VAL-03`) com as tabelas novas, feita no PR de
isolamento (registro adiante).

### Trilha de auditoria (`AUD-01`)

Executado em 2026-12-22 no branch `feat/business-audit-trail`, empilhado sobre `feat/plan-catalog`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **1.134 testes, 0 falhas, 0 ignorados**: 746 em `test` (+21) e 388 em `integrationTest` (+7). Nenhum teste removido |
| Testes novos | `AuditEventTest` 19, `DefaultRecordAuditEventUseCaseTest` 2, `AuditTrailIntegrationTest` 7 | 28 de 28; catálogo de isolamento aceita `audit_events` sem mudança no verificador |
| Mutações | Uma por vez, arquivo restaurado e conferido por hash | **2 de 2 reprovadas**: ator que não vem do contexto; guarda de transação removida do adapter |

### Catálogo de planos, assinatura e consumo (`ENT-01`)

Executado em 2026-12-22 no branch `feat/plan-catalog`, empilhado sobre `feat/access-permission-refinements`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **1.106 testes, 0 falhas, 0 ignorados**: 725 em `test` (+7: `PlanTest` 3, `DefaultStartFreePlanUseCaseTest` 4) e 381 em `integrationTest` (+9: `PlanCatalogIntegrationTest` 4, `EntitlementsPersistenceIntegrationTest` 5; a fixture nova entrou no teste existente do verificador de tabelas globais). Nenhum teste removido |
| Primeira tentativa da migration | Integração | Falhou com `new row violates row-level security policy for table "plans"`: `FORCE` vale para o dono. Corrigido gravando o catálogo antes de ligar o RLS, no mesmo changeset (nunca aplicado fora dos testes) |
| Mutações | Uma por vez, arquivo restaurado e conferido por hash | **2 de 2 reprovadas**: FREE que exige pagamento aceito no provisionamento; regra nominal de leitura removida do verificador |
| Varreduras | Nomenclatura, links, `git diff --check` | Limpos; 1.335 links, 0 quebrados |

Não executado neste PR: instalação e upgrade com o Compose e restauração do VAL-03, feitos sobre a
pilha completa no `ORG-02` (registro adiante).

### Decisões de produto da matriz (`GOV-25`)

Executado em 2026-12-22 no branch `feat/access-permission-refinements`, empilhado sobre o PR 39
(`feat/role-based-access-control`, `02e551d`).

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **1.090 testes, 0 falhas, 0 ignorados**: 718 em `test` e 372 em `integrationTest`; +17 sobre o PR 39 (5 células novas × 3 perguntas e 2 cenários: listar não é administrar; plano para todos, dinheiro só para o OWNER). Nenhum teste removido; o cenário "OWNER não concede OWNER" foi substituído por "só o OWNER concede OWNER" |
| Mutações | Uma por vez, arquivo restaurado e conferido por hash | **4 de 4 reprovadas**: VIEWER listando colaboradores; MEMBER com a lista administrativa; VIEWER sem leitura de plano; ADMIN convidando OWNER |
| Varreduras | Nomenclatura, links, `git diff --check` | Limpos; 1.331 links, 0 quebrados |

### Matriz de permissões (`ACC-01`)

Executado em 2026-12-22 no branch `feat/role-based-access-control`, criado a partir de `main` em
`12f28b6`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Estado de partida | API do GitHub, `git` | `main` em `12f28b6` (merge do PR 38, árvore idêntica ao head `6a6e900`); CI 50996245242 e CodeQL 50996245418 `success`, tentativa 1; nenhum PR aberto; branch padrão `main`; ruleset `main-protection` desativado e sem alvo; API de code scanning `403` para esta sessão |
| Gate completo | `./gradlew clean check --no-build-cache` | **1.073 testes, 0 falhas, 0 ignorados**: 701 em `test` (369 de base + 328 da matriz + 4 do guard) e 372 em `integrationTest` (358 de base + 7 de banco + 7 HTTP). Nenhum removido; alterado só `TenantAccessScenario` (auxiliar de troca de papel). Repetido depois da correção da revisão, com o mesmo resultado |
| Matriz célula a célula | `RolePermissionMatrixTest` | 105 células × 3 perguntas (sem fatos, fatos que satisfazem, fatos que violam cada condição) contra uma tabela esperada escrita à mão a partir da matriz de produto, mais 13 cenários nomeados (ADMIN financeiro, ADMIN e OWNER, elevação a OWNER, MANAGER e membros, MEMBER e tarefa alheia, VIEWER sem escrita, OWNER sem conceder OWNER, matriz incompleta, imutabilidade, nulos) |
| Guard | `DefaultPermissionGuardTest` (4) | Papel de cada organização; `require` com recusa constante para as duas recusas; nulos |
| PostgreSQL real com o resolvedor | `TenantPermissionIntegrationTest` (7) | OWNER em A e MEMBER em B, troca A → B → A, C revogada e D sem vínculo, suspensa, ADMIN e o OWNER, papel alterado entre operações, revogação, acesso de A não opera em B |
| HTTP com login real | `PermissionHttpIntegrationTest` (7) | Rotas de teste de auditoria e de configurações: `200`/`204` permitidos, `403 authorization.permission_denied` sem papel no corpo, `404 tenant.not_found`, `403 tenant.suspended`, `401`, CSRF antes da matriz, promoção e rebaixamento entre requisições |
| Mutações | Uma por vez, arquivo restaurado e conferido por hash | **9 de 9 reprovadas**: ADMIN com `PLAN_SUBSCRIBE`; VIEWER com `TASK_UPDATE`; MANAGER sem a condição de atribuição; matriz incompleta aceita; papel do acesso ignorado (sempre OWNER); célula negada invertida; fato ausente satisfazendo condição; ADMIN agindo sobre OWNER; `require` deixando passar recusa por recurso |
| Revisão de Tech Lead | Releitura do disco | Corrigidos: célula com regra nula aceita na construção (agora falha, com teste); comentário quebrado pela formatação; auxiliar de troca de papel duplicado em dois testes (movido para `TenantAccessScenario`) |
| Smoke com Keycloak real | Imagem do branch, `scripts/smoke-test.sh` | 34 de 34; Liquibase `Run: 0`, `Previously run: 8` (nenhuma migration nova) |
| Varreduras | Gitleaks, Trivy como no CI, nomenclatura, diagramas, links, `git diff --check` | Sem vazamento; 0 achados altos ou críticos; nomenclatura limpa; diagramas atuais; 1.330 links, 0 quebrados; árvore limpa |
| Diagramas | Visões 36, 37 e 38, nos dois temas | Matriz marcada como implementada; visão 36 com as dez etapas da requisição à resposta |

Não executado: nenhuma rota de produção usa a matriz, então o smoke não a exercita; a prova HTTP é
a rota de teste. Os fatos de cada recurso (atribuição a projeto, responsável pela tarefa, papel do
alvo) só existirão com os casos de uso de `ACC-02`, projetos e tarefas.

### Resolução do tenant (`ISO-06`)

Executado em 2026-12-22 no branch `feat/tenant-context-resolution`, criado a partir de `main` em
`f4c0640`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Estado de partida | API do GitHub, `git` | `main` em `f4c0640`, CI e CodeQL verdes; PR 34 integrado; PR 36 (`main` → branch antiga) fechado sem merge com autorização; PR 37 aberto, verde, sem conflito; branch padrão `main`; ruleset `main-protection` desativado e sem alvo |
| Gate completo | `./gradlew clean check --no-build-cache` | **727 testes, 0 falhas, 0 ignorados**: 369 em `test` (338 de base + 25 novos + 6 de arquitetura) e 358 em `integrationTest` (328 de base + 15 de banco + 15 HTTP). Nenhum removido; alterados só `ArchitectureRules` e `ArchitectureRulesDetectionTest` (2 regras e 2 provas novas) |
| Testes unitários novos | `DefaultTenantAccessResolverTest` (11), `TenantAccessArgumentResolverTest` (7), `DefaultFindActiveMembershipUseCaseTest` (6), `MembershipRoleParityTest` (1) | Todos aprovados |
| Integração com PostgreSQL real | `TenantAccessResolutionIntegrationTest` (15), `TenantAccessHttpIntegrationTest` (15) | Todos aprovados; cenário A, B, C (revogada), D e suspensa; três pessoas; login real do BFF no teste HTTP |
| Arquitetura | `ModularMonolithArchitectureTest` (18 regras), `ArchitectureRulesDetectionTest` (35) | Regras novas: nenhum módulo além do `bootstrap` depende de `access`; só `access` cria `AuthenticatedIdentity`; cada uma reprova a sua fixture |
| Mutações | Uma por vez, arquivo restaurado depois | **10 de 10 reprovadas**: sem checagem de suspensão; sem checagem de identidade; acesso sem membership; consulta sem filtro de organização (com e sem a guarda do use case); suspensa lida como ativa; papéis trocados; guarda do use case removida; cabeçalho sobrepondo a rota; token de integração tratado como anônimo |
| Desempenho | Laboratório numa transação desfeita: 2.000 organizações, 5.000 identidades, ~20.000 memberships | Plano só por índice (`identities_issuer_subject_key`, `memberships_identity_id_idx`, `tenants_pkey`), 0,17 ms; 0,29 ms por resolução (4 organizações) e 0,41 ms (50), no servidor; 0 linhas restantes |
| Smoke com Keycloak real | Imagem construída do branch, `scripts/smoke-test.sh` | 34 de 34; Liquibase `Run: 0`, `Previously run: 8` (nenhuma migration nova) |
| Varreduras | Gitleaks, Trivy como no CI, nomenclatura, diagramas, links, `git diff --check` | Sem vazamento; 0 achados altos ou críticos; nomenclatura limpa; diagramas atuais; 1.310 links, 0 quebrados; árvore limpa |
| Diagramas | Visões 36 (redesenhada como fluxo da requisição), 37 e 38, nos dois temas | Inspecionadas; corrigido o identificador da matriz de permissões (`ACC-01`, não `ACC-02`) nas visões 37 e 38 e em três documentos |

Não executado: nenhuma rota de produção usa o resolvedor, então o smoke não o exercita; a prova
HTTP é a rota de teste. O efeito de duas retiradas do pool por requisição sob saturação não foi
medido. O runbook de problemas de autorização (`OBS-06`) depende do `ACC-01` e da primeira rota de
produção.

### Auditoria de branches, PRs e merges depois do PR 34

Executada em 2026-12-21, sobre `main` em `f4c0640`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Branches remotas | `git fetch --all --prune`, `git branch -r --merged/--no-merged origin/main` | 29 branches; 27 contidas em `main`. Fora dela: `claude/quirky-gauss-50f6dz` (5 commits exclusivos) e `feat/executable-backend-foundation` (1), todos commits de merge |
| Conteúdo exclusivo dessas duas | `git rev-list --no-merges`, `git cherry`, comparação de cada blob com todos os blobs da história de `main` | 0 commits sem merge exclusivos; 0 patches ausentes; **0 arquivos** com versão que nunca existiu em `main` |
| Branches locais, stash e worktrees | `git for-each-ref`, `git stash show`, `git worktree list` | Todas contidas em `main`, exceto `local/cumulative-validation`, um merge de validação sem conteúdo próprio (0 blobs exclusivos). O stash é um rascunho do `FND-13` já integrado (`cache-read-only`, `BUILDKIT_IMAGE`, `build-push-action` presentes em `main`). Worktrees sem alterações |
| Todos os PRs (1 a 36) | API do GitHub, `git merge-base --is-ancestor` | Todo `head` e todo commit de merge de PR integrado contra `main` estão em `main`. PRs contra outras branches: 2 (`main` → fundação), 3, 18, 20, 24, 26 (sincronizações e um fix na branch antiga, conteúdo já em `main`), 30 e 35 (fechados sem merge), 36 (aberto, redundante) |
| Merges da `main` | `git merge-tree --write-tree` de cada merge comparado à árvore real | 28 merges; os 7 em que os dois lados alteraram arquivos são idênticos ao merge automático do Git. Nenhum conteúdo descartado |
| Resoluções manuais de conflito | Linhas adicionadas por cada lado procuradas no resultado | `aa1d514` (`feat/postgres-recovery`) e `be99133` (`feat/oidc-browser-session`): 0 linhas perdidas nos 4 arquivos resolvidos |
| Testes ao longo da história | `@Test` contados em cada commit da linha principal | Nunca diminuiu; 445 métodos anotados hoje (666 execuções com os parametrizados) |
| Migrations | Histórico de cada changeset | Nenhum changeset aplicado alterado; `memberships.sql` só cresceu (dois changesets acrescentados no segundo commit do PR 34) |
| PR 34 | API do GitHub, `git diff` | Integrado em `f4c0640` (pais `5b7d24a` e `6f4f9f4`); árvore do merge idêntica à do `head` do PR |
| CI e CodeQL de `f4c0640` | API do GitHub | `CI` [50903380851](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50903380851) e `CodeQL` [50903380805](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50903380805) `success`, tentativa 1, 7 checks |
| Gate completo em `main` | `./gradlew clean check --no-build-cache` | **666 testes, 0 falhas, 0 ignorados** (338 + 328), igual à referência |
| Smoke com Keycloak real | Imagem construída de `main`, `scripts/smoke-test.sh` | 34 de 34; Liquibase `Run: 0`, `Previously run: 8` |
| Varreduras | Gitleaks no histórico, Trivy como no CI, marcadores, `git diff --check`, nomenclatura, diagramas, links | Sem vazamento; 0 achados altos ou críticos; 0 marcadores; árvore limpa; nomenclatura limpa; diagramas atuais; 1.287 links, 0 quebrados |
| Branch padrão e proteção | `PATCH` do repositório, `GET` de rulesets e proteção | Escrita recusada pelo proxy (HTTP 403); nenhum ruleset; `main` sem proteção |

Causa raiz do "commit que não chega à `main`": não houve perda. A branch padrão do GitHub ainda é
`claude/quirky-gauss-50f6dz`, parada no PR 26. A página inicial, a contagem de commits e o destino
proposto por "Compare & pull request" seguem essa branch, então as entregas posteriores parecem
ausentes, e PRs abertos pela interface miram a branch errada. Correção definitiva: `EXT-06`. Regra
permanente: seção 2.1 de `.junie/guidelines_git.md`.

### Memberships e conclusão do lookup restrito (`ORG-06`, `ISO-03`)

Executado em 2026-12-21 no branch `feat/organization-memberships`, criado a partir de `main` em
`5b7d24a`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Estado de partida | API do GitHub, `git` | `main` em `5b7d24a`; `CI` [50798770566](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50798770566) e `CodeQL` [50798770616](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50798770616) `success`, tentativa 1; nenhum PR aberto; 30 fechado sem merge, 31, 32 e 33 integrados; branch padrão ainda `claude/quirky-gauss-50f6dz` (`EXT-06`) |
| Gate completo | `./gradlew clean check --no-build-cache` | **666 testes, 0 falhas, 0 ignorados**: 338 em `test` (327 de base + 11 de domínio) e 328 em `integrationTest` (299 de base + 29: 11 de persistência, 9 de RLS, 9 do lookup). Nenhum removido; 1 alterado (`TenantRootRowLevelSecurityIntegrationTest`: a prova de que nenhuma outra role alcança `tenants` passou a exigir exatamente a leitura declarada `(id, status)` do `nexus_lookup`, e a preparação da classe passou a esperar as migrations, defeito de ordem que só aparecia com a classe executada sozinha) |
| Mutações | Uma por vez, arquivo restaurado depois | 7 de 8 reprovadas: policy permissiva; `UPDATE` concedido; revogadas devolvidas pelo lookup; organizações suspensas filtradas; lookup lendo `name`; repositório sem guarda de transação; sem `FORCE`. Sobreviveu "toda chave duplicada vira já-existe": equivalente hoje, porque `memberships_pkey` é a única constraint única da tabela |
| Upgrade a partir do schema da `main` | Ambiente Compose com o volume da `main`, imagem do branch | Liquibase `Run: 3`, `Previously run: 5`; dados existentes preservados |
| Reexecução | Reinício da aplicação | `Run: 0`, `Previously run: 8` |
| Falha no meio | Banco descartável, os três changesets e `select 1/0` em uma transação | Erro; `memberships` ausente, nenhuma função de memberships, `tenants` intacta; banco descartado |
| Recuperação | `scripts/operations/recovery-lab.sh` com a imagem do branch | Código de saída 0 em 61 s; origem com 8 changesets, 2 identidades, 2 organizações e 3 memberships gravadas como `nexus_app`; catálogo idêntico (81 fatos) e dados idênticos (5 tabelas); isolamento de memberships e lookup de memberships aprovados no banco restaurado; 13 recusas pela causa esperada; aplicação pronta em 3 s com `Run: 0` |
| Smoke com Keycloak real | `scripts/smoke-test.sh`, aplicação recriada com a imagem do branch | 34 de 34 |
| Scripts | `shellcheck` | Sem avisos |
| Diagramas | `scripts/render-diagrams.sh` das visões 04, 17, 36, 37 e 38, `--check` | Renderizadas nos dois temas e inspecionadas; a 37 foi redesenhada duas vezes até ficar sem área vazia e sem setas sobre títulos |

### Estado do repositório depois dos PRs 31 e 32

Executado em 2026-12-21, sobre `main` em `a452e04`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| PRs 31 e 32 | API do GitHub | Integrados: 31 (`4eddd19`, 11:54 UTC) e 32 (`a452e04`, 12:03 UTC). O conflito do 32 surgiu com a entrada do 31 (índice de diagramas e impressões digitais das imagens) e foi resolvido antes do merge pelo commit `aa1d514` (merge da `main` na branch, sem rebase); a árvore resultante é idêntica à da validação cumulativa |
| CI e CodeQL de `a452e04` | API do GitHub | `CI` [50796368853](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50796368853) e `CodeQL` [50796368983](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50796368983) `success`, tentativa 1, 7 checks; "No new alerts" |
| PR 30 | `git merge-base --all`, `git merge-tree --merge-base`, `git cherry`, comparação de árvores e de cada arquivo | Dois ancestrais comuns; com base única, conflito no GitHub; nenhum conteúdo exclusivo; fechado sem merge às 12:09 UTC, branches mantidas |
| Integridade da `main` | `git grep` de marcadores, `git diff --check 69dbf07 a452e04`, presença dos arquivos, changelog, `DELIVERY_PLAN` | 0 marcadores; diff limpo; implementações de ORG-01, IAM-01, IAM-03, VAL-03 e SEC-06 presentes; changelog na ordem, nenhum changeset aplicado alterado; grafo de dependências inalterado desde o PR 28 |
| Gate completo na árvore da `main` | `./gradlew clean check --no-build-cache` | **626 testes, 0 falhas, 0 ignorados** (327 + 299). Uma primeira execução falhou em massa porque o daemon do Docker tinha caído na pausa da sessão (Testcontainers sem banco); reiniciado o Docker, tudo passou |
| Smoke com Keycloak real | `scripts/smoke-test.sh` | 34 de 34 |

### Backup e recuperação do PostgreSQL (`VAL-03`)

Executado em 2026-12-21 no branch `feat/postgres-recovery`, a partir de `main` em `69dbf07`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Exercício completo | `scripts/operations/recovery-lab.sh <imagem do branch> <diretório fora do repositório>` | Saída 0 em 42 s. Origem: 5 changesets aplicados pela aplicação; 2 identidades e 2 organizações sintéticas gravadas como `nexus_app`. Backup em 1 a 2 s (13,8 KB); destino provisionado em 1 a 2 s; restore em 2 s; verificação em 2 a 3 s; aplicação pronta em 3 a 4 s com `Run: 0`; readiness `200`, API anônima `401` |
| Recusas da restauração | Mesmo exercício | 10 de 10 pela causa registrada: arquivo inexistente, checksum divergente, índice ilegível, falha no meio (0 relações deixadas), destino igual à origem (identificador de sistema), destino não confirmado, senha errada, servidor inacessível, destino sem roles, segundo restore sobre banco não vazio |
| Controles negativos da verificação | Mesmo exercício | Sem `FORCE`: reprovado; `SELECT` em `identities` para `nexus_app`: reprovado; dado alterado: reprovado; desfeitas as mudanças de privilégio: aprovado |
| Ponto de recuperação | Organização gravada na origem depois do backup | Ausente no destino (origem 3, destino 2) |
| Defeitos encontrados e corrigidos | Primeiras execuções | Dump por schema perdia `ALTER DEFAULT PRIVILEGES ... REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC` (acusado pela verificação de catálogo); dump `0644`. Também ajustados na verificação, sem efeito de segurança: texto das constraints comparado sem parênteses e ACL comparada pelo efeito (`acldefault`) |
| Segredos | Log do exercício | Nenhuma senha, `PGPASSWORD=` ou valor hexadecimal de 48 caracteres no log; arquivos do backup com `0600`; script recusa diretório dentro do repositório |
| Shellcheck | `koalaman/shellcheck:stable -x` nos quatro scripts e na biblioteca | Sem avisos |

### Consolidação de identidade, pipeline e recuperação

Executado em 2026-12-21, sobre `main` em `1c0dc84`, no branch `fix/image-security-patch-freshness`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Estado dos PRs 20 a 25 | API do GitHub | Todos integrados: 20 (`6781f6f`, `main` → branch padrão), 21 (`af2f5ee`), 22 (`46cd657`), 23 (`b56dcbc`), 24 (`02bad93`, `main` → branch padrão), 25 (`1c0dc84`). Nenhum PR aberto. Branch padrão: `claude/quirky-gauss-50f6dz`; `main` sem proteção nem ruleset (`EXT-06`) |
| Pipeline de `main` em `1c0dc84` | API do GitHub | `CI` [50747186974](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50747186974) e `CodeQL` [50747187131](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50747187131) `success`, os seis checks verdes |
| Linha de base de testes | `./gradlew clean check --no-build-cache` | **507 testes, 0 falhas, 0 ignorados**: 254 em `test` (57 de arquitetura e cadeia de suprimentos, 35 de segurança HTTP e autenticação, 38 do contrato de erros, 124 demais) e 253 em `integrationTest` (61 de segurança HTTP e autenticação, 97 de isolamento e banco, 41 do contrato de erros, 54 demais). Categorias por classe, sem sobreposição. Smoke: 27 verificações, à parte |
| Origem do JAR da imagem no CI | `ci.yml` | `download-artifact` sem `run-id` só lê artefatos da própria execução; o nome `backend-jar` é único por execução. O JAR é o do mesmo commit e da mesma execução que passou nos testes |
| SBOM na imagem | `application.jar` copiado de um container da imagem | `META-INF/sbom/application.cdx.json` (CycloneDX 1.6, 97 componentes) e `Sbom-Location` no manifest |
| Patches do sistema operacional | Três builds com `OS_PATCH_DATE` (D, D e D+1) e um sem o argumento | D: passo executado; D de novo: `CACHED`; D+1: executado; sem argumento: "local build" |
| Build local a partir do código | `docker build` sem `build-context` | Sucesso; 95 artefatos na camada de dependências; empacotamento `--offline` |
| Keycloak parado no callback do login | Login real até o retorno do Keycloak, `docker compose stop keycloak`, callback | `503` `platform.dependency_unavailable` em 50 ms, `application/problem+json`, sem JWT no corpo; sessão depois: `401` |
| PostgreSQL parado no callback do login | Mesmo roteiro com `postgres` | `503` `platform.dependency_unavailable` em 11,2 s; uma linha de log `ERROR` por falha; sem JWT; sessão depois: `401`. O tempo é do pool de conexões (os probes do runbook levam 1 a 3 s); a causa exata não foi isolada |
| Cache em Pull Request | CI do PR 27 ([run 50749435803](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50749435803)) | `backend`: cache `gradle-dependencies` restaurado em 837 ms, nenhuma entrada gravada (somente leitura). Imagem: cache de camadas importado, `OS_PATCH_DATE=2026-12-21`, JAR do próprio run, smoke aprovado |

### Login pelo navegador (`IAM-02`)

Executado em 2026-12-21, no branch `feat/oidc-browser-session`, sobre `main` em `4c89230`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| API do Spring Security 7.1.4 | `javap` nos jars de `spring-security-oauth2-client` e `spring-security-config` | `ClientSettings.requireProofKey`, `OidcIdTokenDecoderFactory` (cliente HTTP sem limites), `csrf.spa()`, `RestClientAuthorizationCodeTokenResponseClient.setRestClient` |
| Dependência nova | `./gradlew :backend:dependencies --write-locks` | `spring-boot-starter-security-oauth2-client` 4.1.4; entram `spring-security-oauth2-client` 7.1.4, `oauth2-oidc-sdk` 11.38.2, `content-type`, `lang-tag` e `jcip-annotations` |
| Integração | `:backend:integrationTest` de `BrowserLoginIntegrationTest`, `CrossSiteRequestExposureIntegrationTest`, `HttpSecurityIntegrationTest` | 56 testes, 0 falhas. Na primeira execução 1 falha: defeito do teste (a URL de logout contém o endereço do provedor por definição), corrigido. Duas asserções condicionais sobre o cookie de CSRF foram tornadas obrigatórias |
| Unitários e arquitetura | `:backend:test` | 254 testes, 0 falhas (+19); `ProblemCatalogTest` exigiu os dois códigos novos no catálogo publicado |
| Gate completo | `./gradlew clean check --no-build-cache` | **506 testes, 0 falhas, 0 ignorados**: 254 unitários e de arquitetura (+19) e 252 de integração (+22) sobre os 465 de `main` |
| Scanners | Trivy na imagem e no repositório; Gitleaks nos arquivos alterados | Sem achado HIGH ou CRITICAL corrigível (inclusive `oauth2-oidc-sdk`, `spring-security-oauth2-client`, `content-type`, `lang-tag`); nenhum segredo |
| Imagem e ambiente | `docker build`; `docker compose up --force-recreate --wait` | 3 containers `healthy` |
| Jornada real | `scripts/smoke-test.sh` | **27 de 27**: login redireciona com PKCE; formulário do Keycloak; `ana.synthetic` autentica; callback cria a sessão; id de sessão muda; sessão devolve `identityId` sem token; logout sem CSRF `403`; com CSRF `204`; sessão encerrada `401` |
| Banco depois da jornada | `psql` no container | 1 identidade com o issuer público e subject UUID |
| Logout no provedor | `curl` no endereço publicado | Sem sessão SSO: `302` para o retorno registrado; retorno de outro domínio: `400` |
| Higiene de logs | `docker compose logs app` | 0 ocorrências de JWT, `client_secret` ou senha |
| Mutações | Cinco alterações deliberadas, uma por vez, sem build cache; arquivos restaurados e conferidos com `cmp` | Detectadas: PKCE desligado (7 testes falharam), CSRF desligado (5), sem troca do id de sessão (1), principal criado sem registrar a identidade (3). **Não detectada na primeira rodada:** destino depois do login lido de um parâmetro (`next`), redirecionamento aberto. Teste acrescentado (`theLandingAfterLoginIsFixedWhateverTheRequestNames`); repetida, a mutação foi detectada |

### Identidade global (`IAM-04`, parcial)

Executado em 2026-12-21, no branch `feat/global-identity-management`, a partir de `main`
(`2df0db6`). Detalhes em [identidade global](architecture/GLOBAL_IDENTITY.md).

| Verificação | Como | Resultado |
|---|---|---|
| Estado de `main` antes do trabalho | API do GitHub | PR 17 integrado em `2df0db6` (01:01:59 UTC); PR 18 (`main` → branch padrão da sessão), aberto e integrado pelo responsável às 01:02:21, explica as execuções `pull_request` no mesmo SHA. `CI` `push` e `pull_request`: `success`. `CodeQL` `push`: `failure` na tentativa 1 (HTTP 429 do Maven Central na compilação), `success` no único re-run; `CodeQL` `pull_request`: `success` |
| Baseline real de `main` | `./gradlew clean check --no-build-cache` sobre `origin/main` (`2df0db6`), em worktree separada | **414 testes, 0 falhas** (207 + 207): os 366 anteriores e os 48 do PR 17 |
| Premissas no PostgreSQL 17.12 | Container descartável provisionado pelo script do projeto | `ON CONFLICT (issuer, subject)` exige `SELECT` (`42501`); `ON CONFLICT DO NOTHING` funciona só com `INSERT`; o lookup vê o insert não confirmado da própria transação; uma função `STABLE` gravou por uma função volátil e alterou `app.tenant_id` com `set_config` (como superusuário) |
| Modelo da tabela global | `GlobalTableCatalogIntegrationTest` | `identities` conforme a declaração; 7 de 7 regras provadas por fixture quebrada |
| Privilégios e constraints como `nexus_app` | `GlobalIdentityTableIntegrationTest` (10 testes) | Insere e resolve só o par exato; `SELECT`, `UPDATE`, `DELETE`, `TRUNCATE` e `created_at` próprio recusados (`42501`); duplicata recusada (`23505`); UUID não v4, emissor sem URL, sujeito vazio, com espaço ou com 256 caracteres recusados (`23514`); colunas exatamente `id`, `issuer`, `subject`, `created_at` |
| Registro | `IdentityRegistrationIntegrationTest` (10 testes) | Primeiro acesso cria e os seguintes devolvem a mesma identidade; sujeitos diferentes, emissores diferentes e caixa diferente são identidades diferentes; emissor não configurado não registra nada; 16 primeiros acessos simultâneos: uma linha, um identificador, um único `firstAccess`; espera pelo insert em andamento de outra sessão (confirmada em `pg_stat_activity`): adota o vencedor no commit, cria no rollback; registro desfeito com a transação que o contém |
| Domínio e caso de uso | `ExternalIdentityTest` (22), `DefaultRegisterIdentityUseCaseTest` (4), `TrustedIdentityIssuerSettingsTest` (2) | Valores preservados exatamente; recusas sem tocar o banco; sujeito nunca impresso |
| `STABLE` não é garantia de leitura | `privilegesNotVolatilityKeepALookupFromWriting` | Superusuário grava por uma função `STABLE`; a runtime, pela mesma função de propriedade do `nexus_lookup`, recebe `42501` (`permission denied for function volatile_writer`) e nada é gravado |
| Mutações | Cinco alterações deliberadas, sem build cache e sem observação de arquivos | Todas detectadas: `SELECT` para a runtime; sem `UNIQUE (issuer, subject)`; `INSERT` sem `ON CONFLICT`; emissor não conferido; sujeito com `trim`. Arquivos restaurados byte a byte |
| Gate completo | `./gradlew clean check --no-build-cache` | **465 testes, 0 falhas, 0 erros, 0 ignorados** (235 + 230). Em relação aos 414 de `main`: 51 adicionados (28 unitários, 23 de integração), 0 removidos; alterados: `TenantIsolationCatalogIntegrationTest` (tabelas globais vindas da declaração), `RestrictedLookupCatalogIntegrationTest` (dois testes passam a usar a declaração da aplicação) |
| Volume existente | Ambiente Compose do PR 17, imagem reconstruída | `identity-global-identities-table` e `identity-lookup-identity-of-principal` aplicados sem passo manual; ACL e policies como declarado; 18 de 18 no smoke test |
| Volume novo | `docker compose down --volumes` e `up --wait` | 4 changesets; 18 de 18 no smoke test |
| Secrets | Gitleaks 8.30.1 sobre os 51 arquivos novos e alterados | `no leaks found` |
| Dependências e configuração | Trivy 0.77.0, `filesystem` e `image`, HIGH/CRITICAL, base local sem atualização | Saída 0 nos dois |

Limites: nenhuma rota chama o registro até o `IAM-02`; o endpoint de sessão atual não existe;
custo do registro sob carga não medido; nada executado no notebook de 4 GB.

### Lookup restrito de memberships (`ISO-03`, parcial)

Executado em 2026-12-21, no branch `feat/restricted-membership-lookup`, a partir de `main`
(`5d74ca8`). PostgreSQL 17.12 real (Testcontainers), provisionado pelo script do projeto,
migrations aplicadas pela aplicação como `nexus_migrator`. Detalhes, contrato e matriz de
privilégios em [lookup restrito](architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md).

| Verificação | Como | Resultado |
|---|---|---|
| Baseline real de `main` | `./gradlew clean check --no-build-cache` sobre `origin/main` (`5d74ca8`), em worktree separada | **366 testes, 0 falhas** (207 unitários + 159 de integração) |
| Modelo do banco migrado | `RestrictedLookupCatalogIntegrationTest`, schemas `lookup` e `public`, declaração `APPLICATION` (vazia) | 0 violações |
| A verificação enxerga o que promete | Fixture com um objeto quebrado por regra, ao lado de objetos conformes; regras de banco inteiro dentro de transação desfeita | 17 de 17 regras provadas; nenhum objeto conforme acusado; nada deixado para trás |
| Receita A2 pelo Liquibase 5.0.5 | Changelogs de fixture aplicados como `nexus_migrator`, histórico próprio | Transferência num changeset; falha no meio (`22012`) sem função, sem `CREATE` e sem histórico; `CREATE OR REPLACE` recusado (`42501`); substituição por `DROP` + receita com novo OID e modelo íntegro |
| Privilégios das três roles | `RestrictedLookupPrivilegesIntegrationTest` (27 testes) | Runtime executa só o contrato aprovado; não altera, substitui, apaga nem toma posse; `GRANT`/`REVOKE` dela não mudam nada (avisos `01007`/`01006`, ACL conferido); não assume `nexus_lookup` nem `nexus_migrator`; só `nexus_migrator` assume `nexus_lookup` (`set=true inherit=false admin=false`) e não a repassa; `nexus_lookup` não escreve, não cria e não lê coluna não declarada |
| Comportamento do lookup | `RestrictedMembershipLookupIntegrationTest` (14 testes), pool de uma conexão e o runner de `ISO-01` | Identidade em A, em B, nas duas, sem vínculo, revogada (também na consulta seguinte à revogação), organização suspensa; argumentos nulos, vazios, curingas, aspas, caixa e outro emissor; sem leitura direta das tabelas; A → B → A sem resíduo; commit, rollback e falha; 8 threads em pool de 3; tabelas temporárias plantadas ignoradas |
| Mutações | Seis alterações deliberadas, sem build cache e sem observação de arquivos | Todas detectadas (função sem filtro `ACTIVE`; ignorando o `issuer`; `CREATE` em `lookup` para `nexus_app`; `REVOKE CREATE` esquecido; `search_path` com `public`; `EXECUTE` para `PUBLIC`). Arquivos restaurados byte a byte |
| Plano de execução | 500 organizações, 20.001 identidades, 60.050 memberships, `ANALYZE`; plano genérico do corpo como `nexus_lookup` | `Index Scan` em `identities_issuer_subject_key`, `Bitmap Index Scan` em `memberships_identity_id_idx`, `Index Scan` em `tenants_pkey`; nenhum `Seq Scan` nas tabelas grandes, também com 50 organizações. Corpo 0,2 ms e 0,4 ms; chamada 2,5 ms. Laboratório |
| Gate completo | `./gradlew clean check --no-build-cache` | **414 testes, 0 falhas, 0 erros, 0 ignorados** (207 + 207). Em relação aos 366 de `main`: 48 adicionados, 0 removidos; 2 alterados (`TenantIsolationCatalogIntegrationTest`: fixtures de leitura declarada; `DatabaseFoundationIntegrationTest`: histórico lido só em `public` e novo changeset exigido) |
| Volume existente | Ambiente Compose criado antes de `ISO-03`, imagem reconstruída | Falha fechada na migration (`SQL Precondition failed. Expected '1' got '0'`); recuperada com `create schema ... authorization nexus_migrator` como superusuário; `healthy`; 18 de 18 no smoke test ([runbook](operations/runbooks/migration-failure.md)) |
| Volume novo | `docker compose down --volumes` e `up --wait` | 2 changesets `EXECUTED`; ACL `{nexus_migrator=UC,nexus_app=U}`; roles sem `SUPERUSER`/`BYPASSRLS`/`CREATEROLE`; 18 de 18 no smoke test |
| Secrets | Gitleaks 8.30.1 sobre os 29 arquivos novos e alterados | `no leaks found` |
| Dependências e configuração | Trivy 0.77.0, `filesystem` (vuln, misconfig) e `image`, HIGH/CRITICAL, `--ignore-unfixed`, base local sem atualização | Saída 0 nos dois; jars da imagem analisados |
| Chamadas externas | Primeiro uso do Liquibase pela fixture tentou `config.liquibase.com` (coleta de uso, recusada pela rede da sessão) | Corrigido: a fixture desliga a coleta, como a aplicação já fazia; nenhuma tentativa nas execuções seguintes |
| GitHub Actions no PR [17](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/17), commit `dd208d9`, evento `pull_request` | `CI` [50701552969](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50701552969) e `CodeQL` [50701552904](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50701552904) | Tentativa 1: job da imagem reprovado no build, com o Maven Central respondendo HTTP 429 (Too Many Requests) ao runner; o PR não altera build, lockfiles nem Dockerfile. Um único re-run do job: `success`, 18 de 18 no smoke test, changeset `tenant-isolation-restricted-lookup-schema` aplicado em 16 ms. Demais jobs `success` na primeira tentativa (build e testes 1 min 28 s; imagem 2 min 35 s no re-run). `CodeQL` `success`. Artefatos `backend-test-reports` e `backend-sbom-cyclonedx` publicados. PR `mergeable_state=clean`, sem comentários |

Limites: a função real não existe (dependências acima); o vínculo com o token validado e as
respostas `403`/`404` são do `ISO-06`; restauração de `pg_dump` não exercitada; tempos de uma
execução em laboratório; nada executado no notebook de 4 GB.

### Aceite do ADR-013, classificação das tabelas globais e revisão do `R-13`

Executado em 2026-12-21, no branch `docs/tenant-lookup-governance`, sobre `main` em `4c89230`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Restauração de `pg_dump` como superusuário | `pg_dump -Fc -n public -n lookup` do banco migrado do Compose (PostgreSQL 17.12); banco novo preparado como o provisionamento; `pg_restore --exit-on-error` sem as entradas `SCHEMA` | Código 0. Dono `nexus_lookup`, ACL `{nexus_lookup=X, nexus_app=X}`, `SECURITY DEFINER` e `search_path=pg_catalog, pg_temp` da função; ACL dos schemas; `ENABLE` e `FORCE`; duas policies; grants por coluna de `identities`: **idênticos à origem** |
| Restauração em banco vazio sem preparação | Mesmo dump | Falha em `CREATE SCHEMA public` (`already exists`) |
| Restauração como `nexus_migrator` | Mesmo dump, banco preparado | Falha em `ALTER FUNCTION ... OWNER TO nexus_lookup`: `permission denied for schema lookup`; a função fica criada com dono errado (banco descartado). Bancos de verificação removidos |
| Exclusão de schemas de fixture | `TenantIsolationCatalogIntegrationTest` com o conjunto exato registrado por `PostgresTestDatabase` | 4 de 4 testes (eram 3); o teste novo reporta `fixture_named_like_a_fixture.hidden` e `reporting.shadow` |
| Mutação: exclusão por padrão `fixture_%` devolvida | Arquivo alterado de propósito | 1 de 4 testes falhou, o novo. Arquivo restaurado e conferido por SHA-256 |
| Verificadores de catálogo | `:backend:integrationTest` de `TenantIsolationCatalog`, `GlobalTableCatalog` e `RestrictedLookupCatalog` | 10 testes, 0 falhas |

### Propriedade das funções de lookup (preparação de `ISO-03`)

Executado em 2026-12-20, no branch `docs/lookup-function-ownership-decision`. Nenhum código de
produção e nenhuma migration foram alterados: a entrega é a investigação e o ADR.

| Verificação | Comando | Resultado |
|---|---|---|
| Reprodução dos problemas e das alternativas | [`run-all.sh`](security/investigations/lookup-function-ownership/README.md), em PostgreSQL 17.12 descartável (imagem fixada em `compose.yaml`), provisionado pelo script do projeto | `RESULT: PASS`. 12 experimentos; **65 de 65** verificações de valor e **70 de 70** verificações de `SQLSTATE` conferem; as 47 linhas de erro nas saídas são todas anunciadas pelo script que as provoca |
| Falha do padrão documentado | experimento da transferência em `public` | `ALTER FUNCTION ... OWNER TO nexus_lookup` falha com `42501` (`permission denied for schema public`) |
| Sequestro por `pg_temp` | experimento do `search_path` | Com `pg_catalog, public` a função devolve a linha forjada de uma tabela temporária; com `pg_catalog, pg_temp` e nomes qualificados, devolve a linha real |
| Alternativa recomendada (A2) | experimentos do schema dedicado | Função criada, transferida e executada por `nexus_app`; `nexus_lookup` termina sem `CREATE` e sem `USAGE` no schema; o `GRANT` transitório não é visível a outra sessão antes do commit |
| Alternativas rejeitadas | experimentos A1, B, C, D e E | Cada uma reproduzida com o motivo da rejeição registrado no [ADR-013](adr/ADR-013-lookup-function-ownership.md) |
| Referências entre ADRs | script que confere sequência, títulos do índice e destino de cada link | ADR-000 a ADR-013 presentes; 14 títulos iguais ao índice; 237 links para ADRs, nenhum com número divergente do destino; nenhum número citado fora do intervalo |
| Nomenclatura, links e diagramas | `scripts/check-naming.sh`; verificador de links; `mermaid.parse` e `mermaid.render` sobre `docs/` | Sem rótulo cronológico; 845 links verificados, nenhum quebrado; 58 blocos Mermaid, 58 aprovados |
| Secrets | Gitleaks 8.30.1 em modo de diretório sobre `docs/`, `.junie/` e `infra/` | `no leaks found`. As senhas do PostgreSQL descartável são geradas a cada execução e não aparecem nas saídas versionadas |

Limite da prova: os experimentos usam tabelas mínimas criadas para o teste, porque `tenants`,
`identities` e `memberships` ainda não existem. A prova no schema real é critério de `ISO-03`.

### Cache de dependências do pipeline (`FND-13`)

Executado em 2026-12-21, no branch `ci/pipeline-dependency-cache`, sobre `main` em `4c89230`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Entradas das ações nos SHAs fixados | `action.yml` de `gradle/actions` `e8fca55`, `docker/setup-buildx-action` `f87e599` (v4.4.1) e `docker/build-push-action` `c3c9e26` (v7.4.0), lidos em `raw.githubusercontent.com`; SHAs de tag por `git ls-remote` | `cache-read-only` existe; o padrão grava só no branch padrão do repositório, que não é `main` (`EXT-06`). `cache-from`, `cache-to`, `load`, `provenance`, `sbom` e `driver-opts` existem |
| Imagem do BuildKit | `docker buildx imagetools inspect moby/buildkit:v0.35.2` | Índice `sha256:806a47f6…1f0c`; última release estável por `git ls-remote --tags` |
| Build frio da imagem | `docker build` (BuildKit local), log em sessão efêmera | 83 s; `resolveImageDependencies` baixou 85 artefatos; `bootJar --offline` aprovado (nenhum artefato faltou) |
| Build depois de mudar só código | Uma linha de comentário acrescentada a `NexusApplication.java` e revertida depois | 15 s; camada `resolveImageDependencies` `CACHED`; `bootJar --offline` em 13 s |
| Cache do GitHub Actions | — | **Não verificável antes do merge**: só um `push` em `main` grava os caches; o PR seguinte é a prova |
| `CI` em `main` depois do merge do PR 21 ([50744326069](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50744326069)), `af2f5ee` | API do GitHub e log do job | `backend` verde e gravando o cache do Gradle (`Cache mode: write`). **Job da imagem reprovado:** `resolveImageDependencies` recebeu `429 Too Many Requests` do `repo.maven.apache.org` (28 artefatos). Uma reexecução do job reprovado foi solicitada |
| Causa raiz | Leitura do desenho | No primeiro build de `main` não há cache de camadas; o build frio dentro do Docker baixa tudo de novo, embora o job `backend` tenha acabado de baixar o mesmo classpath. Como um build reprovado não exporta cache, o 429 podia se repetir indefinidamente |
| Correção | `docker build --build-context build=<dir com o JAR>` | O BuildKit substitui o estágio `build` inteiro: nenhum passo de Gradle, imagem em 5 s. Nenhuma linha `FROM` mudou, então a verificação de imagens fixadas continua igual |

### Runbooks operacionais (`OBS-05`)

Executado em 2026-12-20, no branch `docs/operational-runbooks`, contra o conjunto core do Compose
em sessão remota efêmera. Nenhum código de produção foi alterado. Cada falha foi injetada,
observada e recuperada; o detalhe, com saídas reais e tempos, está na seção "Validação em
runtime" de cada runbook. Os tempos são medições de uma execução, não metas.

| Runbook | Falhas injetadas | Resultado |
|---|---|---|
| [Subida do ambiente](operations/runbooks/environment-startup.md) | Subida a partir do zero (sem containers, volume e `.env`), sobre volume existente, sem `.env`, com a porta 8080 ocupada | `up --wait` concluído, roles criadas, changeset de base aplicado, smoke aprovado |
| [PostgreSQL inalcançável](operations/runbooks/postgresql-connection-failure.md) | Banco parado, travado, parado com reinício da aplicação, senha de `nexus_app` e de `nexus_migrator` divergentes | Readiness `503` com liveness `200`; recuperação sem reiniciar a aplicação nos casos de runtime |
| [Falha de migration](operations/runbooks/migration-failure.md) | Banco fora na subida, credencial da role de migration, checksum divergente, precondição reprovada, lock de changelog preso | Cada causa identificada pelo log e recuperada |
| [Keycloak indisponível](operations/runbooks/keycloak-unavailable.md) | Provedor parado, encerrado, travado e caminho de JWKS errado | Health permanece `200`; token com chave em cache aceito; `kid` desconhecido responde `503` `platform.dependency_unavailable` |
| [Readiness](operations/runbooks/readiness-failure.md) | As três causas de banco e o Keycloak fora | Componente localizado pelo log e pelo correlation id da probe |
| [Autenticação](operations/runbooks/authentication-diagnosis.md) | Sem token, esquema errado, token vazio, malformado, adulterado, de outra chave, de outro realm, com audiência ou emissor errados, expirado; provedor fora | Matriz de status, `code` e `WWW-Authenticate` observada |
| [Recuperação do ambiente](operations/runbooks/development-environment-recovery.md) | Quatro níveis, do reinício da aplicação a apagar o volume; `.env` recriado com o volume mantido | Regra do projeto confirmada: `.env` novo com volume antigo falha com `password authentication failed` |

| Verificação | Como | Resultado |
|---|---|---|
| Revisão por amostragem | Comandos de diagnóstico e de verificação do runbook de readiness executados contra o ambiente saudável | Saídas iguais às documentadas |
| Imagem usada na validação | Listagem do jar da imagem `sha256:d688e51b65ba` | Contém `JdbcTenantTransactionRunner`: é a aplicação com o contexto de tenant por transação |
| Estado final do ambiente | `docker compose ps --all`, probes e `scripts/smoke-test.sh` | Três containers `healthy`, `restartCount` 0, 18 verificações aprovadas |
| Segredos | Busca dos valores do `.env`, de JWT e de chaves nos runbooks | Nenhum encontrado |
| Nomenclatura | `scripts/check-naming.sh` | `naming gate: no numbered chronological label found.` |

Achados da validação, nenhum corrigido nesta entrega:

| Achado | Severidade | Destino |
|---|---|---|
| Token com `kid` desconhecido força uma busca de JWKS por requisição; com o provedor travado, cada uma leva 30 s | Alta (disponibilidade) | `SEC-06`, `R-14` |
| Credencial de runtime errada não é detectada na subida: `up --wait` verde, três containers `healthy`, readiness `503` | Média | `OBS-07` (d) |
| Um `401` não deixa linha de log no nível padrão: a busca pelo correlation id devolve zero linhas | Média | `OBS-07` (a) |
| Lock de changelog preso é invisível sem changeset pendente e, com um pendente, a aplicação espera sem erro nem reinício | Média | `OBS-07` (c) |
| O corpo da resposta do provedor de identidade é copiado para a mensagem de log do `503` | Baixa | `SEC-06` |
| O motivo da falha do Liquibase sai em `INFO`; o evento `ERROR` traz só o tipo da falha | Baixa | `OBS-07` (b) |
| Container em ciclo de reinício aparece como `running (health: starting)` | Baixa | `OBS-07` (e) |
| Depois de uma falha de bind de porta, o container fica sem rede e o `up` seguinte falha com `UnknownHostException: postgres` | Baixa (comportamento do Docker) | Documentado no runbook de recuperação: `--force-recreate` |
| Token aceito até 60 s depois de `exp` (tolerância padrão de relógio) | Informativa | Decidir em `IAM-06` |

### Busca de chaves do provedor de identidade (`SEC-06`)

Executado em 2026-12-20, no branch `fix/bounded-identity-provider-key-retrieval`.

| Verificação | Como | Resultado |
|---|---|---|
| Defeito reproduzido em teste, antes da correção | 3 classes de integração novas, executadas sobre o código de produção sem alteração | 4 testes, 4 falhas pelos motivos esperados: 10 `kid` desconhecidos → **10** buscas; provedor travado com chaves em cache → `HttpTimeoutException` aos 10 s; provedor travado na partida → `HttpTimeoutException` aos 10 s; corpo do provedor (`provider-error-body-7f3c9a`) presente na cadeia de exceções gravada no log |
| Defeito reproduzido em runtime, antes da correção | Imagem `d688e51b65ba`, Keycloak real pausado, JWT com `kid` aleatório | `503` em 30,05 s e 30,04 s |
| Os mesmos testes, depois da correção | `./gradlew :backend:integrationTest --tests '*IdentityProvider*'` | 8 testes (4 novos + 4 de `IdentityProviderOutageIntegrationTest`), 0 falhas; provedor travado na partida: 4 chamadores respondidos em 3,04 s com **1** busca |
| Regras da fonte de chaves | `BoundedKeySetSourceTest` (8), relógio explícito, sem espera | Intervalo mínimo, reaproveitamento das chaves, recarga por idade, tolerância até `maximum-staleness`, nenhuma espera para quem tem chaves, espera única para quem não tem |
| Fronteira do texto do provedor | `HttpKeySetFetcherTest` (6), servidor HTTP local | Status `500`, `404`, documento inválido e corpo acima do limite: mensagem sem o marcador e sem causa encadeada |
| Configuração inconsistente | `IdentityProviderKeySettingsTest` (4) | Tentativa maior que o intervalo, `time-to-live` acima de `maximum-staleness` e timeout zero recusados na partida |
| Emissor e audiência obrigatórios | `IdentityProviderKeyConfigurationTest` (3) | Audiência vazia e emissor em branco recusados na partida; o decoder é montado sem contatar o provedor |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`, 11 tasks; **336 testes, 0 falhas, 0 erros, 0 ignorados** (204 unitários e de arquitetura, 132 de integração). Em relação aos 311 anteriores: 25 adicionados, 0 removidos |
| Verificação por mutação | Regra do intervalo mínimo desativada de propósito | 4 de 8 testes de `BoundedKeySetSourceTest` falharam; arquivo restaurado byte a byte |
| Runtime, depois da correção | Imagem com as classes novas conferidas no jar; Keycloak real | 10 `kid` forjados com o Keycloak pausado: `401` entre 3,8 e 5,5 ms; após o intervalo, uma tentativa de 3,01 s e as seguintes em cerca de 3 ms; partida com Keycloak parado, travado ou com URL errada: `503`, primeira resposta em até 3,06 s e as demais em milissegundos, motivo sem texto do provedor; recuperação sem reinício 21 s após o Keycloak voltar. Imagem reconstruída do código final (`b5cdc76df0a1`): `scripts/smoke-test.sh` 18 de 18 e sonda de `kid` forjado com o mesmo resultado. Detalhe no [runbook](operations/runbooks/keycloak-unavailable.md#revalidação-com-os-limites-na-busca-de-chaves-sec-06) |

Decisões e limites:

- **O decoder do Spring Boot foi substituído**, não configurado: a fonte de chaves que ele monta
  tem o limite de taxa desligado no código e um cliente HTTP de 30 s, e nenhuma propriedade muda
  isso. Algoritmos, validadores de tempo, emissor e audiência continuam os mesmos, lidos das mesmas
  propriedades; emissor e audiência passaram a ser obrigatórios na partida.
- **Um `kid` desconhecido dentro do intervalo recebe `401`**, mesmo que a chave tenha acabado de
  ser publicada pelo provedor: o cliente com token novo espera no máximo 30 s. É o preço do limite.
- **Tolerância a queda limitada a 1 h.** Antes as chaves ficavam em memória sem prazo; agora são
  relidas a cada 5 min e, com o provedor fora, usadas até 1 h. Depois disso todo token recebe
  `503`: uma chave retirada pelo provedor não continua aceita indefinidamente.
- **Fora do escopo:** o custo de CPU de verificar assinaturas de tokens forjados (`SEC-02`) e o
  `401` sem linha de log no nível padrão (`OBS-07`).

### Aceite do `ACC-02` (revisão final)

Conferido em 2026-12-23 sobre a `main` em `48ee888`, antes de registrar o aceite.

| Critério | Evidência |
|---|---|
| Listagem administrativa e de colaboradores, DTOs independentes | `MemberHttpIntegrationTest`: campos de cada visão; a de colaboração só traz `identityId`, sem papel, status ou datas (mutação M13 reprovada) |
| Alteração de papel, revogação e histórico | `MemberAdministrationIntegrationTest`: linha gravada e evento tipado; removido em `status=REVOKED` com `revoked_at` carimbado pelo banco |
| Último OWNER e concorrência | 16 casos em conexões independentes, intercalação forçada pelo `pg_stat_activity`: dois OWNERs, duas operações que juntas eliminariam ambos; sempre 1 OWNER ativo; auditoria com exatamente o evento confirmado; recusa sem efeito parcial. Controle negativo sem lock: organização sem OWNER |
| Mudança concorrente do papel e revogação concorrente do ator | Família "um sobre o outro" do teste de concorrência: ator rebaixado no meio → `409 organization.membership_changed_concurrently`; ator removido → `404 tenant.not_found` |
| `lock_timeout` | Linha travada por outra conexão além de 5 s → `CannotAcquireLockException` (transitória, `503`) e nada gravado |
| Isolamento, elevação de privilégio, rollback de auditoria, paginação, erros, BFF e CSRF | Testes de integração e HTTP do `ACC-02`; 125 combinações ator × alvo × papel contra a matriz real |
| Disciplina única de lock | Busca no código: o único `UPDATE` de `memberships` em produção é chamado depois de `lockForAdministration`; o `INSERT` só no provisionamento (primeiro OWNER de organização nova) |
| Limite reconhecido | A ausência de deadlock é raciocinada, não testada (mutação do `ORDER BY` sobrevive); `40P01` não tem teste próprio ([administração de membros](architecture/MEMBER_ADMINISTRATION.md), seção 4) |
| Contagem | 1.411 testes no aceite (946 unitários, 465 de integração), 0 falhas, 0 ignorados; 12 de 13 mutações reprovadas; smoke 34/34 |

### Administração de membros (`ACC-02`)

Executado em 2026-12-23 na branch `feat/organization-membership-management`, a partir da `main` em
`5db4de7`.

| Verificação | Comando ou fonte | Resultado real |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | **1.411 testes, 0 falhas, 0 erros, 0 ignorados** (946 em `test`, 420 → 465 em `integrationTest`); 63 de arquitetura; SBOM com 144 componentes. Em relação aos 1.182 da `main`: 229 adicionados (184 unitários, 45 de integração), 0 removidos; 2 testes de isolamento reescritos para o novo privilégio |
| Concorrência | `MemberAdministrationIntegrationTest` | 16 casos (cada OWNER sobre si; um sobre o outro; remoção e rebaixamento combinados; 2 rodadas) em conexões independentes, segunda transação liberada só depois de aparecer esperando lock no `pg_stat_activity`: sempre 1 OWNER ativo, 1 evento de auditoria, recusa sem efeito parcial. Controle negativo sem lock: organização sem OWNER |
| Planos | `MemberAdministrationQueryPlanIntegrationTest` (20 × 500 membros, como `nexus_app` com contexto) | Página: `Index Scan using memberships_pkey`, 51 linhas lidas; próxima página com `identity_id >` na condição do índice; lock: `LockRows` sobre `Bitmap Index Scan on memberships_pkey`, 500 lidas, 2 travadas |
| Mutações | 13 alterações controladas | 12 reprovadas; sobrevive o lock sem `ORDER BY` (ausência de deadlock não é demonstrável de forma determinística) |
| Defeitos achados pelos testes e corrigidos antes do commit | Integração | Consulta de lock sem `tenant_id`; timeout de lock (`55P03`) respondido como `500`; `CHECK` dos papéis da auditoria aceitando par pela metade (lógica de três valores) |
| Migrations | Compose: imagem da `main` em banco vazio, depois a do branch, depois reinício | `Run: 15`; `Run: 4` sobre 15; `Run: 0` |
| Smoke e laboratórios | `scripts/smoke-test.sh`, `scripts/onboarding-demo.sh`, `scripts/member-administration-demo.sh` (Keycloak real) | 34 de 34; 24 de 24; 22 de 22 |
| Recuperação | `scripts/operations/recovery-lab.sh` com a imagem do branch | Saída 0; 19 changesets; catálogo idêntico (160 fatos, antes 155); 16 `PASS`, recusas esperadas |
| Trivy | Filesystem e imagem, como no CI | 0 achados altos ou críticos |
| Nomenclatura, links, diagramas | `scripts/check-naming.sh`, verificador de links, `render-diagrams.sh --check` | Limpos; 1.376 links; visões 17 e 40 renderizadas e inspecionadas |
| **Pendente** | Build da imagem pelo `Dockerfile` neste ambiente | Falhou duas vezes ao resolver dependências do Maven Central dentro do container de build (o host alcança o repositório). Runtime validado com imagem de laboratório: jar construído no host e os mesmos estágios de runtime do `Dockerfile`. A build oficial fica a cargo do job de imagem do CI |

### Documentação visual (`DOC-03`)

Executado em 2026-12-20, no branch `docs/visual-readme-and-architecture-diagrams`. Nenhum código
de produção foi alterado.

| Verificação | Como | Resultado |
|---|---|---|
| Renderização | `scripts/render-diagrams.sh` (mermaid-cli 12.2.0, mermaid 12.4.1, Chrome for Testing 158) | 13 visões, 52 imagens (SVG e PNG, claro e escuro) |
| Reprodutibilidade na mesma máquina | Duas renderizações completas, comparação de SHA-256 | 52 de 52 imagens idênticas |
| Defasagem entre fonte e imagem | `scripts/render-diagrams.sh --check` | `Diagrams are complete and up to date.` |
| Inspeção visual | As 13 visões abertas como PNG em pelo menos um tema; as visões 33 e 34 nos dois | Sem corte, sobreposição ou rótulo ilegível. As visões 33 e 34 foram refeitas até não haver seta sobre título e a largura ficar abaixo de 1.160 px |
| Correspondência com o código | Identificadores das fontes comparados com as classes de produção; pacotes citados comparados com os pacotes existentes | 22 nomes de classe citados, todos existentes; 6 referências de pacote, todas existentes. Os demais identificadores são nomes de produtos, tipos do framework ou a porta `PaymentGateway`, marcada como planejada |
| Estado das visões | Visões 01, 04, 05, 06, 29 e 31 atualizadas para o contrato de erros e o contexto de tenant; tabela "implementado × planejado" do índice revista | Nenhuma capacidade planejada aparece com borda de implementada |
| Higiene dos SVG | Busca por `<script`, `foreignObject`, `@font-face`, URL externa e caminho local | Nenhuma ocorrência; só os dois namespaces XML |
| Banner | `xmllint --noout`; cada variante aberta sobre o fundo do tema | XML válido; legível em `#ffffff` e `#0d1117` |
| Referências do README e dos documentos | Atributos `src`, `srcset`, `href` e âncoras conferidos por script; links Markdown pelo verificador de links | Nenhuma referência quebrada |
| Exibição no GitHub | README do branch publicado obtido pela API de README renderizado do repositório; o HTML aberto em Chromium, nos esquemas claro e escuro, com as imagens do checkout | 7 blocos `<picture>` e o bloco `<details>` preservados; todas as imagens locais carregam; a variante troca com o tema; 19 links internos da página, todos com âncora existente. A página do GitHub em navegador de leitor não foi vista |
| Legibilidade no README | Largura de cada imagem embutida comparada com a largura natural | Nenhuma abaixo de 81%: o texto dos nós fica com 12 px ou mais |
| Exemplo de resposta de erro do README | Requisição real ao ambiente local, com token inválido e correlation id informado | `401`, `auth.invalid_token`, mesmo identificador no cabeçalho e no corpo |
| Testes que leem a documentação | `./gradlew :backend:test`; depois, sem cache, `ProblemCatalogTest` (o catálogo de erros recebeu a imagem) e `InfrastructureImagePinningTest` | `BUILD SUCCESSFUL`; 19 testes nas duas classes, nenhuma falha |
| Segredos | Gitleaks em modo diretório sobre `docs/`, `scripts/` e `README.md` | `no leaks found` |
| Nomenclatura | `scripts/check-naming.sh` | `naming gate: no numbered chronological label found.` |

### Entradas declaradas das tarefas de teste (`FND-11`)

Achado da revisão final, severidade **média**: `ProblemCatalogTest` compara o código com
`docs/api/ERROR_CATALOG.md`, mas o documento não era entrada declarada de `:backend:test`. O Gradle
só reexecuta uma tarefa de teste quando uma entrada declarada muda, e o build cache
(`org.gradle.caching=true`) reaproveita o resultado pela mesma regra. Um catálogo divergente do
código passava no gate sem que o teste rodasse.

| Data | Escopo | O que foi executado | Resultado |
|---|---|---|---|
| 2026-12-20 | Reprodução do defeito | Remoção de uma linha do catálogo (`auth.invalid_token`) e `./gradlew :backend:test`, antes da correção | `:backend:test UP-TO-DATE`, `BUILD SUCCESSFUL`: o teste de contrato não rodou. Arquivo restaurado |
| 2026-12-20 | Mecanismo no CI | Leitura do log do job `Backend build and tests` das execuções de `pull_request` dos PRs 4 a 10 | Em todas, `Restored cache entry with key gradle-build-cache-…`: o build cache é restaurado no pipeline. Em todas, `11 actionable tasks: 11 executed` e nenhuma linha `FROM-CACHE`: **os testes foram executados em cada execução registrada**. O reaproveitamento indevido não chegou a ocorrer no CI; ocorreria no primeiro PR só de documentação depois de o cache ser gravado com o mesmo código |
| 2026-12-20 | Teste do guard escrito antes | `RepositoryFilesTest` com `RepositoryFiles` ainda sem a recusa | 3 testes, 1 falha (`anExistingFileThatTheTaskDoesNotDeclareIsRejected`: "Expecting code to raise a throwable"), como esperado |
| 2026-12-20 | Correção | `readsRepositoryFiles(...)` declara os arquivos como entrada da tarefa e os entrega ao teste; `RepositoryFiles` recusa caminho não declarado | `./gradlew :backend:test`: 183 testes, 0 falhas |
| 2026-12-20 | Mesma reprodução, depois da correção | Sem alteração → catálogo quebrado → catálogo restaurado | `UP-TO-DATE` → tarefa reexecutada, `ProblemCatalogTest > publishedCatalogMatchesTheCode() FAILED`, `BUILD FAILED` → `FROM-CACHE` (legítimo: entradas idênticas às da execução aprovada) |
| 2026-12-20 | Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`, 11 tasks executadas; **311 testes, 0 falhas, 0 erros, 0 ignorados** (183 unitários e de arquitetura, 128 de integração com PostgreSQL 17.12 real). Em relação aos 308 anteriores: 3 adicionados (`RepositoryFilesTest`), 0 removidos |
| 2026-12-20 | Gate do CI | `.github/workflows/ci.yml`: `./gradlew clean check --no-daemon --no-build-cache`, em `pull_request` ([execução 50660038783](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50660038783), commit `83f3b5d`) | Log do job: o comando com `--no-build-cache`, `BUILD SUCCESSFUL in 48s`, `11 actionable tasks: 11 executed`. Demais jobs na seção [Pipeline](#pipeline-no-github-actions) |

Decisões e limites:

- **Duas camadas, por motivos diferentes.** A declaração de entradas corrige o ciclo local, onde o
  cache continua ligado porque o ciclo rápido importa na máquina de 4 GB. O `--no-build-cache`
  no CI faz o gate executar os testes sobre o commit em revisão, sem depender de toda entrada
  estar declarada.
- **Custo aceito.** O job `backend` compila e testa do zero em toda execução (41 a 55 s de build
  nas execuções registradas, que já eram execuções completas). Quando a suíte crescer, a
  alternativa é filtrar por caminho alterado, não voltar a reaproveitar resultado de teste.
- **O que o guard não cobre.** Um teste que leia um arquivo do repositório direto com
  `java.nio.file`, sem passar por `RepositoryFiles`, não é detectado; a regra está em
  [`guidelines_testing.md`](../.junie/guidelines_testing.md), seção 13, e é conferida em revisão.
- **Substituição de mecanismo.** `integrationTest` declarava o diretório `infra/postgres/init`;
  passou a declarar o único arquivo que `PostgresTestDatabase` lê
  (`10-provision-roles.sh`), pelo mesmo mecanismo das demais entradas.

### Auditoria dos Pull Requests e de `main`

Executada em 2026-12-20 pela API do GitHub (`pulls`, `check-runs`, `actions/runs`, anotações),
sobre o estado real do repositório, depois de o responsável integrar os PRs 3 a 11.

| PR | Base ← origem | Head | Estado | Checks no head | O que aconteceu |
|---|---|---|---|---|---|
| [1](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/1) | `main` ← `feat/executable-backend-foundation` | `25c0e9b` | Integrado | 13 jobs `success`; **check `CodeQL`: `failure`** | Integrado com o check `CodeQL` vermelho: 3 alertas altos novos, "Disabled Spring CSRF protection" (`EXT-07`). É o único check reprovado em todos os PRs do repositório |
| [2](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/2) | `feat/executable-backend-foundation` ← `refactor/base-package-standardization` | `8aadce4` | Integrado | Todos `success` | Integrado no branch da fundação 27 s depois de o PR 1 entrar em `main`: o conteúdo não chegou a `main` por ele |
| [3](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/3) | `claude/quirky-gauss-50f6dz` ← `main` | `204d8a1` | Integrado | Todos `success` | Aberto e integrado pelo responsável: leva a fundação ao branch padrão atual |
| [4](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/4) a [11](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/11) | `main` ← um branch por entrega | `8aadce4` a `695d8bf` | Integrados, em ordem, com merge commit | Todos `success` no head de cada PR | Integrados em 2026-12-20 entre 21:15:21 e 21:17:59 UTC |

Achados:

| # | Severidade | Achado | Tipo | Tratamento |
|---|---|---|---|---|
| 1 | Alta | Check `CodeQL` reprovado no PR 1 (`HttpSecurityConfiguration`, três chamadas `csrf(...disable)`) | Alerta de segurança | Revisão específica das cadeias e decisão documentada (`EXT-07`) |
| 2 | Média | Sete dos oito commits de merge em `main` ficaram sem veredito: `CI` e `CodeQL` `cancelled` ([50680919137](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50680919137), [50680952591](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50680952591), [50680985914](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50680985914), [50681011852](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681011852), [50681063036](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681063036), [50681145816](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681145816), [50681172364](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681172364) e as execuções `CodeQL` correspondentes). Só `5683e33` foi verificado ([50681205440](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681205440), [50681205447](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681205447)) | Configuração de workflow (`concurrency` por branch com `cancel-in-progress: true`) | `FND-12` |
| 3 | Média | `main` não é o branch padrão nem está protegida; o PR 1 entrou com check vermelho | Regra de proteção ausente | `EXT-06`, configuração do responsável |
| 4 | Informativo | Status combinado legado (`/status`) responde `pending` com 0 contextos em todo commit | Nenhum: o repositório não usa status legados | Nenhum |

Leitura: o conteúdo de `main` é idêntico ao do topo da pilha (`695d8bf`, diff vazio) e passou em
`5683e33`. Os commits intermediários não têm execução própria, mas cada um corresponde ao head de
um PR verificado como `pull_request`. O vermelho que aparece no histórico de `main` vem dos
cancelamentos, não de falha de teste.

### Pipeline no GitHub Actions

| Data | Workflow | Commit | Gatilho | Resultado |
|---|---|---|---|---|
| 2026-12-20 | `CI` — [50590342931](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50590342931) | `b5664d8` | `workflow_dispatch` | `success`. Naming gate 3 s; Backend build and tests 1 min 39 s; Secret scan (Gitleaks) 7 s; Dependency and configuration scan (Trivy) 24 s; Container image, vulnerability scan and smoke test 2 min 34 s (inclui `docker compose build` sem proxy, scan da imagem, subida dos três containers e smoke test). Artefatos: `backend-test-reports`, `backend-sbom-cyclonedx` |
| 2026-12-20 | `CodeQL` — [50590345156](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50590345156) | `b5664d8` | `workflow_dispatch` | `success` (Analyze java-kotlin, 3 min 27 s) |
| 2026-12-20 | `CI` — [50592020054](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50592020054) | `25c0e9b` (`feat/executable-backend-foundation`) | `workflow_dispatch` | `success`. 5 jobs aprovados, 0 reprovados, 0 ignorados: Naming gate 4 s; Backend 24 s; Gitleaks 7 s; Trivy 23 s; imagem, scan e smoke 2 min 48 s |
| 2026-12-20 | `CodeQL` — [50592021807](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50592021807) | `25c0e9b` | `workflow_dispatch` | `success` (Analyze 1 min 34 s) |
| 2026-12-20 | `CI` — [50592105578](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50592105578) | `25c0e9b`, [PR 1](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/1) → `main` | `pull_request` | `success`. 5 jobs aprovados: Naming gate 8 s; Backend 35 s; Gitleaks 6 s; Trivy 17 s; imagem, scan e smoke 2 min 56 s. Artefatos: relatórios de teste e SBOM |
| 2026-12-20 | `CodeQL` — [50592105617](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50592105617) | `25c0e9b`, [PR 1](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/1) | `pull_request` | Workflow `success` (Analyze 1 min 33 s). **Check de resultado `CodeQL`: `failure`** — 3 alertas altos novos, "Disabled Spring CSRF protection" (`EXT-07`). O PR foi integrado pelo responsável com esse check vermelho |
| 2026-12-20 | `CI` — [50592468382](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50592468382) | `8aadce4`, [PR 2](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/2) → `feat/executable-backend-foundation` | `pull_request` | `success`. 5 jobs aprovados: Naming gate 6 s; Backend 56 s; Gitleaks 7 s; Trivy 22 s; imagem, scan e smoke 3 min 23 s |
| 2026-12-20 | `CodeQL` — [50592468398](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50592468398) | `8aadce4`, [PR 2](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/2) | `pull_request` | `success` (Analyze 1 min 40 s); check de resultado `CodeQL`: `success`, nenhum alerta novo no código alterado |
| 2026-12-20 | `CI` — [50597627784](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50597627784) | `204d8a1` (`main`, merge do PR 1) | `push` | `success`. 5 jobs aprovados: Naming gate 4 s; Backend 20 s; Gitleaks 5 s; Trivy 21 s; imagem, scan e smoke 2 min 56 s |
| 2026-12-20 | `CodeQL` — [50597627788](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50597627788) | `204d8a1` (`main`) | `push` | `success` (Analyze 1 min 54 s) |
| 2026-12-20 | `CI` — [50597652780](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50597652780) e `CodeQL` — [50597652865](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50597652865) | `204d8a1`, [PR 3](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/3) (`main` → `claude/quirky-gauss-50f6dz`, aberto pelo responsável) | `pull_request` | `success` nos dois |
| 2026-12-20 | `CI` — [50620971479](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50620971479) | `8aadce4`, [PR 4](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/4) → `main` | `pull_request` | `success`. 5 jobs aprovados: Naming gate 9 s; Backend 1 min 13 s; Gitleaks 9 s; Trivy 23 s; imagem, scan e smoke 3 min 1 s. Artefatos: `backend-test-reports` (43.561 bytes), `backend-sbom-cyclonedx` (65.189 bytes) |
| 2026-12-20 | `CodeQL` — [50620971509](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50620971509) | `8aadce4`, [PR 4](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/4) | `pull_request` | `success` (Analyze 2 min) |
| 2026-12-20 | `CI` — [50622033566](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50622033566) e `CodeQL` — [50622033589](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50622033589) | `5d91bc1` (`docs/engineering-governance-and-visual-architecture`), [PR 5](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/5) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 4 s; Backend 56 s; Gitleaks 7 s; Trivy 25 s; imagem, scan e smoke 2 min 34 s. Artefatos: `backend-test-reports` (43.464 bytes), `backend-sbom-cyclonedx` (65.185 bytes). `CodeQL`: Analyze 1 min 46 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` — [50624420936](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50624420936) e `CodeQL` — [50624420934](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50624420934) | `79603d2` (`feat/http-problem-details`), [PR 6](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/6) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 5 s; Backend 1 min 5 s; Gitleaks 5 s; Trivy 18 s; imagem, scan e smoke 2 min 37 s. Artefatos: `backend-test-reports` (120.017 bytes), `backend-sbom-cyclonedx` (65.186 bytes). `CodeQL`: Analyze 1 min 38 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` — [50654465877](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50654465877) e `CodeQL` — [50654465920](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50654465920) | `87310bf` (`feat/tenant-transaction-context`), [PR 7](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/7) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 5 s; Backend 1 min 10 s; Gitleaks 8 s; Trivy 22 s; imagem, scan e smoke 2 min 26 s. Artefatos: `backend-test-reports` (154.493 bytes), `backend-sbom-cyclonedx` (65.186 bytes). `CodeQL`: Analyze 2 min 20 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` — [50655627643](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50655627643) e `CodeQL` — [50655627765](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50655627765) | `2733171` (`docs/lookup-function-ownership-decision`), [PR 8](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/8) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 12 s; Backend 59 s; Gitleaks 8 s; Trivy 18 s; imagem, scan e smoke 2 min 59 s. Artefatos: `backend-test-reports` (154.371 bytes), `backend-sbom-cyclonedx` (65.189 bytes). `CodeQL`: Analyze 1 min 51 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` — [50658178422](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50658178422) e `CodeQL` — [50658178523](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50658178523) | `2bceca5` (`docs/operational-runbooks`), [PR 9](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/9) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 8 s; Backend 52 s; Gitleaks 12 s; Trivy 23 s; imagem, scan e smoke 2 min 47 s. Artefatos: `backend-test-reports` (154.367 bytes), `backend-sbom-cyclonedx` (65.187 bytes). `CodeQL`: Analyze 2 min 1 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` — [50658818687](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50658818687) e `CodeQL` — [50658818675](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50658818675) | `81dc725` (`docs/visual-readme-and-architecture-diagrams`), [PR 10](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/10) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 4 s; Backend 1 min 5 s; Gitleaks 6 s; Trivy 24 s; imagem, scan e smoke 2 min 57 s. Artefatos: `backend-test-reports` (154.549 bytes), `backend-sbom-cyclonedx` (65.186 bytes). `CodeQL`: Analyze 1 min 50 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` — [50660038783](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50660038783) e `CodeQL` — [50660038777](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50660038777) | `83f3b5d` (`fix/test-task-repository-inputs`), [PR 11](https://github.com/GuilhermeDoSantoss/nexus-saas/pull/11) → `main` | `pull_request` | `success` nos dois. `CI`: 5 jobs aprovados, 0 reprovados, 0 ignorados — Naming gate 4 s; Backend 1 min 5 s (primeira execução com `--no-build-cache`); Gitleaks 8 s; Trivy 23 s; imagem, scan e smoke 2 min 36 s. Artefatos: `backend-test-reports` (157.081 bytes), `backend-sbom-cyclonedx` (65.188 bytes). `CodeQL`: Analyze 2 min 12 s; check de resultado `CodeQL`: `success` |
| 2026-12-20 | `CI` e `CodeQL` em `main`, sete commits de merge (`1ab0673` a `439e1e8`) | `1ab0673`, `19c77fc`, `0fce623`, `169fa7b`, `37edb28`, `69edcb9`, `439e1e8` | `push` | **`cancelled`** em todos, pelo merge seguinte (`FND-12`) |
| 2026-12-20 | `CI` — [50681205440](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681205440) e `CodeQL` — [50681205447](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/50681205447) | `5683e33` (`main`, merge do PR 11) | `push` | `success`. 5 jobs aprovados, 0 reprovados, 0 ignorados: Naming gate 6 s; Backend 57 s; Gitleaks 12 s; Trivy 17 s; imagem, scan e smoke 3 min 10 s. Analyze 1 min 48 s |

Leitura dos resultados:

- **Nenhum job foi ignorado** em nenhuma execução; nenhum job reprovou. O único resultado
  vermelho é o check `CodeQL` do PR 1, que é publicado pelo code scanning e não é um job.
- **`workflow_dispatch` verde não prova proteção de PR.** O que as execuções de `pull_request`
  provam é que os gates disparam e passam em PR. Elas **não** provam que um gate vermelho
  bloqueia o merge: não há proteção de branch (`EXT-06`), e o PR 1 foi integrado com um check
  vermelho.
- **Ordem de integração.** O PR 2 foi integrado ao branch da fundação 27 segundos depois de o
  PR 1 entrar em `main`; por isso o pacote base não chegou a `main` e foi reaberto como PR 4.
- **PRs empilhados.** Os PRs 5 a 11 apontam para `main` e cada um contém os commits dos
  anteriores; a execução de cada PR verifica, portanto, o conjunto acumulado até aquele commit.
- **Check de resultado `CodeQL` verde não é "zero alertas".** Ele compara o PR com a base: `success`
  significa nenhum alerta novo em relação a `main`. Os 3 alertas do PR 1 continuam abertos em
  `main` (`EXT-07`) e a lista completa segue sem leitura pela API (HTTP 403).
- **Os testes foram executados em toda execução registrada.** Nos PRs 4 a 10 o log do job
  `Backend build and tests` mostra `11 actionable tasks: 11 executed`, sem `FROM-CACHE`, embora
  o build cache tenha sido restaurado em todas. Desde `FND-11` o job roda com `--no-build-cache`.
- **A execução do último commit de cada PR fica na descrição do PR.** Registrar aqui a execução
  de um commit exige outro commit; por isso a linha de cada PR cita o commit verificado, e a
  execução de um commit posterior só de documentação é informada no próprio PR.

### Não executado

| Escopo | Motivo | Onde será fechado |
|---|---|---|
| Prova de que um gate vermelho bloqueia o merge | `main` não tem proteção nem checks obrigatórios; os workflows rodam em PR, mas não barram | `EXT-06` ([passo a passo](operations/CI_CD_STRATEGY.md#6-configuração-do-repositório)) |
| Leitura dos alertas do CodeQL pela API | A API de code scanning continua respondendo HTTP 403 para a integração (reconferido em 2026-12-20). Os alertas foram lidos por outra via — anotações do check `CodeQL` e comentários de revisão do bot no PR 1: 3 alertas altos, todos "Disabled Spring CSRF protection". **Não é possível afirmar que não há outros alertas** no repositório | `EXT-07`; responsável pelo repositório (aba Security) |
| Qualquer comando no notebook de 4 GB | Ambiente não disponível nesta sessão | `FND-10` |
| Contagem dos testes executados no CI | O download do artefato `backend-test-reports` é recusado pela rede da sessão (o host de armazenamento de artefatos não está liberado). As contagens registradas (311) são da execução local do mesmo comando; no CI a evidência é o log do job (`11 actionable tasks: 11 executed`) e o artefato publicado | Conferência do artefato pelo responsável, ou liberação de rede |
| Reaproveitamento indevido de resultado de teste observado no CI | Só o mecanismo foi confirmado (build cache restaurado em toda execução); o defeito foi reproduzido localmente (`UP-TO-DATE`) | Encerrado por `FND-11` (o gate não usa mais o build cache) |
| Verificação dos diagramas no CI | `scripts/render-diagrams.sh --check` instala o mermaid-cli pelo npm sem lockfile e precisa de um navegador; colocar isso no pipeline é uma decisão de cadeia de suprimentos ainda não tomada. Hoje a verificação é local | `DOC-03` |
| Renderização dos diagramas em outra máquina ou sistema operacional | Só a sessão remota (Linux) foi usada; fontes diferentes podem deslocar rótulos | `DOC-03`, junto com `FND-10` |
| Capturas de tela das telas de produto | Existem setenta e três imagens. Doze telas, uma animação e dois painéis do Grafana com a massa de demonstração (`demo-`, do `GOV-48`), e cinquenta e oito capturas dos estados: landing (cinco), entrada pelo Keycloak (duas, do refinamento visual), primeiras telas de produto (nove, do `WEB-04`: criação de organização, organização criada, seletor, lista de organizações, lista com a suspensa, organização suspensa, convite, convite aceito e a página da organização no telefone), membros e convites (cinco, do `WEB-06`: a página de quem administra, a criação de convite, a troca de papel, a visão do gestor e a página no telefone), projetos (oito, da primeira parte do `WEB-07`), tarefas (seis, da segunda), dashboard (duas, do `WEB-05`), Design System (duas) e componentes de dados (três), plano e consumo (duas, do `WEB-08`), auditoria e configurações (três, do `WEB-10`), páginas de erro (três, também do `WEB-10`), histórico do projeto (duas, do `PRJ-06`), contratação (cinco) e o PRO em vigor com os pagamentos (uma, do `WEB-09`). Nenhuma mostra o sandbox do PagBank. As telas dentro da landing vêm da própria interface, com dados de exemplo (`npm run images:landing`); os dashboards são conferidos por laboratório, e dois deles têm captura | `PAY-11` |
| `docker compose up --build` durante a validação dos runbooks | O build pelo Compose na sessão remota exige argumentos de proxy que o `compose.yaml` não carrega; toda subida usou `--no-build` sobre imagem construída antes. O build pelo Compose roda no CI | Job `Container image, vulnerability scan and smoke test` |
| Mensagem do HikariCP numa saturação real do pool, recusa por `readinessState`, recuperação de um erro de SQL em changeset novo | O laboratório de alertas mede a saturação, não a mensagem; os demais exigem uma janela curta de inicialização ou publicar uma correção | Seção "Não validado em runtime" de cada [runbook](operations/runbooks/README.md) |
| Execução em arm64 | Só `linux/amd64` disponível | A definir |
| Chamadas ao sandbox do PagBank | Sem credencial e sem autorização | `PAY-00`, `PAY-11` |
| E2E de navegador das jornadas de produto | A fundação, os componentes, a landing, o onboarding, a tela de membros e convites, as telas de projetos e tarefas, o dashboard, as páginas do plano, da auditoria e das configurações, a contratação e as páginas de erro são exercitados (1.687 testes sobre o build, 57 contra o ambiente real). As 24 jornadas positivas e as 16 negativas dependem das demais telas | `WEB-12`, `VAL-01` |
| Tela de membros com leitor de tela e em `forced-colors` | A lista fora da região que anuncia o conteúdo e a borda que marca a vista escolhida do filtro foram conferidas pela árvore de acessibilidade e pelo contraste medido no Chromium, não com tecnologia assistiva | `WEB-11` |
| Convite vencido contra a aplicação real | Exigiria esperar os 7 dias de validade; a situação é coberta com resposta simulada e nos testes do backend | `WEB-12` |
| Diálogos da tela de membros na varredura de larguras | A varredura mede a página; os diálogos foram lidos nas capturas de desktop e são exercitados no projeto de telefone, sem medição de rolagem | `WEB-11` |
| Jornadas contra o ambiente real, em celular | O projeto que usa o Keycloak real roda em desktop (1440×900); o telefone é coberto sobre o build, com respostas simuladas | `WEB-12` |
| Firefox e WebKit | Só o Chromium é exercitado | `WEB-12` |
| Landing em modo de alto contraste do sistema (`forced-colors`), no Safari e com leitor de tela | Nenhum teste cobre; o axe e a medição de contraste verificam só o que é automatizável no Chromium | `WEB-11` |
| Recarga da página restaurada do histórico, observada em navegador | Com o cache de voltar e avançar habilitado, o Chromium dos testes não restaurou a página de início: voltar depois de sair carregou a página de novo, a sessão respondeu `401` e o navegador foi para a entrada. O caminho da restauração tem teste de módulo, mas não foi exercitado em navegador | `WEB-12`, com Firefox e WebKit |
| Disparo real dos alertas depois da mudança das regras no `WEB-01` | O laboratório leva cerca de 40 minutos com a aplicação indisponível; a mudança foi provada por cenário sintético (`promtool`) e por teste de guarda | Próxima repetição dos laboratórios, no encerramento do P0 |
| Checks do frontend no gate pré-push | O hook não exige Node.js na máquina de quem faz push; os checks rodam no pipeline | `EXT-08` torna os checks obrigatórios |

### Fundação da interface web (`WEB-01`)

Branch `feat/web-frontend-foundation`, criada da `main` em `6e83981` (merge do PR 96). Como a
interface é construída e servida: [interface web](architecture/WEB_FRONTEND.md).

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | 148 testes em 9 arquivos, 0 falhas |
| Build de produção | `npm run build` | `dist/` com `index.html`, `home.html` e `assets/`; a página do guia de estilo não entra no build |
| Dependências da interface | `npm audit --audit-level=high`; Trivy sobre o repositório | 0 achados; Trivy com 0 HIGH ou CRITICAL |
| Mesmos passos do job do pipeline | Imagens `node:22.23.5-bookworm-slim` e `mcr.microsoft.com/playwright:v1.63.0-noble`, por digest | Lint, 148 testes, build e auditoria aprovados; navegador: 88 aprovados, 26 ignorados, 0 falhas, com as páginas do produto abertas a partir do `dist/` (`vite preview`) e a referência do Design System no servidor de desenvolvimento. Os ignorados são os de navegação por teclado e a varredura de larguras, que rodam só no projeto de desktop. O passo recusa rodar com outro Node.js: sem o binário montado, a imagem do Playwright traz a versão 24.20.0 e o passo termina com saída 1 |
| Larguras | `responsive.spec.js` (dentro dos 88) | 1440, 1366, 1024, 768, 390 e 360 px sem rolagem horizontal nem elemento cortado |
| Acessibilidade | axe (`@axe-core/playwright`) nas três páginas; contraste dos tokens em teste de módulo | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente |
| Navegador contra o ambiente real | `docker compose up --detach --no-build --wait` e `npm run e2e:runtime` | 4 aprovados: entrada, login no Keycloak, página de início, logout |
| Entrega pela aplicação | `StaticPageDeliveryIntegrationTest` | 52 testes: conteúdo, `ETag` e `304`, cache, CSP, métodos, travessia de caminho, cadeia de segurança, sessão não renovada |
| Gate completo | `./gradlew clean check --no-build-cache` | **2.835 testes** (1.478 unitários e de arquitetura, 1.357 de integração), 0 falhas, 0 ignorados. Reexecutado depois das correções da revisão independente |
| Evolução sobre a baseline de 2.752 | Relatórios JUnit | **+83, nenhum removido.** Unitários: +31 (`WebFrontendSettingsTest` 10, `StaticPageHandlerTest` 12, `WebFrontendConfigurationTest` 5, `PageContentSecurityPolicyTest` 3, 1 em `ObservabilityConfigurationFilesTest`). Integração: +52 (`StaticPageDeliveryIntegrationTest`). Cinco classes existentes foram ajustadas sem mudar a contagem: `/` deixou de ser rota negada e o login passou a terminar em `/home` |
| Mutações | Oito no código de entrega das páginas; filtro retirado de uma regra de alerta; página retirada do filtro. Depois da revisão independente, mais seis: guarda de origem do cliente HTTP desfeita, corpo ilegível repassado sem tratamento, aviso de erro com fechamento automático, condição da recarga invertida, defeito original do diálogo reintroduzido e padrão antigo das referências do build | Todas detectadas por ao menos um teste; arquivos restaurados e conferidos por checksum. Duas mutações do diálogo sobreviveram por serem equivalentes (o ouvinte de fechamento mascara a mudança); a que reproduz o defeito real foi detectada |
| Imagem | Build com o `dist/` do job (`--build-context web=`) e estágio `web` do `Dockerfile` a partir do código | Os dois com saída 0; a imagem leva só `index.html`, `home.html` e `assets/` |
| Smoke test | `scripts/smoke-test.sh` | Tudo aprovado, com as 8 verificações novas da interface |
| Scanners | Trivy no repositório e na imagem | 0 HIGH ou CRITICAL com correção |
| Regras de alerta | `AlertRulesIntegrationTest` (`promtool test rules`) | 19 cenários; a regra sem o filtro das páginas reprova o cenário novo |

**Achados do Code Review, corrigidos na entrega:**

| Severidade | Achado | Correção |
|---|---|---|
| Alta | As páginas respondem `200` sem tocar o banco e entravam no total de `NexusServerErrors` e `NexusReadLatencyHigh`: o tráfego da interface diluiria a taxa de erro e a latência até uma queda do banco deixar de alertar | As duas regras e os dois painéis deixam as páginas fora do total; dois cenários sintéticos; teste que falha se o catálogo de páginas e o filtro divergirem |
| Média | O `Dockerfile` listava as páginas pelo nome. O pipeline não notaria uma página nova faltando, porque substitui esse estágio pelo build do job; só o `docker compose up --build` local quebraria | Cópia por padrão (`frontend/*.html`); o `vite.config.js` decide o que é construído |
| Média | Um teste do contrato de erros ainda usava `/` como exemplo de rota negada; o gate reprovou | O exemplo passou a ser um caminho que nenhuma cadeia reivindica |
| Baixa | Comentários citavam um nome de classe e um caminho de documento que não existem mais | Corrigidos para `StaticPage` e `docs/architecture/WEB_FRONTEND.md` |

**Achados da revisão independente, feita sobre o disco antes do primeiro commit** (nenhum
bloqueador, crítico ou alto; três médios e seis baixos, todos tratados):

| Severidade | Achado | Correção |
|---|---|---|
| Média | O diálogo de confirmação registrava "sim" no clique. Durante a animação de abertura o Bootstrap ignora o pedido de fechar: o diálogo continuava aberto e um `Esc` posterior, que significa "não", devolvia "sim" | A resposta só é registrada quando o clique de fato fecha o diálogo; teste de módulo que reproduz a situação |
| Média | Depois de sair, o botão "voltar" do navegador podia mostrar a página de início restaurada do histórico, com os dados da sessão encerrada | A página se recarrega quando é restaurada do histórico (`page-restore.js`), e a recarga confere a sessão; teste de módulo. **Não observado em navegador** (ver limitações) |
| Média | A documentação dizia que os testes de navegador rodavam sobre o build, e eles abriam o servidor de desenvolvimento: um defeito que só existisse no pacote passaria | As páginas do produto passaram a ser testadas a partir do `dist/`; `npm run e2e` constrói antes; só a referência do Design System fica no servidor de desenvolvimento |
| Baixa | A guarda de mesma origem do cliente HTTP aceitava `/\host` e caminhos com tabulação ou quebra de linha, que o navegador resolve para outra origem. Nenhuma chamada atual passa caminho vindo de fora | A guarda resolve o endereço e compara a origem; três casos de teste |
| Baixa | A conferência do build na subida pulava referências com query string, e o teste que dizia cobrir isso não tinha como falhar | Padrão corrigido; teste novo que apaga o arquivo referenciado e exige a recusa de subir |
| Baixa | Uma resposta `2xx` com corpo que não é JSON chegava às telas como erro de sintaxe, sem código nem identificador de correlação | Vira o erro padrão do cliente (`client.unexpected_response`), com o status real e o identificador |
| Baixa | Seis comentários contradiziam o código (classe e arquivo citados, "não pode ser enviado duas vezes", comportamento do login no servidor de desenvolvimento) | Corrigidos; a saída ganhou uma guarda única para os dois botões, o que tornou a frase verdadeira |
| Baixa | Uma exportação sem uso e dois testes fracos (um só repetia constantes; o da duração dos avisos não a verificava) | Exportação e teste removidos; a duração dos avisos passou a ser verificada com relógio simulado |
| Baixa | O passo de navegador do pipeline imprimia a versão do Node.js sem conferir | O passo falha se a versão em uso não for a de `.nvmrc`; conferido nos dois sentidos |

**Limitações desta entrega:** só duas páginas; a sessão não traz nome de exibição; falha no retorno
do login e endereço desconhecido respondem JSON, sem página própria; a tela de login é a do
Keycloak, sem a identidade visual; tema escuro não existe; a direção das dependências entre
`features` e `shared` é conferida em revisão, não pelo lint; a recarga da página restaurada do
histórico tem teste de módulo, mas não foi observada em navegador (no Chromium dos testes a página
não é restaurada desse cache); a revisão independente não cobriu o CSS nem a documentação. O que não foi executado está na tabela
"Não executado".

### README e demonstração (`GOV-48`)

Branch `docs/readme-product-showcase`. Seção 14 da autorização de 2026-12-30.

**O que muda para quem chega ao repositório:** o produto aparece primeiro, com telas reais e dados que fazem sentido juntos. Os
números, as decisões e as limitações continuam a um clique.

| Pedido | Como ficou |
|---|---|
| Massa reproduzível | `scripts/demo-data.sh` cria três empresas fictícias com pessoas nos cinco papéis, convites, projetos, tarefas nas cinco situações e um PRO pago no provedor simulado. Tudo passa pela API, com as mesmas permissões e limites de quem usa o produto, e por isso a auditoria também é real |
| Telas | `npm run images:demo` entra pelo Keycloak com cada pessoa e refaz as doze capturas. A animação percorre onze telas, da landing page à auditoria |
| README | Visão do produto, demonstração, funcionalidades, arquitetura, isolamento, segurança, pagamentos, observabilidade, testes e execução local, em metade do tamanho anterior. Cada seção aponta para o documento que aprofunda |
| Galeria | [O Nexus em telas](product/VISUAL_TOUR.md), por jornada. Os diagramas explicados estão no [guia visual da arquitetura](architecture/VISUAL_GUIDE.md) |
| Honestidade | Toda imagem da demonstração diz "Ambiente de demonstração com dados sintéticos". O PagBank aparece como integração ainda não provada, e a situação de cada item fica em [capacidades e situação](product/CAPABILITIES.md) |
| Privacidade | O teste que procura documento de pessoa, cartão e código de pagamento no que é publicado passou a ler os quatro arquivos novos |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.889 testes (2.725 de unidade e 2.164 de integração), nenhuma falha e nenhum pulado |
| Módulos da interface | `npm run lint` e `npm test` | Lint limpo; 2.358 aprovados em 91 arquivos |
| Navegador sobre o build, computador e celular | `npm run e2e` | 1.687 aprovados e nenhuma falha; 313 pulados em um dos dois projetos, de propósito |
| Massa em volume vazio | `scripts/demo-data.sh` | Concluída sem erro: três organizações, 14 projetos e 26 tarefas, com o PRO confirmado pelo provedor simulado |
| Painéis com dados | `scripts/observability-demo.sh` | 36 de 36 verificações, com os dois percentis do pool enfim com valor |
| README e galeria como o GitHub os mostra | Folha de estilo do GitHub, claro, escuro e 390 px, fora do repositório | Nenhuma imagem ou endereço quebrado; lidos por inteiro nos dois temas. A conferência no próprio GitHub é feita no PR |

**Defeitos achados no caminho, e corrigidos:**

| Severidade | Defeito | Correção |
|---|---|---|
| Média | Dois painéis do pool de conexões, "Tempo para obter conexão (p95)" e "Tempo de uso da conexão (p95)", nunca tiveram valor desde o `OBS-04`. A aplicação publicava esses tempos sem faixas, e sem elas não há percentil. O laboratório e o teste só conferiam as métricas com o nome do produto | As faixas estão declaradas. Um teste e uma verificação do laboratório reprovam qualquer percentil sem faixas; os dois foram vistos falhando com a configuração anterior |
| Baixa | O número "Tempo no ar" ficava vermelho depois de 80 segundos, e 50% de erros ficariam verdes: sem faixas de cor declaradas, o Grafana usa as dele, iguais para qualquer unidade | Cada número diz onde muda de cor. Erros e latência ficam vermelhos no mesmo valor em que o alerta dispara, conferido por teste |
| Baixa | A primeira forma da verificação dos percentis nunca reprovaria: o PromQL ignora o nome da série ao comparar | Comparação explícita pelo nome. Achado ao rodá-la contra o defeito antes de confiar nela |
| Baixa | Nas capturas, os campos de data da auditoria apareciam em inglês, porque o Chromium reduzido ignora o idioma | As capturas usam o Chromium completo em português |

**Limitações:** as imagens mostram o provedor simulado; nenhuma mostra o sandbox do PagBank. A massa roda uma vez por volume, e o
script foi executado só no Linux. As capturas não se refazem sozinhas: mudar uma tela exige rodar `npm run images:demo` de novo.

### Refinamento visual da interface (`GOV-47`)

Branch `feat/visual-identity-refinement`. Seção 13 da autorização de 2026-12-30. **Integrada em 2027-01-02** pelo responsável
(PR 128, merge `5169268`).

**O que muda para quem usa:** o produto tem cara própria, da entrada à contratação. Nenhuma regra, rota ou texto de negócio muda; o
backend não foi tocado.

| Pedido | Como ficou |
|---|---|
| Identidade, logotipo e favicon | A ideia é a do nome: um nexo liga as partes. A marca é um N com um ponto aceso; a malha de pontos ligados volta nas faixas escuras, no lugar da navegação e nos estados vazios. O banner do repositório usa a mesma marca |
| Cores e gradientes | Cada cor forte tem um papel: azul profundo na moldura, azul elétrico na ação, violeta só no PRO, ciano no que está aceso, verde no que deu certo. São três gradientes, todos medidos para o texto em cima continuar legível |
| Tipografia | Sora em títulos, marca e números grandes; Inter no texto. As duas saem da própria aplicação |
| Landing page | Composição nova, com telas do próprio produto no lugar das ilustrações. `npm run images:landing` refaz as imagens, para não envelhecerem caladas |
| Navegação | Coluna lateral no computador; fileira que rola no tablet e no telefone. No telefone, a marca vira só o símbolo, e o nome da organização cabe |
| Telas internas | Dashboard, projetos em cartões, quadro de tarefas, membros, convites, auditoria, configurações, plano, contratação e histórico revistos um a um, com ícones e estados vazios no mesmo desenho |
| Animações | Respondem a algo que aconteceu: a chegada da página, a tarefa que mudou de lugar, o código copiado, o pagamento confirmado. Nenhuma biblioteca entrou, e quem pediu menos movimento ao sistema não recebe nenhuma ([interface web](architecture/WEB_FRONTEND.md), seção 3.12) |
| Entrada | A tela de login do Keycloak usa a mesma marca, as mesmas cores e fontes, em português, sem copiar nenhum modelo de página dele (seção 3.13) |
| Responsividade | Conferida no navegador em 1920, 1440, 1366, 1024, 768, 390, 360 e 320 px |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.881 testes (2.718 de unidade e 2.163 de integração), nenhuma falha e nenhum pulado |
| Módulos da interface | `npm run lint` e `npm test` | Lint sem avisos; 2.358 aprovados em 91 arquivos |
| Navegador sobre o build, computador e celular | `npm run e2e` | 1.687 aprovados e nenhuma falha; 313 pulados em um dos dois projetos, de propósito |
| Imagem em volume vazio, com o Keycloak real | `scripts/smoke-test.sh` e `npm run e2e:runtime` | Smoke test com 67 de 67 verificações; 57 de 57 jornadas de navegador |
| Contraste | `design-tokens.test.js` e o verificador de acessibilidade em cada página | Texto com 4,5:1 ou mais, bordas de controle com 3:1 ou mais, também sobre os gradientes. As quatro cores da barra de andamento se distinguem em visão comum e nas três formas de daltonismo |
| Inspeção visual | Leitura de cada tela capturada do ambiente real, e dos estados em todas as larguras acima | 58 capturas, todas refeitas no mesmo commit ([origem](assets/screenshots/README.md)) |

**O que a revisão e a inspeção acharam, e foi corrigido:**

| Severidade | Defeito | Correção |
|---|---|---|
| Média | No telefone, o seletor mostrava uma ou duas letras do nome da organização, porque o nome do produto ocupava o lugar | Só o símbolo da marca divide a linha com o seletor. Um teste de navegador confere em 320 px |
| Média | Nas telas novas, páginas curtas deixavam uma faixa escura abaixo do conteúdo, e um título escuro caiu sobre fundo escuro | O conteúdo ocupa a altura da tela, e os títulos dentro de uma faixa escura usam a cor dela |
| Média | A primeira execução do CI no PR 128 reprovou: o teste que compara o tema de login com a interface lê `infra/keycloak/` e `compose.yaml`, que o contêiner do job não recebia. Em um clone os dois existem, e por isso o teste passava fora do CI | O job monta os dois só para leitura. A falha foi reproduzida com as montagens antigas, e o passo inteiro passou com as novas, sem mudar o teste |
| Baixa | Duas tarefas movidas uma logo depois da outra: só a segunda recebia o destaque | A página guarda todas as que estão chegando. O teste falha com o código anterior |
| Baixa | A entrada animada de cada página durava tempo demais e atrasava o primeiro clique | Um terço de segundo ao todo |
| Baixa | No convite, o ícone ficava espremido em telas de 360 px ou menos | O ícone não encolhe |
| Baixa | A página de uma organização suspensa era um aviso largo em uma tela vazia, diferente das outras telas de estado | Mesmo desenho das demais, com as cores de atenção e o anúncio para leitor de tela preservado |
| Baixa | O smoke test lia as várias imagens de um `srcset` como um endereço só | Cada endereço é conferido. A verificação ficou maior, não menor |

**Limitações:** não há tema escuro; só o Chromium é exercitado, e leitor de tela e alto contraste do sistema continuam no `WEB-11`.
O provedor de identidade de outro ambiente precisa receber o tema junto com a implantação. A tela de saída do Keycloak tem um
`tabindex` que vem do modelo dele.

### Comentários em português (`GOV-42`)

Branch `docs/technical-comments-in-portuguese`. Seção 15 da autorização de 2026-12-30. **Integrada em 2027-01-02** pelo
responsável (PR 127, merge `ca45aeb`).

**O que muda:** quem abre o código no GitHub lê todos os comentários em português. Nada muda no comportamento.

| Área | Arquivos | O que entrou |
|---|---|---|
| Backend | 861 | Javadoc e comentários de bloco e de linha, no código e nos testes |
| Interface | 189 | JavaScript, CSS, HTML, o símbolo em SVG, testes e configuração |
| Infraestrutura, scripts e pipeline | 46 | Shell, YAML, SQL de apoio, Dockerfile, análise do CodeQL e configuração do build |
| Diagramas, marca e evidências | 57 | Cabeçalho de 25 fontes, os dois banners em SVG e os experimentos do [ADR-013](adr/ADR-013-lookup-function-ownership.md) |

Ficam em inglês as migrations já aplicadas, porque o comentário entra no checksum, e o `gradlew`, que é do Gradle.

| Verificação | Como | Resultado |
|---|---|---|
| Só comentário mudou | Cada arquivo comparado com a versão anterior depois de retirar os comentários dos dois lados | 1.153 arquivos comparados. Fora dos comentários, só as cinco correções listadas abaixo |
| Referências do Javadoc | Compilação com o verificador do JDK (`-Xdoclint:reference,syntax,html`), antes e depois | Nenhuma referência quebrada. Ficam 13 `@throws` escritos em interface, forma que já existia e que o JDK não reconhece |
| Nenhum comentário em inglês | Busca por palavras do inglês em todos os comentários do repositório, com leitura dos avisos | Nenhum, fora das exceções acima |
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.881 testes (2.718 de unidade e 2.163 de integração), nenhuma falha e nenhum pulado |
| Módulos da interface | `npm run lint` e `npm test` | Lint sem avisos; 2.321 testes aprovados em 88 arquivos |
| Navegador sobre o build, computador e celular | `npm run e2e` | 1.679 aprovados e nenhuma falha; 313 pulados em um dos dois projetos, de propósito |
| Imagem em volume vazio, com o Keycloak real | Smoke e `npm run e2e:runtime` | Smoke 67 de 67 com o provedor simulado e 67 de 67 com o PagBank apontado para um servidor local; 56 testes de navegador aprovados |
| Scripts | `bash -n` e ShellCheck em todos os alterados | Nenhum erro |
| Diagramas | `scripts/render-diagrams.sh --check` | Completos e em dia |
| Experimentos do ADR-013 | `run-all.sh`, em um PostgreSQL novo | 65 verificações de valor e 70 de código de erro, todas como esperado |

**Correções que vieram junto:**

| Severidade | Defeito | Correção |
|---|---|---|
| Média | O roteiro que repete os experimentos do ADR-013 já reprovava na `main`: exigia que a role de migrations só pudesse assumir uma role, e o projeto criou outras três depois | A afirmação passou a olhar só a role do experimento. As conclusões do ADR são as mesmas |
| Baixa | Comentários descreviam um estado que já passou, como "a suspensão ainda não existe" e "nenhum endpoint valida entrada" | Reescritos conforme o código atual. A lista está na descrição do pull request |
| Baixa | Um teste da entrega de arquivos procurava o texto de um comentário | Procura o fim de cada arquivo, o que também prova que o corpo chegou inteiro |
| Baixa | Três Javadocs tinham marcação inválida ou parâmetro com o nome errado | Corrigidos |
| Baixa | Duas demonstrações imprimiam que os convites ainda chegariam | O texto diz que eles têm um laboratório próprio |
| Baixa | O documento das cadeias HTTP citava métodos pelo número da linha, já errado | Cita o nome do método |
| Baixa | O README da investigação dizia que o schema do produto ainda não existe | Diz que não existia na data da investigação |

### Cartão de débito pelo PagBank (`PAY-09`)

Branch `feat/pagbank-debit-card-3ds`. Seção 11.3 da autorização de 2026-12-30. **Integrada em 2027-01-02** pelo responsável
(PR 126, merge `0fc3072`); aceite formal pendente.

**O que muda para quem compra:** nada enquanto o débito estiver desligado, que é como ele vem. Ligado, no ambiente de testes do
PagBank, a página pede também contato e endereço de cobrança, conduz a confirmação do banco (3DS) e só então cobra.

**O que falta para dizer que funciona:** uma conta no sandbox (`EXT-03`), que mostra o que a confirmação abre na página e decide a
`GOV-22`.

| Pedido | Como ficou |
|---|---|
| Autenticação 3DS | Rota nova `POST …/card-authentications`: abre a sessão no PagBank e devolve só ela e o prazo. Só o Proprietário a usa, com limite de frequência próprio |
| Aprovação | Débito só é cobrado com o identificador da confirmação, na forma documentada. O PRO só é ativado depois de a consulta conferir valor e situação |
| Desafio | A página avisa o que o banco vai pedir, e é a pessoa que abre a janela dele. Enquanto isso, o formulário sai da tela: mudar o cartão no meio do caminho confirmaria uma compra e enviaria outra |
| Recusa, cancelamento e timeout do banco | Acontecem antes da compra: sem identificador não há pedido, e nada é gravado nem cobrado. Cada fim tem a sua mensagem, e todos devolvem a escolha do meio |
| Recusa na cobrança e consulta após timeout | As mesmas regras do crédito (`PAY-08`) |
| Troca segura de meio | Uma confirmação que não terminou não deixa pagamento em aberto, então outro meio pode ser usado na hora |
| Dados de quem paga (`GOV-19`) | Nome, e-mail, celular e endereço vão da página ao PagBank. O backend não os recebe; a sessão e o identificador não são gravados nem registrados |
| Compatibilidade com a política de conteúdo | **Em aberto, de propósito.** O PagBank não publica o que o desafio abre. Com o débito ligado, a política de `/checkout` só relata o que recusaria, e o sandbox dirá o que falta decidir (`GOV-22`). Desligado, ela continua imposta |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.881 testes (2.718 de unidade e 2.163 de integração), nenhuma falha e nenhum pulado |
| Módulos da interface | `npm test` | 2.321 aprovados em 88 arquivos |
| Navegador sobre o build, computador e celular | `npm run e2e` | 1.679 aprovados e nenhuma falha; 313 pulados em um dos dois projetos, de propósito. O desafio é o de uma biblioteca substituta |
| Execução na imagem, com o Keycloak real | `scripts/smoke-test.sh` e `npm run e2e:runtime` | Smoke 67 de 67 em cada configuração: provedor simulado, PagBank sem o débito e PagBank com o débito; 56 testes de navegador aprovados com o simulado |
| A mesma imagem contra um servidor local no lugar do PagBank, com o débito ligado | Laboratório fora do repositório | 2 de 2. O que um banco fictício abriu apareceu no relatório da política sem ser impedido. Com o banco fora do ar e com a desistência, nenhum pagamento existiu; recusado e depois aprovado, o PRO entrou em vigor. Número do cartão, nome, e-mail, celular, endereço, documento, sessão, identificador do 3DS e token: nenhuma ocorrência no log nem no banco. Isso não é homologação: a biblioteca e o banco são de teste, e nenhuma requisição saiu para o PagBank |
| Da abertura da confirmação ao PRO, com a aplicação inteira | `PagBankDebitPurchaseIntegrationTest` | Aprovado dentro do gate, contra um servidor local no lugar do PagBank. Isso não é homologação: nenhuma requisição saiu para o PagBank |
| Autorização da rota nova | `AuthorizationBoundaryHttpIntegrationTest` | Aprovado dentro do gate, nas 12 identidades da matriz |
| Regras dos alertas | `promtool test rules` | Aprovado; 6 de 6 defeitos inseridos nas regras detectados |
| Métricas, traces e logs de ponta a ponta, na imagem desta entrega | `scripts/observability-demo.sh` | 35 de 35 verificações, com o décimo limite de frequência contado desde zero |
| Defeitos inseridos de propósito | Código alterado em cópia separada, um defeito por vez | 132 de 132 detectados (53 no backend e 79 na página), depois de os que passaram ganharem teste |

**Defeitos achados e corrigidos no caminho:**

| Severidade | Defeito | Correção |
|---|---|---|
| Média | Se o relógio do provedor e o da aplicação discordassem, a confirmação terminaria no instante em que começa | Uma sessão recém-aberta que parece vencida vale o tempo documentado, de 30 minutos |
| Média | O alerta de falha do provedor acendia quando só a abertura da confirmação falhava, ao contrário do que o runbook dizia | A regra ignora essa operação, como já ignorava a da chave do cartão; dois cenários novos |
| Média | Com o débito ligado, o smoke test reprovava `/checkout`: esperava a política imposta | Ele confere a política imposta e a que só relata, e reprova se a configuração for outra |
| Baixa | Um identificador com uma letra fora do formato passaria pelos testes | Caso novo no teste do identificador |
| Baixa | Sem o limite de tamanho do identificador, nenhum teste falharia | Caso novo no teste da requisição, que confere também que o texto não é repetido |
| Baixa | O documento de limites dizia que a rota nova estava coberta por um teste que não a exercitava | O teste passou a exercitá-la |
| Baixa | Quem desistia e comprava em seguida via "Nada foi cobrado" ao lado do resultado da compra nova | O aviso sai quando o novo pedido é enviado |
| Baixa | O roteiro do sandbox mandava procurar no console um texto que o navegador não escreve | Passou a citar o texto visto no laboratório |
| Baixa | No formulário, os dados para o banco apareciam colados aos do cartão | Espaço entre os dois grupos, conferido na tela |
| Baixa | Quatro testes de módulos da página prometiam mais do que conferiam | Passaram a conferir a mensagem exata, o formato enquanto se digita e o aviso da desistência |
| Baixa | O laboratório de observabilidade ainda esperava nove limites de frequência, e a abertura da confirmação é o décimo | O laboratório e o documento contam dez. Achado ao executá-lo depois da primeira publicação deste PR |
| Baixa | O CodeQL abriu dois alertas de severidade alta: a autenticação do cartão ficava depois de condições vindas do pedido. Conferido, não há desvio: sem a autenticação, o caso de uso recusa o débito antes de gravar, e o adaptador recusa de novo | A leitura do cartão voltou a ter método próprio, e essas condições não envolvem mais a autenticação. Nenhum alerta foi dispensado e nenhuma regra mudou |
| Baixa | Cinco diagramas e quatro documentos diziam que o débito, ou a tela dele, estava planejado | Dizem que existe, vem desligado no PagBank e ainda não foi provado no sandbox |
| Baixa | Um identificador de teste, aleatório demais, foi acusado pelo Gitleaks como chave de API antes do commit | Trocado por um visivelmente sintético, sem exceção no verificador; os testes do formato e o gate foram repetidos |

**Limitações conhecidas:**

- Nenhum exemplo oficial junta débito, cartão cifrado e o 3DS do próprio PagBank. O pedido segue o que cada parte documenta, e
  só o sandbox prova a combinação.
- O PagBank manda seguir para a cobrança mesmo quando o banco não confirmou a pessoa. Nesse caso, a responsabilidade por uma
  contestação fica com o lojista. É uma decisão a tomar antes de vender de verdade.
- Uma abertura que falha aparece no log e no painel, e não tem alerta próprio.
- Se o tempo acabar com a janela do banco aberta, a da biblioteca oficial pode ficar sobre a página. Só o sandbox mostra.

### Contratação na interface (`WEB-09`)

Branch `feat/checkout-and-payment-tracking`. Seções 8, 11 e 13 da autorização de 2026-12-30. **Integrada em 2027-01-02**
pelo responsável (PR 125, merge `552c732`); aceite formal pendente.

**O que muda para quem compra:** o Proprietário contrata o PRO pela tela. Vê o que compra e em que ambiente está, escolhe
Pix ou cartão de crédito, acompanha até o desfecho e encontra o histórico na página do plano.

**O que falta para dizer que funciona com o PagBank:** uma conta no sandbox (`EXT-03`). A biblioteca oficial que cifra o cartão
nunca foi exercitada: os testes usam uma substituta que cifra de verdade.

| Pedido | Como ficou |
|---|---|
| Pix: QR Code, copia e cola, validade | O QR Code é desenhado na página, sem imagem de fora. O botão confirma a cópia e, se ela falhar, deixa o código selecionado. O prazo segue a hora do servidor, e no fim o código sai da tela |
| Retomada, consulta e confirmação | Recarregar ou voltar reencontra a cobrança aberta. A página pergunta sozinha, e só o backend diz que foi pago |
| Espera de cerca de 32 minutos para trocar de meio (`R-20`) | Explicada junto do código, com o motivo. O PagBank não documenta como cancelar um Pix não pago, e nada foi inventado |
| Crédito: proteção dos dados no navegador | O cartão é cifrado na página. Sem a biblioteca, ou com a recusa dela, nada é enviado. O código de segurança é apagado depois de cada envio |
| Resposta perdida | Nenhum reenvio sozinho: o histórico diz se a cobrança existe, e a tela não afirma o que não pôde ler |
| Meio não implementado não aparece como disponível | Só os meios que o backend oferece agora. Um ambiente desconhecido não oferece nenhum |
| Dados de quem paga | Documento e cartão ficam só nos campos: fora do endereço, do armazenamento do navegador, das mensagens e dos registros |
| Política de conteúdo (`GOV-20`) | `/checkout` libera o arquivo exato da biblioteca, e não o host, e só com o provedor que precisa dela |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.796 testes (2.667 de unidade e 2.129 de integração), nenhuma falha e nenhum pulado |
| Módulos da interface | `npm test` | 2.237 aprovados em 87 arquivos |
| Navegador sobre o build, computador e celular | `npm run e2e` | 1.665 aprovados e nenhuma falha; 313 pulados em um dos dois projetos, de propósito |
| Execução na imagem, com o Keycloak real | `scripts/smoke-test.sh` e `npm run e2e:runtime` | Smoke 67 de 67 com o provedor simulado e 67 de 67 com o PagBank apontado para o servidor local; 56 testes de navegador aprovados |
| A mesma imagem contra um servidor local no lugar do PagBank | Laboratório fora do repositório | 3 de 3: a política da imagem deixa passar só a biblioteca do cartão; cartão recusado e depois aprovado; Pix mostrado, retomado e confirmado. Nenhum dado de cartão, documento, nome ou token no log ou no banco; o código Pix não está no log, e sai do banco quando a cobrança fecha. A biblioteca foi uma de teste: a oficial só roda no sandbox |
| Defeitos inseridos de propósito | Código alterado em cópia separada, um defeito por vez | 164 de 164 detectados (148 na interface, 16 no backend), depois de os que passaram ganharem teste |

**Defeitos achados e corrigidos no caminho:**

| Severidade | Defeito | Correção |
|---|---|---|
| Média | Ir ao painel e voltar perdia o meio de pagamento escolhido, que o blueprint manda preservar | O meio fica no endereço; documento e cartão, nunca |
| Baixa | Em 320 px de largura, os botões alargavam a página | O texto do botão quebra em duas linhas |
| Baixa | Um teste de navegador contava as requisições antes de a leitura do plano, que é esperada, sair | O teste espera o fim do período aparecer antes de contar |
| Baixa | O cartão de acompanhamento terminava com um vão de 28 px, reservado para uma linha vazia | A linha devolve o espaço enquanto vazia, e continua na página para o leitor de tela |
| Baixa | A tela afirmava que um Pix "não pode ser cancelado". O PagBank só não documenta como | O texto diz o que se sabe: o Nexus não tem como cancelar |
| Baixa | O teste da camada que mede as chamadas ao provedor conferia um ambiente só, e um valor fixo passaria | Confere os dois ambientes |

**Limitações conhecidas:**

- Com o PagBank, débito não aparece: ele veio depois, no `PAY-09`, e fica desligado até a `GOV-22`. O provedor simulado o
  oferece, sem 3DS e sem dados de cartão, e isso não prova o débito. Boleto não aparece em nenhum dos dois: entra com o
  `PAY-12`, que depende do prazo de vencimento.
- Se a biblioteca do PagBank carregar outro arquivo, o navegador o bloqueia e o cartão fica indisponível. Só o sandbox mostra.
- A biblioteca não tem versão fixa nem hash publicados pelo PagBank (ameaça T-28).
- Um pagamento que o provedor recusou por causa do documento aparece como cobrança encerrada, e a tela sugere conferi-lo.
- Uma página aberta antes de uma mudança de preço mostra o preço antigo até a contratação; a cobrança mostra o do servidor.

### Cartão de crédito pelo PagBank (`PAY-08`)

Branch `feat/pagbank-credit-card-checkout`. Seção 11 da autorização de 2026-12-30. **Integrada em 2027-01-02** pelo
responsável (PR 124, merge `60aa365`); aceite formal pendente.

**O que muda para quem compra:** nada ainda na tela. A API passa a poder cobrar no crédito, à vista, no ambiente de testes do
PagBank, e a dizer por quais meios se pode comprar.

**O que falta para dizer que funciona:** uma conta no sandbox (`EXT-03`). A tela que cifra o cartão veio depois, com o
[`WEB-09`](#contratação-na-interface-web-09).

| Pedido | Como ficou |
|---|---|
| Aprovação | A criação aprovada fica em processamento; o PRO só é ativado depois de a consulta conferir valor e situação |
| Recusa | Encerra o pagamento na mesma resposta e libera a organização. O motivo do banco fica só no log |
| Consulta após timeout | Sem resposta, nenhuma outra cobrança é aceita. O tempo não encerra um cartão: a notificação ou um operador resolvem |
| Cartão protegido pelo SDK oficial | O backend só aceita o cartão já cifrado, com o nome do portador. Número, validade e código são recusados sem serem repetidos, gravados ou registrados |
| Meio não implementado não aparece como disponível | Rota nova `GET …/payment-options`: só os meios que funcionam agora. Sem a chave que cifra cartões, o cartão sai da lista e o Pix continua |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`; 4.768 testes (2.661 unitários e de arquitetura, 2.107 de integração), nenhuma falha e nenhum ignorado |
| Da compra ao PRO, com a aplicação inteira | `PagBankPurchaseIntegrationTest` | 8 de 8, dentro do gate |
| Autorização da rota nova | `AuthorizationBoundaryHttpIntegrationTest` | 401 de 401, dentro do gate |
| Defeitos inseridos de propósito | Código alterado em cópia separada, um defeito por vez | 81 de 81 detectados pelos testes |
| Execução na imagem | `scripts/smoke-test.sh` e `npm run e2e:runtime` com o provedor simulado; depois, a mesma imagem contra um servidor local no lugar do PagBank | 65 verificações de fumaça e 55 testes de navegador aprovados. Contra o servidor local: o cartão cifrado com a chave da rota foi aberto do outro lado, o PRO só entrou em vigor depois da consulta, a recusa do banco virou `DECLINED`, e a chave foi pedida uma vez em duas aberturas. Cartão, documento, nome e token: zero ocorrências no log da aplicação e no banco. Isso não é homologação: nenhuma requisição saiu para o PagBank |

**Defeitos achados e corrigidos no caminho:**

| Severidade | Defeito | Correção |
|---|---|---|
| Média | Uma conta sem a chave dos cartões acendia o alerta crítico de provedor fora do ar, com o Pix vendendo. No sentido contrário, as respostas da chave podiam esconder cobranças que falhavam | A chave não conta no alerta; os dois casos são testes da regra |
| Média | A chave guardada servia sem prazo se o provedor parasse de entregá-la. Trocada lá, um cartão cifrado com a antiga podia prender a organização | Sem confirmação por um dia, deixa de ser usada |
| Baixa | Retomar uma compra por cartão em aberto exigia digitar o cartão de novo | O cartão só é exigido de uma compra nova |
| Baixa | "D’Ávila", com o apóstrofo do teclado do celular, era recusado, e "Ana & Cia" também | O apóstrofo é trocado pelo comum, e o `&` é aceito |
| Baixa | Uma cobrança por cartão que viesse com código de Pix seria entregue como um Pix à espera | O código só vale para uma compra por Pix |
| Baixa | O teste de privacidade não procurava os últimos dígitos do cartão, que o provedor devolve | Procura os primeiros e os últimos |

**Limitações conhecidas:**

- A documentação põe o nome do portador em dois lugares e marca como obrigatória uma validade que os exemplos com cartão cifrado
  não enviam. Só o sandbox diz qual vale.
- A chave dos cartões precisa ser criada uma vez na conta ([passo a passo](operations/PAGBANK_SANDBOX.md)).
- O nome que aparece na fatura não é enviado: falta defini-lo.
- Uma chave que falta não tem alerta próprio: aparece no log e no painel do Grafana, pela operação `find_card_key`.
- O cartão de uma empresa com número no nome precisa ser digitado sem ele.
- Um cartão cuja resposta se perdeu bloqueia novas compras da organização até a notificação ou um operador.

### Pix pelo PagBank (`PAY-07`)

Branch `feat/pagbank-pix-checkout`. Seção 11 da autorização de 2026-12-30. **Integrada em 2027-01-02** pelo responsável
(PR 123, merge `bb68b79`); aceite formal pendente.

**O que muda para quem compra:** nada ainda na tela. A API passa a poder pedir um Pix de verdade ao PagBank, no ambiente
de testes dele, e exige o CPF ou o CNPJ de quem paga.

**O que falta para dizer que funciona:** uma conta no sandbox (`EXT-03`). Até lá, tudo foi provado contra um servidor local.

| Pedido | Como ficou |
|---|---|
| Adaptador conforme o contrato oficial | `PagBankPaymentGateway`, com a API de Pedidos. O domínio não mudou de regra: ganhou o documento de quem paga e a pergunta "por quais meios este provedor cobra" |
| Nenhuma cobrança real | A aplicação não sobe com outro endereço que não o do sandbox ou um de laboratório |
| Resposta desconhecida não gera nova cobrança | Só o que o PagBank documenta como anterior à cobrança é recusa. O resto bloqueia a compra até haver resposta |
| Meio não implementado não aparece como disponível | Cartão recusado com `payment.method_unavailable` antes de qualquer gravação |
| Dados de quem paga | O documento vai no pedido e não é guardado. Nome e documento que voltam na resposta não são lidos |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.654 testes, 0 falhas, 0 ignorados (2.571 unitários e de arquitetura, 2.083 de integração) |
| Da compra ao PRO, com a aplicação inteira | `PagBankPurchaseIntegrationTest` | Compra, aviso, consulta e ativação; Pix que termina sem dinheiro; cartão recusado |
| Privacidade com as respostas do adaptador | O mesmo teste | Documento, nome, token e Copia e Cola procurados no log no formato da imagem, nos spans, nas métricas, nas respostas, na trilha e em todas as tabelas: não aparecem |
| Defeitos inseridos de propósito | Código alterado em cópia separada, um defeito por vez | 102 de 102 detectados. A rodada achou três comportamentos sem teste, que passaram a ter |
| Execução na imagem | Imagem construída desta árvore, em volumes vazios: `scripts/smoke-test.sh`, `npm run e2e:runtime` e um laboratório com um servidor local no lugar do PagBank | Provedor simulado: 65 verificações do smoke e 55 testes de navegador aprovados. PagBank de laboratório: Pix confirmado 7 segundos depois do aviso, com o PRO em vigor; aviso forjado `401`; provedor lento cortado em 10 segundos, e a compra seguinte sem outra cobrança; documento, token e nome ausentes do log e do banco. A aplicação recusou subir com o endereço de produção, sem token e com um token com caractere invisível |

**Defeitos achados e corrigidos no caminho:**

| Severidade | Achado | Correção |
|---|---|---|
| Alta | Uma criação respondida com uma cobrança diferente da que uma notificação já tinha trazido terminava em erro, e a segunda cobrança se perdia | Fica a primeira, e a segunda é anotada e perguntada como as que o provedor anuncia |
| Média | O limite de requisições do PagBank (`429`) com código documentado era tratado como dúvida e bloqueava a compra | É uma recusa anterior à cobrança |
| Média | Um token copiado com um caractere invisível impedia toda cobrança e saía inteiro no log, porque o JDK cita o cabeçalho que recusa (revisão independente) | A aplicação não sobe, e a mensagem não cita o token |
| Média | O número de um pedido que não provava ser do pagamento era gravado, e a organização ficava presa a ele sem prazo (revisão independente) | O pedido precisa provar de quem é; senão, é uma dúvida, que se encerra sozinha no prazo do Pix |
| Média | Uma conexão segura recusada contava como prova de que nada foi enviado, e no TLS 1.3 não é (revisão independente) | É uma dúvida |
| Média | O PagBank documenta dois formatos de erro, e só o que traz código era lido. Um documento recusado no outro formato bloquearia a compra por cerca de 32 minutos | Na falta do código, vale o nome do motivo, se for um dos documentados como anteriores à cobrança |
| Baixa | Uma credencial recusada na consulta aparecia só como "não respondeu", e uma recusa aparecia como "não foi possível perguntar" (revisão independente) | O log diz o motivo e o status; de uma recusa, também o campo apontado |
| Baixa | Nenhum teste conferia que o cliente de produção não segue redirecionamentos, que levariam o token (revisão independente e defeito inserido) | Conferido na ligação de produção |

**Limitações conhecidas:**

- Quem compra não sabe por que o PagBank recusou um documento: a cobrança termina como cancelada, e o código fica no log.
- O pedido não é repetido quando a resposta se perde, porque a página do endpoint não declara a chave de idempotência. O Pix
  se encerra sozinho em cerca de 32 minutos.

### Privacidade e observabilidade financeira

Branch `feat/financial-observability-and-privacy`, sobre a `main` em `c69a4aa`. Seção 12 da autorização de 2026-12-30.
**Integrada em 2026-12-31** pelo responsável (PR 122, merge `0d9adee`); aceite formal pendente.
Completa o `PAY-06` e as partes de pagamento do `OBS-02` e do `OBS-04`.

**O que muda para quem opera:** um painel diz se os clientes estão conseguindo pagar, e três alertas novos chamam alguém
quando o provedor falha, quando as notificações dele são recusadas e quando ele nega um pagamento que já estava confirmado.

| Pedido da autorização | Como ficou |
|---|---|
| Logs e exceções sem dado de quem paga | O mascaramento passou a cobrir CPF, CNPJ, Copia e Cola, linha digitável, código de barras e segredos dentro de JSON. Antes, nada disso era coberto. Nenhum vazamento real foi encontrado |
| Traces | A mensagem e a pilha das exceções saíam sem nenhum filtro. Agora passam pelo mesmo mascaramento |
| Banco, auditoria, DTOs, respostas, OpenAPI, README, artefatos do CI | Revisados, sem mudança necessária. O que cada um mostra, e o que o impede de mostrar mais, está em [pagamentos](architecture/PAYMENTS.md#81-o-que-cada-canal-mostra-de-um-pagamento) |
| Testes de regressão | Valores canário no formato verdadeiro, procurados em seis canais, e um detector sobre o que é publicado |
| Indicadores | Os onze pedidos, no painel "Pagamentos" ([lista](architecture/PAYMENTS.md), seção 4.5) |
| Alerta de pagamento confirmado que o provedor nega | `NexusPaymentContradicted`, aceso até um operador registrar o que apurou |
| Preservar o histórico e a assinatura | O pagamento continua confirmado e o PRO continua valendo até uma pessoa registrar a devolução ou a contestação |
| Testar disparo e recuperação | Medidos em laboratório, com o provedor simulado ([tempos](operations/OBSERVABILITY.md)) |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.507 testes, 0 falhas, 0 ignorados (2.429 unitários e de arquitetura, 2.078 de integração; eram 4.383) |
| Regras de alerta | `promtool test rules` | 17 regras, 36 cenários |
| Alertas em ambiente real | `scripts/observability-alerts-demo.sh provider payments treatment` | Os sete alertas de pagamento dispararam dentro do prazo esperado, e seis apagaram depois da recuperação. O sétimo, `NexusPaymentChecksFailing`, fica aceso até 3 h por desenho, e isso não foi medido. O grupo `provider` rodou três vezes, a última com o código final (31 verificações aprovadas). Os outros dois rodaram uma vez nesta entrega, antes das correções da revisão independente, que não mudaram as regras deles |
| Demonstração de ponta a ponta | `scripts/observability-demo.sh` | 35 verificações aprovadas: os canários não aparecem no Loki, no Tempo nem no Prometheus, e toda série citada em painel ou regra existe com aquele nome |
| Recuperação do banco | `scripts/operations/recovery-lab.sh` | 40 verificações aprovadas e 21 recusas pela causa esperada, com 115 changesets |
| Defeitos inseridos de propósito | Código alterado em cópia separada, um defeito por vez, com as suítes do módulo | 81 de 81 detectados: 42 no mascaramento e 39 no registro e no tratamento da contradição. Na primeira rodada, três passaram sem que nenhum teste falhasse, e cada um ganhou o seu: contestação já registrada, registro fora da transação da organização e dois operadores ao mesmo tempo. Um quarto (RLS sem `FORCE`) só é visto pelo verificador do catálogo, que a primeira rodada não incluía. Um 82º foi descartado: não muda comportamento nenhum |

**Defeitos achados e corrigidos no caminho:**

| Severidade | Achado | Correção |
|---|---|---|
| Alta | Devolver o dinheiro de um pagamento em duplicidade abria uma contradição falsa, que só se encerrava com um registro falso (revisão independente) | O tratamento da divergência `DUPLICATE_PAYMENT` também explica a resposta do provedor, nas quatro cópias da condição |
| Média | Os padrões de e-mail e de JWT do mascaramento levavam um tempo proporcional ao quadrado do texto, e um domínio com milhares de partes estourava a pilha (o de JWT, na revisão independente) | Os textos hostis de 400 mil caracteres que travavam cada padrão terminam em milissegundos |
| Média | O mascaramento de cartão apagava um pedaço de um em cada 450 identificadores (revisão independente) | Um UUID e o identificador de um trace são reconhecidos antes e saem inteiros; 20 mil sorteados no teste |
| Baixa | Algumas formas de escrever um segredo ou um documento passavam pelo mascaramento: listas, aspas simples, senha em endereço, pontuação parcial, e o nome do atributo de um span (revisão independente) | Reconhecidas, e as que continuam de fora estão [documentadas](operations/OBSERVABILITY.md) |
| Média | Um contador que nasce com o primeiro evento não conta esse evento: a primeira ativação do PRO depois de cada subida se perdia | As séries que um alerta ou um painel compara no tempo nascem em zero |
| Baixa | A linha do pior tempo de resposta do provedor nunca aparecia no painel: o nome da série estava errado, e o teste repetia o engano | Nome corrigido, e a demonstração compara todos os nomes com os do Prometheus em execução |
| Baixa | Três testes de concorrência podiam falhar numa máquina lenta, sem defeito na aplicação | As conexões são abertas antes da disputa |

**Limitações conhecidas:**

- Uma negativa só é conhecida quando o provedor anuncia algo sobre a cobrança, e isso depende do endereço público (`EXT-04`).
- Uma devolução parcial não dispara o alerta: no contrato do PagBank, a cobrança continua `PAID` e só o valor devolvido
  muda. A total aparece como `CANCELED` e dispara.
- Os alertas aparecem no Prometheus e no Grafana. Nada é enviado a ninguém: não há canal externo autorizado.
- Um nome solto num texto não tem forma que o mascaramento reconheça. Ele fica de fora porque ninguém o lê da mensagem do provedor.
- A prova de privacidade foi repetida com o adaptador do PagBank ([registro](#pix-pelo-pagbank-pay-07)), ainda com respostas
  de laboratório. Ela não é uma avaliação de conformidade com a LGPD ou o PCI DSS.

### Histórico do projeto (`PRJ-06`)

Branch `feat/project-history`, criada a partir da `main` em `607ca82`. O PRD pedia o histórico de cada projeto no P0 (FR-PRJ-09)
e ele não existia. Autorizado em 2026-12-30.

**O que a pessoa ganha:** na página do projeto, a seção "Histórico" conta em frases quando ele foi criado, quem o alterou, quem
entrou, quem saiu e quando foi arquivado.

| Pedido da autorização | Como ficou |
|---|---|
| Criação, alterações, arquivamento, participantes adicionados e removidos | Os cinco eventos `project.*` do contrato, em ordem cronológica |
| Reutilizar a trilha de auditoria, sem uma segunda estrutura | Uma consulta sobre `audit_events`. Nenhuma tabela, migration ou privilégio novo |
| Isolamento por tenant | Transação da organização, predicado na instrução e Row-Level Security. Projeto de outra organização: `404` |
| Autorização conforme a matriz | OWNER e ADMIN em qualquer projeto; MANAGER só onde participa (`404` nos demais); MEMBER e VIEWER, `403` |
| Paginação por cursor, ordem determinística | Desempate pelo identificador; cursor amarrado à organização e ao projeto |
| Ausência de N+1 | Três consultas de negócio por página, qualquer que seja o tamanho dela |
| Dados sensíveis e autores | Nome atual e identificador; nunca e-mail, identificador de correlação ou evento financeiro |
| Contrato OpenAPI | 33 rotas e 39 operações no documento publicado |
| Apresentação na tela | Seção na página do projeto, só para quem pode ler; aos outros papéis, nem o pedido é feito |

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.383 testes, 0 falhas, 0 ignorados (2.339 unitários e de arquitetura, 2.044 de integração; eram 4.320) |
| Autorização da rota | `AuthorizationBoundaryHttpIntegrationTest` | 384 células, 32 rotas por 12 chamadores (eram 372) |
| Custo da consulta | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, 210 a 235 mil eventos | 0,2 ms num projeto comum; 3,9 ms com 5.000 participações e 15,9 ms com 25.000 ([medições](architecture/PROJECT_HISTORY.md#4-a-consulta-e-o-seu-custo)) |
| Testes de módulos da interface | `npm run lint && npm test` | Lint limpo; 1.935 testes aprovados (eram 1.895) |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` | 1.505 aprovados, 233 ignorados, 0 falhas (eram 1.481 e 233) |
| Defeitos inseridos de propósito | 38 no backend e 27 na interface | 65 de 65 detectados. Na primeira rodada, cinco escaparam: dois na interface (cancelamento da leitura) e três no backend (leitura fora da transação, limite no lado das participações e cursor que não avança). Cada um virou teste ou simplificação |
| Ambiente real em volume novo | `scripts/smoke-test.sh`, `npm run e2e:runtime` | Smoke com 65 verificações e 55 de 55 cenários com o Keycloak real |

**Code Review.** Uma revisão independente leu a entrega sem alterá-la e não achou defeito de severidade alta. A minha achou o resto.

| Severidade | Achado | Correção |
|---|---|---|
| Média | Um cursor editado com um ano impossível respondia `500`. O defeito já estava na `main`, nas outras cinco listas com data no cursor e nos filtros `from` e `to` da auditoria | Uma classe só confere a hora que vem de quem chama; os sete pontos respondem `400` com o código da lista |
| Média | Código e documento diziam que o arquivamento encerra o histórico. Quem é removido da organização depois sai também do projeto arquivado | Textos corrigidos e caso novo em PostgreSQL real |
| Média | A consulta tinha uma cláusula (`materialized`) justificada por uma medição feita em outra forma dela. Medida de novo, a cláusula não ajudava em nenhum volume | Consulta simplificada, justificativa corrigida e medições refeitas |
| Média | O teste de custo dependia do que a conexão tinha lido antes, e do plano que o banco guardava nela | Mede a diferença dentro da transação, com o modo do plano fixado |
| Média | Um cursor que não avança fazia o teste de paginação rodar para sempre | O percurso tem limite e reprova |
| Baixa | O contrato nunca era comparado com um registro que nomeia um participante | O cenário passa a ter uma saída e uma entrada |
| Baixa | Um teste de navegador não provava o que o título dizia, e ninguém provava o cancelamento da leitura | Refeito, e dois testes novos |
| Baixa | O histórico era pedido depois de a página descobrir que o projeto sumiu | A mesma guarda das outras leituras, com teste |
| Baixa | Catálogo de erros e dois comentários desatualizados | Corrigidos |

**Limitações conhecidas:**

- Um registro de alteração não diz qual campo mudou nem os valores: a trilha não os guarda, de propósito.
- A ordem é do mais antigo ao mais recente, como pede o PRD. Num projeto com mais de 25 registros, os recentes ficam nas páginas
  seguintes. Inverter é uma mudança pequena, se o uso pedir.
- Os nomes são os de hoje, e quem saiu da organização aparece pelo final do identificador.

### Resultado desconhecido de uma gravação (`R-19`)

Branch `fix/unknown-write-outcome`, criada a partir da `main` em `6ad266b`. Uma alteração podia ser gravada sem que ninguém
recebesse a confirmação, e nem a API nem as telas diziam isso. Autorizada em 2026-12-30, para antes de qualquer homologação
financeira.

**O registro do risco estava errado, e a correção começou por prová-lo.** Ele dizia, por leitura de código, que a falha durante
o `COMMIT` respondia `503`, "nada foi alterado". Com a conexão cortada de verdade, a resposta era
`500 platform.internal_error`. O mesmo teste mostrou um defeito que ninguém tinha visto: a conexão perdida **antes** do `COMMIT`
também respondia `500`, quando é certo que nada foi gravado.

| Pedido da autorização | Como ficou |
|---|---|
| Diferenciar os quatro casos | Recusada: `4xx`. Rollback comprovado: `503`. Confirmada: `2xx`. Desconhecida: `500 platform.outcome_unknown` ([catálogo](api/ERROR_CATALOG.md), seção 3) |
| Não afirmar que nada foi gravado | A aplicação só nega a gravação quando o `COMMIT` não foi pedido ou o banco o recusou. O que não está provado é dúvida |
| Preservar os dados digitados | O formulário continua aberto com tudo o que foi digitado |
| Consultar o estado real | A tela lê o recurso ou a lista, com prazo de 10 s, e diz o que encontrou ([tabela por operação](architecture/WEB_FRONTEND.md#resultado-desconhecido-r-19)) |
| Orientar | Cada operação diz se repetir é seguro. "Verificar de novo" só lê |
| Evitar nova gravação automática | Nada é reenviado pela interface nem pela aplicação |
| Preservar a chave de idempotência | Criar organização e contratar o PRO repetem com a mesma chave e recebem o mesmo resultado |
| Casos financeiros | Sem confirmação da intenção de compra, nenhuma cobrança é pedida ao provedor. A tela de contratação diz isso desde o `WEB-09` |

**Operações cobertas:** as 16 de escrita da API do navegador (15 rotas), cada uma com a
conexão cortada antes e depois de o banco aplicar o `COMMIT`, mais o login e a notificação do provedor. Quatorze das 16 não
duplicam quando repetidas. **Criar projeto e criar tarefa duplicam**, porque não têm chave nem versão: a interface procura o item
antes de a pessoa decidir, o que reduz o risco e não o elimina.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.320 testes, 0 falhas, 0 ignorados (2.302 unitários e de arquitetura, 2.018 de integração; eram 4.255) |
| Corte no `COMMIT`, em PostgreSQL real | `TransactionOutcomeIntegrationTest`, `UnknownWriteOutcomeHttpIntegrationTest`, `PagBankNotificationOutcomeHttpIntegrationTest` | Um intermediário de rede corta a conexão antes do `COMMIT`, depois dele, ou a deixa muda; oito estados de recusa do banco, um por um |
| Nenhuma cobrança a mais | Contador de pedidos ao provedor simulado, nas compras em dúvida | Zero pedidos quando a intenção de compra ficou em dúvida, também na repetição; um só quando a dúvida é sobre o resultado |
| Testes de módulos da interface | `npm run lint && npm test` | Lint limpo; 1.895 testes aprovados (eram 1.821) |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` | 1.481 aprovados, 233 ignorados, 0 falhas (eram 1.395 e 233) |
| Defeitos inseridos de propósito | 23 no backend e 60 na interface | 83 de 83 detectados. Três da interface sobreviveram na primeira rodada: dois mostraram testes que faltavam, escritos em seguida, e um mostrou uma condição sem efeito, removida |
| Ambiente real em volume novo | `scripts/smoke-test.sh`, `npm run e2e:runtime` | Smoke com 65 verificações e 54 de 54 cenários com o Keycloak real |
| Banco mudo durante o `COMMIT`, na imagem | Contêiner do PostgreSQL pausado enquanto um projeto era criado pela tela | `500 platform.outcome_unknown` em 15,5 s; a tela não afirmou nada; com o banco de volta, "Verificar de novo" achou o projeto. Um projeto no banco |
| Conexão derrubada durante o `COMMIT`, na imagem | Sessão do banco encerrada no mesmo ponto | A mesma resposta, em 2,6 s; nada gravado; a pessoa pediu de novo e ficou um projeto |
| Consultas do runbook | [Alteração em dúvida](operations/runbooks/postgresql-connection-failure.md#alteração-em-dúvida), com o código de suporte da tela e com transações deixadas abertas | Na trilha, uma linha no primeiro caso e nenhuma no segundo. A transação parada antes do `COMMIT` foi encerrada e nada gravou; a que confirmava terminou e gravou |

Os ensaios na imagem usaram um gatilho de laboratório que atrasa o `COMMIT`, em volumes descartados depois.

**Code Review.** Duas revisões independentes leram a entrega sem alterá-la, uma na interface e outra no backend e na documentação.
Nenhuma encontrou envio repetido sem a pessoa pedir. A principal falha era da interface: ela anunciava a dúvida e a esquecia no
passo seguinte.

| Severidade | Achado | Correção |
|---|---|---|
| Alta | A dúvida sumia no envio seguinte. Uma recusa por limite do plano dizia "nada foi criado", quando o primeiro pedido tinha criado o projeto que ocupou a vaga | A dúvida só termina com um sucesso, uma prova pela leitura ou o diálogo fechado. A recusa entra como uma linha a mais, sem negar o primeiro pedido |
| Média | Desfazer uma alteração em dúvida era impedido com "nada foi alterado" | Com um pedido em dúvida, voltar ao valor de antes é uma alteração, e segue |
| Média | Na edição, a segunda verificação desmentia a primeira | A leitura é comparada com o que foi enviado e com a versão daquele envio, e não com o formulário |
| Média | A mudança da própria pessoa era atribuída a "outra pessoa" | O texto diz o que a versão atual tem, sem nomear ninguém |
| Média | Um item antigo com o mesmo nome escondia que o pedido ainda podia chegar | O aviso mostra a data do item e mantém a ressalva |
| Média | No aceite de convite, qualquer organização nova era aberta como a do convite | A página diz que a pessoa já participa dela e oferece abri-la |
| Média | Mudar os dados depois da dúvida podia criar uma segunda organização | A página confere o primeiro pedido antes de enviar outro |
| Média | O login grava fora do executor de transações, e a documentação prometia que o `503` provava o contrário | Documentado como exceção segura de repetir, e provado com a resposta cortada em cada gravação |
| Média | Uma compra gravada sem resposta nunca é cobrada, e no cartão bloqueia a organização. Os documentos só diziam que repetir é seguro | A consequência está escrita, com o caminho do operador; testes por Pix e por cartão |
| Média | O runbook concluía "nada foi gravado" com a transação talvez ainda aberta no banco | O primeiro passo passou a ser procurar a transação aberta |
| Média | O catálogo dava `500 platform.internal_error` como prova de rollback, e um `Error` do Java durante a confirmação saía sem o código da dúvida | O catálogo diz que esse código não prova nada; o executor e as ações depois do `COMMIT` tratam `Error` |
| Baixa | Doze pontos menores: botão livre durante a leitura do arquivamento, papel em vigor não nomeado, `201` sem corpo tido como sucesso, cobrança única deduzida em vez de contada, Javadoc e contagens imprecisos, os dois limites de tempo do banco fora do Compose | Corrigidos, com teste onde havia comportamento |

**Limitações conhecidas:**

- A procura de um projeto ou de uma tarefa olha os 100 mais recentes e compara o nome. Aceitar `Idempotency-Key` nas duas
  criações eliminaria a duplicação: é extensão proposta, pendente de aprovação.
- "Até agora" é literal: um pedido ainda a caminho pode ser gravado depois de a tela ter lido.
- Uma compra por cartão gravada sem resposta segura novas compras da organização até um operador agir
  ([runbook](operations/runbooks/payment-treatment.md#cartão-cuja-resposta-se-perdeu)). É o preço de nunca cobrar na dúvida.
- Se a rede cai antes de o `COMMIT` chegar, a transação fica aberta no banco, com os locks dela, até o PostgreSQL perceber. Um limite
  próprio (`idle_in_transaction_session_timeout`) está recomendado e pendente de decisão ([STACK](architecture/STACK.md), seção 7.8).
- O limite de 15 s vale para toda resposta do banco. Uma consulta mais lenta que isso já era cancelada antes, pelo
  `statement_timeout`.

### Auditoria de aderência ao Blueprint v3.1

Branch `docs/blueprint-adherence-audit`, criada a partir da entrega do `R-20`. Pedida em 2026-12-30: comparar tudo o que
existe com o blueprint, o PRD e as decisões posteriores, e corrigir o que divergia sem mudar comportamento aprovado.

**Resultado:** dos 128 requisitos, 88 estão conformes, 24 parciais, 3 com divergência, 2 não implementados, 3 bloqueados e 8
são de versões posteriores ([matriz](BLUEPRINT_TRACEABILITY.md)). O que falta concentra-se em pagamento real, tela de
contratação, UAT e portfólio.

| O que divergia | Correção |
|---|---|
| A matriz de rastreabilidade ainda dizia "não implementado" para capacidades integradas há dias | Refeita requisito a requisito, com classe, arquivos, testes, divergência e ação. A existência de cada classe, arquivo e link citado foi conferida por programa, uma vez, nesta entrega |
| As jornadas com o Keycloak real rodavam só na máquina de quem entrega; o blueprint as pede no pipeline | Passo novo no job que sobe a imagem. As evidências são publicadas quando ele falha |
| O diagnóstico de isolamento por SQL conhecia três das oito roles atuais | Reescrito, com 23 testes: o banco íntegro e cada defeito provocado |
| Dois runbooks mandavam desligar rotinas por variáveis que o Compose não repassava à aplicação | O Compose as repassa, ligadas por padrão, e `RunbookSettingsTest` confere as que esses runbooks mandam desligar |
| Cinco runbooks descreviam por dedução o comportamento depois da separação das migrations | Falhas provocadas no ambiente real: banco parado, senha errada, job sem banco, Keycloak parado no meio do login |
| A recusa por limite do plano não dizia ao gestor e ao administrador quem contrata o PRO | Texto por papel, com o limite do PRO; captura refeita |
| Documentos de arquitetura, produto, segurança e cliente desatualizados | Mais de cem arquivos conferidos contra o código; 11 diagramas refeitos |
| O histórico do projeto, P0 no PRD, não existe e ninguém o tinha registrado | `PRJ-06` |

**Decidido no mesmo dia:** a API de integração continua só de leitura no P0 (`GOV-45`), e o histórico do projeto foi autorizado em PR
próprio (`PRJ-06`). **Decisão que preciso de você:** `GOV-46`, sobre o Mockito, que o blueprint lista e nenhum teste usa.

Cada um dos 32 requisitos que ainda não estão conformes tem o que falta, o motivo, a dependência, os testes necessários e a
condição de encerramento em [requisitos em aberto](BLUEPRINT_OPEN_REQUIREMENTS.md).

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.240 testes (2.299 unitários e de arquitetura, 1.941 de integração), 0 falhas, 0 ignorados |
| Interface | `npm run lint`, `npm test`, `npm run e2e` | Lint limpo; 1.821 testes de módulos; navegador com 1.395 aprovados, 233 pulados por não se aplicarem ao tamanho de tela, 0 falhas |
| Passo novo do pipeline | O texto exato do `ci.yml`, nas imagens fixadas, sobre volume novo | Smoke com 65 verificações e 54 de 54 jornadas, em 106 s |
| Diagnóstico de isolamento | O arquivo no `psql`, sobre o banco migrado | Blocos 1 a 7 sem linhas |
| Banco restaurado e migrado do zero | `catalog-fingerprint.sql` | 547 fatos, nenhuma diferença |
| Diagramas | `scripts/render-diagrams.sh --check` | Completos e atualizados |
| Links, nomenclatura e segredos | Conferência de links, `scripts/check-naming.sh`, Gitleaks | Nenhum link novo quebrado; nenhum rótulo cronológico; nenhum segredo nos arquivos alterados |

**Code Review** (achados da minha própria revisão e da leitura dos textos preparados por área):

| Severidade | Achado | Correção |
|---|---|---|
| Média | O bloco do diagnóstico que procura políticas perigosas ignorava uma política sem expressão, porque a comparação com nulo descarta a linha | A ausência passou a contar como defeito, com teste |
| Média | Um runbook citava um teste unitário como prova em PostgreSQL real | Corrigido para o teste de integração |
| Baixa | Dois itens da matriz descreviam mal o que divergia antes | Reescritos depois de comparar com a versão anterior do arquivo |
| Alta | O teste do diagnóstico passava sozinho e falhava no gate completo: 22 falhas. Outras suítes criam funções defeituosas de propósito em schemas de cenário, e o bloco 6 era o único sem a coluna `schema`, pela qual o teste as descarta | O bloco 6 passou a informar o schema. Conferido no gate completo, em que essas suítes rodam antes |
| Baixa | Dois textos diziam que um teste conferia toda variável de runbook; ele confere as dos dois runbooks envolvidos | Reescritos |
| Baixa | O inventário de versões não listava duas bibliotecas do catálogo | Acrescentadas em `versions.lock` |

**Limitações conhecidas:** o passo novo do pipeline foi provado em laboratório, e a primeira execução no GitHub acontece no PR.
Ele roda em desktop. Nada foi provado no PagBank (`EXT-03`).

### Estabilização dos PRs 118 e 119

Pedida em 2026-12-30, porque nenhum dos dois podia ser integrado. Os jobs dos dois foram lidos um a um: todos os testes e
scanners tinham passado, e **não havia conflito com a `main`**.

| PR | O que impedia o merge | O que foi feito |
|---|---|---|
| 118 | O alerta 13 do CodeQL abriu uma conversa, e o ruleset exige conversas resolvidas | A causa foi corrigida no código ([registro](#notificações-do-provedor-de-pagamento-pay-05)). Depois da nova análise, a conversa passou a constar como resolvida |
| 119 | A mesma conversa, repetida, porque a branch contém os commits do 118 | A correção foi trazida por merge |

**Ordem obrigatória: 118 e depois 119.** O responsável integrou o 118 em 2026-12-30 (merge `fe5b28b`) e o 119 em seguida (merge
`6ad266b`), cada um com a mesma árvore do head revisado. O ruleset também exige a branch atualizada, então a `main` foi trazida para o 119 por merge, sem conflito.

O merge do 118 no 119 foi simulado antes num worktree descartável. Três documentos conflitaram em linhas vizinhas
(`ARCHITECTURE.md`, `C4/02-container.md` e `HTTP_SECURITY_CHAINS.md`): ficou o texto corrigido pela auditoria, com a descrição
nova da cadeia de notificações. Nenhum código, migration ou contrato conflitou.

| Verificação do resultado combinado | Resultado |
|---|---|
| `./gradlew clean check --no-build-cache` | 4.255 testes (2.299 unitários e de arquitetura, 1.956 de integração), 0 falhas, 0 ignorados |
| Imagem construída, em volume novo | Smoke aprovado e 54 de 54 jornadas com o Keycloak real |
| Interface | Nenhum arquivo mudou desde a execução registrada abaixo, na auditoria |
| Migrations | Nenhum changeset mudou em relação às duas origens |

### Troca de meio de pagamento (`R-20`, `GOV-43`)

Branch `fix/payment-method-change`, criada a partir da entrega do `PAY-05` (PR 118). Quem tinha um Pix aberto e escolhia o
cartão fazia a plataforma cancelar o Pix **só do nosso lado**. Se ele tivesse acabado de ser pago, ou fosse pago depois, a
organização pagava duas vezes. Agora a plataforma pergunta ao provedor antes, e só cobra de novo se a cobrança anterior
terminou sem dinheiro.

| Garantia pedida | Como ficou |
|---|---|
| 1 e 2. Consultar o provedor e conferir o estado real | Consulta pelo identificador original, sem transação aberta, pelo mesmo caso de uso que confirma qualquer pagamento. Uma por requisição |
| 3. Preservar o identificador original | A cobrança aberta não é tocada pelo pedido de compra |
| 4 e 5. Já paga: concluir a ativação dela | O PRO é ativado pela cobrança original, e a segunda compra recebe `409 payment.plan_already_in_force` |
| 6. Resultado desconhecido bloqueia e vai para a reconciliação | `409 payment.in_progress`. A próxima consulta já está marcada na fila, e um teste a confere |
| 7. Pendente: verificar o cancelamento oficial | O contrato documentado não tem como invalidar um Pix não pago (evidências no [ADR-007](adr/ADR-007-payment-integration-strategy.md), seção 5). Vale a alternativa que você já tinha autorizado: esperar o vencimento confirmado |
| 8. Só liberar com condição segura definida | Recusada, cancelada, ou Pix sem pagamento depois da validade e de dois minutos de margem. "Pendente" sozinho nunca libera |

A regra não fala de Pix no código: vale para qualquer cobrança aberta, e o boleto a herda.

**Os treze cenários obrigatórios** da autorização de estabilização (2026-12-30), em `PaymentMethodChangeIntegrationTest`, com
PostgreSQL real e o provedor simulado. Cinco não tinham prova direta: entraram testes para débito, tempo esgotado e
notificação, e os dois do boleto só podem ser testados quando ele existir.

| Cenário | Resultado provado | Teste |
|---|---|---|
| Pix pendente para crédito | Recusada até o fim do Pix; depois, uma cobrança | `aPixThatStillWaitsIsKeptAndTheOrganizationIsFreeWhenItEnds` |
| Pix pendente para débito | Igual ao crédito | O mesmo, com `DEBIT_CARD` |
| Pix pendente para boleto | — | **Pendente:** entra com o `PAY-12` |
| Boleto pendente para Pix | — | **Pendente:** entra com o `PAY-12`, depois da política de vencimento |
| Cobrança já confirmada | O PRO é ativado pela original; nenhuma cobrança nova | `aPixThatWasJustPaidActivatesThePlanAndTheCardIsNotCharged` |
| Cobrança expirada | Só libera depois da validade e da margem de dois minutos | `aPixPastItsDeadlineGivesWayOnlyAfterTheMargin` |
| Cobrança cancelada | Libera, com uma cobrança só, mesmo em oito pedidos juntos | `aChargeThatTheProviderEndedGivesWayToAnotherMethod`, `changesAfterACancellationMakeOneCharge` |
| Resultado desconhecido | Bloqueia e fica para a reconciliação | `aChargeThatNobodyKnowsAboutBlocksTheChange` |
| Pagamento durante a troca | Vale a confirmação que chegou; nada é cobrado | `aConfirmationThatArrivesDuringTheQuestionWins` |
| Duas abas simultâneas | Nunca duas cobranças que possam ser pagas | `methodsAtOnceNeverLeaveTwoChargesThatCanBePaid`, `changesAgainstConfirmationsActivateOnePeriod` |
| Notificação durante a troca | Não se perde e não confirma nada; a consulta seguinte ativa um período | `aNotificationThatArrivesDuringTheQuestionIsNotLost`, `changesNotificationsAndTheRoutineTogetherActivateOnePeriod` |
| Tempo esgotado no provedor | Na pergunta e na cobrança nova: bloqueia, sem repetir a cobrança | `aProviderThatTimesOutNeverFreesTheOrganization` |
| Reconciliação concorrente | O vencimento é registrado uma vez, com uma cobrança nova | `changesAgainstTheExpirationExpireItOnce` |

**A espera de até cerca de 32 minutos** é explicada na tela de contratação desde o `WEB-09`, com o prazo que a API devolve
(`expiresAt`). Não há como encurtá-la com segurança: a documentação oficial descreve o cancelamento como
devolução de valor pago ou de pré-autorização, e nada para um Pix ainda não pago.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo do backend | `./gradlew clean check --no-build-cache` | 4.216 testes, nenhuma falha, nenhum ignorado (2.298 unitários e de arquitetura, 1.918 de integração) |
| Troca de meio em PostgreSQL real | `PaymentMethodChangeIntegrationTest` | 49 execuções (41 na primeira entrega): cada resposta do provedor, prazo e margem, referência perdida, segunda cobrança anunciada, papel perdido, banco que para depois da consulta, e corridas contra confirmação, vencimento, cancelamento e outra troca |
| Defeitos inseridos de propósito | Vinte e três defeitos, em 36 rodadas (18 em unidade e 18 em PostgreSQL real) | Todos detectados. Um deles revelou um teste que esperava para sempre em vez de falhar: a espera agora tem limite |
| Contrato publicado | `OpenApiContractIntegrationTest`, `OpenApiResponseConformanceIntegrationTest` | Contrato regenerado e igual ao da aplicação. O segundo ainda trazia a regra antiga, com o cartão tomando o lugar do Pix, e foi corrigido |
| Ambiente real em volume novo | `scripts/smoke-test.sh`, `npm run e2e:runtime` | Smoke com 65 verificações e 54 de 54 cenários com o Keycloak real |
| Troca na aplicação em execução | Pix, depois crédito, depois débito, com o provedor simulado | `201`, `409` e `409`; PRO ativado pelo Pix; um só pagamento no histórico |

Tudo com o provedor simulado, que não move dinheiro. A interface não mudou nesta entrega.

**Decisão que preciso de você, antes do boleto (`PAY-12`):** quem gerou um Pix e mudou de ideia espera até cerca de 32
minutos. **No boleto a mesma regra prenderia a organização por dias**, até ele vencer. As saídas são um vencimento curto,
avisar antes de gerar, ou aceitar o risco de pagamento em duplicidade com devolução. Nenhuma foi escolhida.

**Code Review independente** (parecer CONDITIONAL GO; as duas falhas de comportamento foram reproduzidas por teste antes
da correção):

| Severidade | Achado | Correção |
|---|---|---|
| Média | Se o banco parasse de responder depois da consulta ao provedor, a resposta era o `503` genérico, que o catálogo descreve como "nada mudou". A consulta pode ter confirmado o pagamento anterior | Código próprio, `503 payment.purchase_not_decided`, com o texto que manda reler os pagamentos. Provado com o banco parado depois da consulta |
| Média | Uma segunda cobrança do mesmo pagamento, anunciada pelo provedor e ainda sem resposta, não segurava uma compra nova. Era um caminho para pagar duas vezes | Enquanto houver cobrança anunciada e sem resposta que ainda possa trazer dinheiro (24 horas), nenhuma compra começa, qualquer que seja o meio |
| Média | A diretriz de pagamentos e o modelo relacional ainda descreviam o cancelamento só do nosso lado | Reescritos com a regra nova |
| Média | Trocar o provedor da instalação com um pagamento aberto do anterior deixaria a organização sem saída | Pré-condição registrada no `PAY-07` e em [pagamentos](architecture/PAYMENTS.md), seção 4.7, com a consulta que a confere |
| Baixa | Uma cobrança nossa apresentada pelo provedor como de outro pagamento vira `500` na troca | Mantido de propósito: é defeito, nada é cobrado, e esconder seria pior. Documentado no ADR-007 |
| Baixa | Quem opera não via que uma compra tinha feito uma consulta | Uma linha no log e o runbook. A métrica por origem fica com a observabilidade financeira |
| Baixa | Dois textos do catálogo de erros e comentários de seção de teste desencontrados | Corrigidos |
| Baixa | O teste que confere as respostas contra o contrato ainda comprava um cartão por cima de um Pix aberto (achado meu, ao repetir as suítes) | Cenário refeito com a regra nova; passou a exercitar também o plano com prazo |
| Aceito por escrito | A organização pode ser suspensa durante a consulta, e a suspensão não é relida antes de cobrar | O pagamento é válido e o bloqueio continua, que é a regra aprovada para organização suspensa. Registrado em [pagamentos](architecture/PAYMENTS.md), seção 2.5 |

**Limitações conhecidas:** nada foi provado no PagBank (`EXT-03`); a tela que mostra o prazo da cobrança aberta é do
`WEB-09`. Uma troca de meio pode fazer duas chamadas ao provedor na mesma requisição, a consulta e a criação: o limite
de tempo do adaptador real precisa contar com isso.

### Notificações do provedor de pagamento (`PAY-05`)

Branch `feat/payment-notifications`, criada da `main` em `b6a46f5` (merge do PR 117), integrada no PR 118 (`fe5b28b`). Um endereço da aplicação recebe o
que o PagBank avisa sobre as cobranças. **A mensagem não confirma nada:** ela faz a aplicação perguntar ao provedor em
segundos, e só a resposta dele, obtida com a nossa credencial, confirma um pagamento. O desenho:
[pagamentos](architecture/PAYMENTS.md), seção 4.8; o que mudou no backend: [auditoria](BACKEND_AUDIT.md), seção 13.20.
A primeira versão entregue tinha dois defeitos na prova de origem, achados na triagem do alerta do CodeQL e já
corrigidos: estão no fim desta seção, e a tabela abaixo descreve o que vale agora.

**O que ainda não está provado:** nenhuma notificação verdadeira chegou. As mensagens dos testes têm o formato da
documentação oficial, com chave e token gerados na hora. Se a conta usa mesmo o mecanismo que a documentação da API de
Pedidos indica, e quando o provedor repete uma mensagem, só o sandbox responde (`EXT-03`, `EXT-04`).

| O que foi pedido | Onde está |
|---|---|
| Autenticidade da notificação | Um mecanismo oficial em vigor, nomeado na configuração, conferido sobre os bytes que chegaram: o resumo com o token da conta, que a API de Pedidos documenta, ou a assinatura com chave pública. O outro não prova nada; sem escolha, toda notificação é recusada |
| Processamento idempotente, controle de duplicidade e eventos fora de ordem | A tabela guarda a cobrança anunciada, uma linha por cobrança. Mensagens repetidas, ou na ordem errada, terminam na mesma pergunta |
| Validação de referência, valor e moeda; consulta do estado no provedor | Na resposta do provedor, sob trava, como já era. O status e o valor que vêm na mensagem não são nem lidos |
| Não confiar só no conteúdo do webhook | Da mensagem saem dois identificadores. A organização vem da associação que a plataforma gravou, e nunca da mensagem |
| Registro de divergências e auditoria | Os mesmos do `PAY-04` e do `PAY-06`: dinheiro tardio, de outro valor ou de uma segunda cobrança vira divergência, sem ativar nada |
| Retentativas controladas | Uma cobrança anunciada é consultada até haver resposta, com pausa mínima de 15 segundos e no máximo cinco cobranças à espera por pagamento |
| Uma resposta desconhecida não provoca nova cobrança | Nada neste caminho cria cobrança |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | 4.174 testes, 0 falhas, nenhum pulado: 2.285 em `test` e 1.889 em `integrationTest`. Eram 3.982 na `main` |
| Notificações em PostgreSQL real | `PaymentNotificationIntegrationTest` | 48 execuções: a cobrança perdida que volta e ativa o PRO, a mesma mensagem oito vezes ao mesmo tempo, mensagens e rotina simultâneas com um só período, a notificação que chega antes da resposta da criação, a cobrança de outro pagamento, o limite de cobranças à espera |
| O endereço por HTTP real | `PagBankNotificationHttpIntegrationTest` | 18 execuções: aceita quatro tipos de conteúdo com a prova certa; recusa sem prova, com a de outra conta, a de outra mensagem e a do mecanismo que não foi escolhido; a sessão aberta do próprio dono do pagamento, com o token de CSRF, e um token de integração válido não abrem nada; nada mais existe sob `/webhooks`; nome, e-mail e documento do pagador e o token da conta não chegam ao log |
| Origem e leitura da mensagem | `PagBankAuthenticityTest`, `PagBankMessageTest`, `PagBankNotificationControllerTest` | 65 execuções aprovadas |
| Alcance da dispensa de CSRF | `CrossSiteRequestExposureIntegrationTest` | Só o `POST` do provedor é dispensado; sete vizinhos (outro método, outro endereço, a API do navegador) não são atendidos pela cadeia e param no filtro. Reprovado nos 7 casos antes da correção; 5 de 5 mutações detectadas |
| Limite do corpo | `RequestBodyLimitHttpIntegrationTest` | `multipart` acima de 64 KB recusado com `413`; sem `boundary`, `200` na página pública e `401` nas notificações, no lugar do `500` |
| Quem pode chamar o quê | `ModularMonolithArchitectureTest` | Só o adaptador que confere a origem inicia o caso de uso que entra numa organização sem pessoa |
| Privilégio, isolamento e planos | `EffectivePrivilegeInventoryIntegrationTest`, `BusinessTablesIsolationIntegrationTest`, `RuntimeQueryPlansIntegrationTest` | Iguais à lista escrita; nada de outra organização; as duas buscas leem uma linha por índice |
| Mutações | Um defeito por vez em cópias do código e da migration | 102 defeitos introduzidos, 102 detectados. Na primeira rodada, 10 de 80 passaram: cada um ganhou um teste ou deu lugar a um defeito melhor. Depois da correção da prova de origem, mais 27, introduzidos na prova, no endereço e na configuração: 27 detectados |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | Smoke com 65 verificações; 54 de 54 cenários com Keycloak real. Mensagens enviadas à imagem empacotada, com token e chave de laboratório configurados e só o resumo escolhido: `204` com o resumo certo; `401` sem prova, com o resumo de outra mensagem e com uma assinatura válida, que não é a prova em vigor. A mensagem posterior à venda recebe `401` sem prova e `204` com ela. A rotina perguntou 4 segundos depois; `multipart` de 9 MB recusado com `413`; nenhum dado do pagador, token ou chave no log. Escolher a prova sem o token impede a aplicação de subir, com a mensagem que diz o que falta |
| Recuperação | `scripts/operations/recovery-lab.sh` | 111 changesets, catálogo idêntico (547 fatos), 23 tabelas, 40 verificações e 21 recusas esperadas ([runbook](operations/runbooks/database-recovery.md)) |
| Interface | `npm run lint`, `npm run e2e` e `npm run e2e:runtime` | Nenhum código da interface mudou; os testes de navegador mudaram, pela falha descrita no fim desta seção. Lint sem achados; 1.395 aprovados, 233 pulados e 0 falhas; os pulados estão explicados no fim desta seção; 54 de 54 com Keycloak real |

**Decisões que tomei, para o seu aceite:**

1. **A tabela `payment_events`, planejada para guardar cada evento, não foi criada.** A mensagem oficial não traz
   identificador de evento. No lugar dela, `payment_notifications` guarda a cobrança anunciada. Perde-se a contagem de
   mensagens por pagamento; o total está na métrica.
2. **O endereço não consulta o provedor.** Ele anota e responde; quem pergunta é a rotina que já existe, a cada 10 segundos.
3. **Os dois mecanismos de origem foram implementados, e a instalação escolhe um.** A documentação da API de Pedidos indica
   o resumo com o token; a assinatura é de outro produto. O sandbox dirá se a conta segue a documentação.
4. **Uma cobrança perdida passa a ser do pagamento com qualquer resposta que a mostre como dele**, e não só quando está
   paga. Um cartão recusado cuja resposta se perdeu se encerra sozinho e libera a organização.
5. **Uma cobrança anunciada e sem resposta segura o vencimento do Pix por no máximo um dia**, porque o dinheiro pode
   estar nela.
6. **Mais duas funções restritas** devolvem organização e pagamento. Entram na mesma confirmação pendente da emenda ao
   [ADR-013](adr/ADR-013-lookup-function-ownership.md).

**Revisão independente** (leitura de todo o código, da migration, dos testes e dos scripts, e uma reprodução do primeiro
achado): 8 achados e 3 suspeitas. Nenhum caminho para forjar uma confirmação, ativar duas vezes ou ativar sem dinheiro.
Cada um foi conferido no código antes de corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Alta | Um corpo `multipart` escapava do limite de 64 KB: até 10 MB por requisição iam para o disco antes de qualquer conferência, e sem `boundary` a resposta era `500`. **Já estava na `main`, em todo endereço aberto** | O framework não desmonta mais `multipart`, que nada aqui usa. Testes com e sem `boundary` e com o corpo em partes |
| Média | O provedor avisava de uma cobrança que ainda decidia, de um pagamento já encerrado, e ninguém voltava a perguntar | Continua a ser consultada até haver desfecho |
| Média | Uma cobrança anunciada que o provedor não conhece impedia a consulta da que um operador informou, e segurava o Pix para sempre | A do operador é sempre consultada, e o Pix espera no máximo um dia |
| Média | O estorno visto numa consulta só ia para o log depois de a pergunta ser marcada como respondida: uma falha no meio o apagava | O aviso é escrito onde o estorno é encontrado |
| Baixa | Dois comentários diziam que uma notificação recusada nunca é perda | Corrigidos, com os casos em que é |
| Baixa | O fim da última consulta podia apagar a que um aviso acabara de pedir | A consulta cuja hora já chegou não é apagada; teste novo |
| Baixa | Uma cobrança que falha calava as seguintes | Cada pergunta é isolada; a falha aparece no fim |
| Baixa | Comentários defasados sobre o que é público | Corrigidos |
| Suspeita | Qualquer identificador no topo da mensagem era aceito como o do pedido | Só o de um pedido (`ORDE_`) |
| Suspeita | O token da conta, que o `PAY-07` vai precisar, ligava também a prova por resumo | Confirmada depois, na triagem do alerta, e corrigida: a prova é uma escolha à parte da credencial |
| Suspeita | Uma criação respondida com uma cobrança diferente da já conhecida falha | Confirmada e corrigida no `PAY-07`: a segunda cobrança é anotada e perguntada, e bloqueia nova compra até haver resposta ([pagamentos](architecture/PAYMENTS.md), seção 2.7) |

**Limitações conhecidas:**

- **Estorno e contestação não são percebidos sozinhos.** O provedor avisa deles no mesmo endereço, em outro formato, com
  um código que só a API antiga dele abre e sem prova de origem documentada. A mensagem é contada e registrada no log, para
  alguém olhar o painel do provedor, e não tem efeito. Sem prova, a resposta é `401`; como o provedor reage a ela só o
  sandbox mostra.
- Um pagamento confirmado aqui e cancelado no provedor vai para o log e para a métrica, e **nenhum alerta dispara**.
  Proposta, para a sua decisão: um alerta sobre `nexus_payments_checks_total{outcome="contradicted"}`.
- Se a gravação falhar e o provedor não repetir a mensagem, uma cobrança que a plataforma não conhece depende de um
  operador ([runbook](operations/runbooks/payment-without-outcome.md)).
- Atrás de um proxy que não repasse o endereço de origem, requisições de um estranho podem fazer as do provedor serem
  recusadas pelo limite por endereço ([limites](security/RATE_LIMITING.md)).
- Nos primeiros segundos depois de a aplicação subir, a contagem das notificações existe, mas a consulta por período mostra
  zero. O exercício com a imagem mostrou isso, e o runbook passou a dizer onde olhar.
- Continuam abertos o `R-19` e o `R-20`.

**Falha do pipeline no PR 118, corrigida na mesma branch.** Um teste de navegador reprovou uma vez no CI
(`project.spec.js`, o foco depois de remover uma pessoa do projeto), com 1.368 aprovados. Esta entrega não muda a interface:
o defeito estava no teste e já existia na `main`.

| Item | Conteúdo |
|---|---|
| Causa | O teste respondia à pergunta de confirmação enquanto ela ainda abria. O Bootstrap ignora esse clique, e o diálogo ficava na tela. O Playwright espera o botão parar, mas a abertura começa com ele parado: em 137 de 240 aberturas medidas, o botão parecia pronto cerca de 290 ms antes da hora. A tecla Escape se perde do mesmo jeito |
| Efeito para quem usa | Um clique nesse instante é ignorado, e a pergunta continua na tela para ser respondida. É o comportamento documentado do componente, e não mudou |
| Correção | `pressToClose` e `waitUntilOpen` (`tests/e2e/support/dialogs.js`) esperam o diálogo terminar de abrir. Usados nos 40 pontos em que um teste fecha um diálogo logo depois de abri-lo; nenhum teste foi pulado, repetido ou ganhou tempo maior |
| Prova | Com a abertura atrasada de propósito em um segundo, o clique e o Escape antigos falham 5 vezes em 5, com o erro do CI. Com a espera, cada um passa 20 vezes em 20: 5 com o atraso e 15 na velocidade do produto |
| Revisão da correção | A espera observava a animação, e não a abertura. Agora ela ouve o evento `shown.bs.modal`, que o Bootstrap emite quando passa a aceitar a resposta. Não há pausa fixa nem limite de tempo maior |
| Matriz nova | `dialogs.spec.js`: clique, Escape, foco dentro do diálogo e de volta a quem o abriu, com animação e com movimento reduzido. 13 testes em cada projeto; 260 aprovados em dez repetições; sem a espera, 5 dos 13 falham |

**Triagem do alerta 13 do CodeQL ("Disabled Spring CSRF protection"), aberto por este PR.** Foi investigado sem presumir
falso positivo. A análise, com o que mudou, evidências e risco residual:
[cadeias HTTP](security/HTTP_SECURITY_CHAINS.md#55-cadeia-das-notificações-do-provedor-pay-05-2026-12-30), seção 5.5. Nenhuma
regra foi suprimida e o CSRF continua ligado na cadeia do navegador. **Resultado:** a análise do CodeQL sobre o commit corrigido
(`23cc1b9`) terminou com "No new alerts in code changed by this pull request". Depois dela, a conversa do
alerta no PR 118 passou a constar como resolvida (`EXT-07`).

Dois achados são da prova de origem, que o alerta não aponta. O do alcance é do próprio alerta: a primeira análise concluiu
que não havia o que corrigir, e a segunda, pedida pelo responsável, mostrou que havia:

| Severidade | Achado | Correção |
|---|---|---|
| Baixa | **A exceção de CSRF era maior do que o necessário.** Estava desligada em `/webhooks/**` inteiro, quando só um `POST` de um endereço precisa dela. Nada estava exposto, porque o resto era negado; uma rota acrescentada ali por engano nasceria sem a conferência | A cadeia atende só essa operação e mantém o filtro de CSRF, com essa única dispensa. Teste escrito antes, reprovado nos 7 casos no código anterior; 5 de 5 mutações detectadas |
| Alta | **A validação era permissiva:** qualquer dos dois mecanismos servia quando a credencial dele existia. Configurar o token da conta para chamar o provedor passaria a aceitar notificações provadas por ele sem ninguém ter escolhido isso, e a prova mais fraca decidiria | `NEXUS_PAGBANK_NOTIFICATION_PROOF` nomeia o único mecanismo em vigor; o padrão é nenhum. Escolher sem a credencial impede a aplicação de subir. O teste por HTTP configura as duas credenciais e recusa a assinatura válida do mecanismo não escolhido |
| Média | A mensagem posterior à venda recebia `204` sem prova nenhuma. Não mudava pagamento, mas confirmava a um estranho uma mensagem que ninguém conferiu | A prova é conferida antes de qualquer decisão sobre a mensagem. Sem ela, `401` |
| Teste ausente | Nada provava que uma sessão **de verdade** não dá autoridade ao endereço | O teste entra como o dono do pagamento, com o cookie e o token de CSRF dele, confere que essa sessão abre o pagamento e que a mensagem é recusada com `401` |

**Os 233 testes de navegador pulados.** Contados pelo relatório da suíte completa, um a um: **todos rodam no outro
projeto**, e nenhum está pulado por defeito, por estar incompleto ou por falta de ambiente.

| Grupo | Quantos | Quais |
|---|---:|---|
| Duplicados entre projetos | 160 | 158 percorrem várias larguras de tela dentro do projeto desktop, e repetir no telefone daria o mesmo resultado; 2 provam o próprio verificador de acessibilidade, que não depende da tela |
| Exclusão intencional por dispositivo | 73 | 63 de teclado, 7 de arrastar com o mouse e 1 do cabeçalho largo só rodam no desktop; 1 do tamanho do alvo para o dedo e 1 da rolagem lateral das seções só rodam no telefone |
| Ignorados de verdade | 0 | |
| Bloqueados | 0 | |

**O que essa suíte não cobre:** só há Chromium, sem Firefox nem WebKit; o telefone é emulado; faltam as larguras de 320 e
1920 px, o alto contraste forçado, o teclado virtual e um leitor de tela; e os 54 cenários com Keycloak real rodam no
laboratório, e não no CI. As larguras entram na revisão visual; o restante é decisão de homologação (`WEB-12`, `VAL-04`).

**Regra nova de comentários (`GOV-42`).** As diretrizes passaram ao português, e os arquivos do backend, da migration e da
configuração tocados pelas correções foram traduzidos. A migration `payment-notifications.sql` ainda não foi aplicada fora
de laboratório, então pôde mudar; as 106 da `main` não mudaram. Ficam em inglês, para os lotes de tradução, os demais
arquivos deste PR e oito arquivos de teste em que só a linha de importação mudou.

### Histórico de pagamentos (`PAY-10`)

Branch `feat/payment-history`, criada da `main` em `fb1aaa1` (merge do PR 116). O Proprietário passa a ler tudo o que a
organização contratou. É a rota que a tela de contratação (`WEB-09`) vai usar; **ainda não há tela**. O provedor continua
simulado. O desenho: [pagamentos](architecture/PAYMENTS.md), seção 2.6; o que mudou no backend:
[auditoria](BACKEND_AUDIT.md), seção 13.19.

| O que foi pedido | Onde está |
|---|---|
| Somente OWNER | Os outros quatro papéis recebem `403`, sem que nenhum pagamento seja lido |
| Paginação por cursor | De 1 a 100 por página, da mais recente para a mais antiga. O cursor de outra organização ou de outra lista é recusado |
| Situação, meio, valor e data | Valor em centavos inteiros, com a moeda; criação, prazo do Pix e confirmação |
| Identificadores permitidos | Só o nosso, que abre aquele pagamento |
| Sem dados sensíveis | O código Pix, a cobrança no provedor, a chave da compra, o operador e o chamado ficam de fora. Das divergências e dos tratamentos, a role da aplicação só consegue ler as colunas que o Proprietário vê |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | 3.982 testes, 0 falhas, nenhum pulado: 2.172 em `test` e 1.810 em `integrationTest`. Eram 3.941 |
| Histórico em PostgreSQL real | `PaymentHistoryIntegrationTest` | 9 testes: o que houve com o dinheiro de cada pagamento, pagamento em duplicidade, páginas completas com sete pagamentos no mesmo instante, organizações isoladas, nada lido fora da transação da organização |
| Histórico por HTTP e valores da resposta | `PaymentHttpIntegrationTest`, `PaymentPageResponseTest`, `PaymentCursorCodecTest` | Aprovados. O teste de contrato só confere o formato; os valores têm teste próprio |
| Autorização | `AuthorizationBoundaryHttpIntegrationTest` | 372 combinações de rota e chamador, 12 delas da rota nova |
| Privilégio efetivo e isolamento | `EffectivePrivilegeInventoryIntegrationTest`, `BusinessTablesIsolationIntegrationTest` | Treze colunas de leitura, iguais à lista escrita; nada de outra organização |
| Planos de execução | `RuntimeQueryPlansIntegrationTest` | Uma página lê 51 linhas de 500, na primeira e no meio da lista |
| Mutações | Um defeito por vez em cópias do código e da migration | 52 defeitos introduzidos, 52 detectados. Onze só passaram a ser detectados com testes escritos ou corrigidos depois de a execução mostrar a falta |
| Interface | `npm run lint`, `npm test` | Lint sem achados; 1.821 testes aprovados. Nenhum código da interface mudou |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações `PASS` e 54 de 54 cenários. O da compra lê a cobrança confirmada no histórico, e o Administrador é recusado |
| Recuperação | `scripts/operations/recovery-lab.sh` | 106 changesets, catálogo idêntico (533 fatos), 40 verificações `PASS` e 20 recusas pela causa esperada ([runbook](operations/runbooks/database-recovery.md)) |

**Decisões que tomei, para o seu aceite:**

1. **O histórico mostra também o dinheiro que divergiu, o que foi feito dele, as devoluções e as contestações.** É uma
   extensão do pedido, que lista situação, meio, valor, data e identificadores. Sem isso, um Pix pago tarde apareceria só
   como vencido, e um pagamento devolvido, só como confirmado. O custo é a role da aplicação ler treze colunas de duas
   tabelas que antes não lia.
2. **O código Pix não vem na lista.** Para retomar uma cobrança em aberto, a tela lê aquele pagamento.
3. **Abrir o histórico não antecipa a consulta ao provedor.** Só a leitura de um pagamento em aberto faz isso.

**Revisão independente** (leitura do código, da migration, dos testes, do script e dos documentos, mais as consultas num
PostgreSQL temporário): 8 achados, nenhum grave. Cada um foi conferido no código antes de corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | O contrato dizia que divergência é dinheiro que não quitou o pagamento. Num pagamento em duplicidade ele quitou, e não iniciou período: a tela o apresentaria como uma compra válida de 30 dias | Contrato, Javadoc e documentos corrigidos, com um teste do caso |
| Média | O acréscimo ao pedido não estava marcado como extensão | Marcado nos documentos, e é a primeira decisão acima |
| Baixa (3) | Javadoc e comentários falsos ou defasados sobre devoluções, atos do operador e tabelas lidas | Corrigidos |
| Baixa | Uma asserção de isolamento passaria mesmo sem o filtro por organização | Reescrita com pagamentos das duas organizações depois da mesma posição |
| Baixa | As três consultas de uma página não veem o mesmo instante do banco | Aceito e declarado: uma lista não decide nada, e a leitura seguinte corrige |
| Baixa | Uma linha longa demais no script de verificação. À parte, sete trechos de documentos defasados | Corrigidos |

**Limitações conhecidas:** não há filtro por situação ou período, nem total. A hora de uma devolução é a do registro aqui.
Quem lê um pagamento pelo identificador ainda não vê o que houve com o dinheiro dele: isso só está na lista. Continuam
abertos o `R-19` e o `R-20`.

**Uma falha no primeiro pipeline deste PR, que não vinha dele.** Um dos 1.369 testes de navegador (`audit.spec.js`, a
troca do tipo de recurso com um item escolhido) falhou no perfil móvel. Ele esperava a nota do item sumir e lia a lista uma
vez só; a nota some antes de a resposta chegar, e a leitura encontrou a lista vazia. O defeito é do teste e já estava na
`main`; a tela se comporta como deve. Com a resposta atrasada em 400 ms ele falha sempre, nos dois perfis; corrigido, espera
a própria frase e passa no mesmo cenário. As outras leituras desse tipo na suíte foram conferidas e já esperam pela lista.

### Fim do PRO na auditoria (`PAY-06`, decisão D2)

Branch `feat/paid-period-end-audit`, criada da `main` em `6e93829` (merge do PR 115). Quando os 30 dias acabam, a
organização volta ao limite de 5 projetos sem que ninguém faça nada, e a trilha não dizia por quê. Agora diz, uma vez, ao
Proprietário e ao Administrador. **O plano não depende disso:** continua mudando no instante exato, por cálculo. O
desenho: [planos e limites](architecture/ENTITLEMENTS.md), seção 3.3; o que mudou no backend:
[auditoria](BACKEND_AUDIT.md), seção 13.18.

| O que foi pedido | Onde está |
|---|---|
| A expiração é registrada na auditoria (FR-ENT-08, ADR-012, decisão D2) | `subscription.expired`, autor `SYSTEM`, com o identificador do período e nada do pagamento |
| Proteção contra execução concorrente e processamento duplicado (`GOV-40`) | A marca e o evento são gravados na mesma transação, e o comando que marca só encontra o que ainda não foi marcado. Vale com qualquer número de instâncias, sem lock em memória |
| A expiração preserva projetos, dados e histórico (`GOV-38`) | A rotina altera uma coluna, e é a única que a role da aplicação ganhou o direito de alterar em `subscriptions` |
| A trilha conta a história em ordem | Quem contrata de novo antes de a rotina passar tem o fim do período anterior gravado na transação da compra |
| Nada financeiro na auditoria geral | O evento é do período, e não do pagamento |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | 3.941 testes, 0 falhas (2.158 unitários e de arquitetura, 1.783 de integração), em 4 min 26 s; eram 3.905. A primeira execução falhou, e a causa está abaixo |
| Registrar em PostgreSQL real | `PlanExpirationIntegrationTest` | 18 execuções aprovadas: uma vez por período, também com oito rodadas simultâneas; nada para o que está em vigor, é futuro, foi interrompido ou é o FREE; falha da trilha desfaz a marca; isolamento; espera limitada; sem depender da trava de quota |
| A aplicação registra sozinha | `PlanExpirationJobIntegrationTest`, `PlanExpirationJobTest` | O evento aparece sem ninguém pedir, uma falha não para as outras organizações, e o padrão empacotado é ligado, a cada minuto |
| Ordem da trilha numa nova compra | `PaymentConfirmationIntegrationTest`, `DefaultCreatePaymentUseCaseTest` | "Encerrado" antes de "ativado", em transações diferentes |
| Privilégio efetivo e planos de execução | `EffectivePrivilegeInventoryIntegrationTest`, `RuntimeQueryPlansIntegrationTest` | Iguais ao inventário aprovado; a busca entre organizações usa o índice novo |
| Mutações | Um defeito por vez em cópias do código e da migration | 47 de 47 detectadas. Na primeira execução, uma sobreviveu: nenhuma prova cobria quem mais poderia pedir a lista de organizações com plano vencido. A prova foi escrita (`ExpirationListingController`), e a mutação passou a ser detectada |
| Interface | `npm run lint`, `npm test`, `npm run e2e` | Lint sem erros; 1.821 testes de módulos; 1.369 testes de navegador aprovados, 233 ignorados, 0 falhas |
| Rotina na imagem da aplicação | Período criado no banco do Compose, já vencido | Registrado cerca de 21 s depois de criado; um único evento depois de outra rodada; nenhuma falha no log |
| Recuperação | `scripts/operations/recovery-lab.sh` | 40 verificações `PASS` e 20 recusas pela causa esperada; 103 changesets, 532 fatos do catálogo e 22 tabelas idênticos ([evidência](operations/runbooks/database-recovery.md)) |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | Smoke aprovado; 54 de 54 cenários, com o Keycloak real |

**Decisões que tomei, para o seu aceite:**

1. **O evento aparece para o Proprietário e o Administrador**, como a ativação e a interrupção do plano.
2. **A rotina passa a cada minuto.** O atraso de um minuto numa linha do histórico não muda nada para a organização, e a
   consulta é barata. Não há alerta novo: uma rodada que falha já aparece na métrica das rotinas.
3. **Mais uma função restrita devolve identificadores de várias organizações**, só o da organização. Entra na mesma
   confirmação pendente da emenda ao [ADR-013](adr/ADR-013-lookup-function-ownership.md).
4. **Uma organização suspensa também tem o fim do plano registrado**, porque a suspensão não para o prazo (`GOV-14`).

**Revisão independente** (leitura do código, da migration, dos testes, dos scripts e dos documentos, sem executar nada):
12 achados, nenhum bloqueador nem grave. Cada um foi conferido no código antes de corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | "Encerrado" antes de "ativado" não era garantido: a compra registrava o fim no primeiro passo e só depois perguntava se havia PRO em vigor. Um período que acabasse entre os dois ficava sem registro | A compra registra depois da resposta, com o relógio lido de novo. A ordem é cobrada por teste e por mutação |
| Média | Nenhum teste distinguia o relógio do momento do início da transação | Teste com um período que acaba com a transação já aberta |
| Média | A constraint foi descrita como garantia de que nenhum fim é registrado antes de acontecer. Ela só recusa uma marca anterior ao fim do período, e não confere o relógio | Textos corrigidos na migration, nos documentos e no modelo de ameaças, com o residual declarado |
| Média | Sete documentos e o diagrama do modelo ainda descreviam o comportamento anterior | Corrigidos, e o diagrama foi gerado de novo |
| Baixa | A espera por um período que outra transação segura não tinha limite próprio nem classificação | Limite de 5 s e erro transitório, como na trava de quota |
| Baixa | Faltavam testes do padrão empacotado, da rotina contra a trava de quota e da rotina contra a interrupção por um operador | Os três foram escritos |
| Baixa | "Até um minuto depois" aparecia como limite, e é o normal | Textos corrigidos, com o que pode atrasar mais |
| Baixa | O instante do evento, dois comentários da migration, um Javadoc fora do lugar e uma frase ambígua | Corrigidos |

**A primeira execução do gate falhou, em dois testes do `PAY-06` que já existiam.** A consulta do que está vencido devolve
no máximo 100 pagamentos, e o banco é o mesmo para todas as classes de teste: as cobranças que outros testes deixaram em
aberto encheram a lista e esconderam a do teste. O produto está certo, e o limite é de propósito; frágil era o teste, que
falharia mais cedo ou mais tarde em qualquer branch. A base desses testes agora esvazia a lista antes de cada um. Prova:
com 100 sobras criadas de propósito, 5 de 6 execuções falham sem a correção e nenhuma falha com ela.

**Limitações conhecidas:** um período que acabou antes desta entrega entra na trilha na primeira rodada, com a data desse
registro; se houve outra compra depois, "encerrado" aparece depois de "ativado". Voltar a uma versão anterior da aplicação
depois do primeiro registro quebra a página de auditoria dessa organização, porque a versão anterior não conhece a ação: é o
mesmo limite declarado no `PAY-04`. Continuam abertos o `R-19` e o `R-20`.

### Tratamento operacional dos pagamentos (`PAY-06`)

Branch `feat/payment-operational-treatment`, criada da `main` em `d78cb9c` (merge do PR 114). O que a plataforma não
resolve sozinha passa a ter um procedimento auditado: um operador apura no painel do provedor e registra aqui o que foi
feito. **Nenhum ato move dinheiro, confirma um pagamento ou ativa o PRO.** Não há tela nem rota nova. O único provedor
continua simulado. O desenho: [pagamentos](architecture/PAYMENTS.md), seção 4.6; o procedimento:
[runbook](operations/runbooks/payment-treatment.md); o que mudou no backend: [auditoria](BACKEND_AUDIT.md), seção 13.17.

| O que foi pedido | Onde está |
|---|---|
| Estorno e chargeback: procedimento operacional auditado no P0, sem movimentar dinheiro real | `record_payment_reversal`: o pagamento continua confirmado, porque foi, e o período do PRO que ele comprou é interrompido na hora. Projetos e dados ficam; a organização volta ao limite do FREE |
| Pagamento tardio: alertar e encaminhar para tratamento operacional | `NexusPaymentDivergenceUntreated` acende quando a divergência é gravada e só apaga quando alguém registra o que fez do dinheiro |
| Pagamento duplicado: encaminhar para procedimento de devolução | A divergência entra na lista do operador, que devolve no provedor e registra. O plano em vigor, que é de outro pagamento, não é tocado |
| Cartão cuja resposta se perdeu (limite declarado na primeira parte) | O operador informa a cobrança achada, e a aplicação pergunta ao provedor sobre ela; ou declara que não houve cobrança, e a organização volta a poder contratar |
| Privilégios mínimos, sem superusuário, operador identificado (`GOV-35`) | Duas roles próprias, separadas das de suspensão de organizações. Quem age é o login da sessão, nunca um argumento. A role só consegue gravar `CANCELED` num pagamento e `SUSPENDED` num período |
| Nada financeiro na auditoria geral | Os quatro eventos financeiros novos são gravados e nunca devolvidos. Só `subscription.suspended` aparece, sem o motivo |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | 3.905 testes, 0 falhas, 0 ignorados: 2.144 unitários e de arquitetura, 1.761 de integração. Eram 3.837 na entrega anterior do backend |
| Tratar em PostgreSQL real, pelos blocos do próprio runbook | `PaymentTreatmentIntegrationTest` | 39 execuções aprovadas: cada ato e cada recusa, atomicidade com a auditoria, grupos separados, nenhum acesso direto às tabelas, cinco corridas entre operadores, confirmação e criação de projetos |
| Privilégio efetivo de cada role e função | `EffectivePrivilegeInventoryIntegrationTest`, `OperatorAccessCatalogIntegrationTest` | Iguais ao inventário aprovado |
| Banco que já existe | PostgreSQL provisionado e migrado pela `main`, depois atualizado com o bloco do [runbook](operations/runbooks/migration-failure.md) | O job para antes de alterar qualquer coisa enquanto faltam as duas roles; com elas, aplica os 14 changesets (100 no total). O catálogo fica igual ao de um banco criado do zero: 527 linhas, nenhuma diferença. Medido antes da revisão, que depois só mudou o corpo de uma função e um limite de espera |
| Alertas | `promtool test rules` | 27 cenários, 14 alertas |
| Tempo real dos alertas | `scripts/observability-alerts-demo.sh treatment` | Duas medições, a segunda com o código final. Consultas que falham: 21 s e 29 s (esperado 5 a 75). Divergência sem tratamento: 24 s e 21 s (até 75), e apagou 16 s e 15 s depois do tratamento |
| Mutações | Um defeito por vez em cópias do código e da migration | 75 defeitos introduzidos, 75 detectados. Cinco só passaram a ser detectados com testes escritos depois de a execução mostrar a falta |
| Interface | `npm run lint`, `npm test`, `npm run e2e` | Lint sem achados; 1.820 testes de módulos; navegador com 1.367 aprovados, 233 ignorados e 2 falhas na suíte completa. As duas eram o mesmo teste, no desktop e no telefone: ele conta as ações do filtro da auditoria, que ganhou uma. Corrigida a contagem, as 81 execuções da página passaram |
| Recuperação | `scripts/operations/recovery-lab.sh` | 39 verificações aprovadas no banco restaurado, duas novas, e 19 recusas pela causa esperada, uma nova: restore que perdeu o evento de auditoria de um tratamento ([runbook](operations/runbooks/database-recovery.md)) |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações do smoke test e 54 de 54 cenários de navegador com o Keycloak. A consulta de divergências do [runbook](operations/runbooks/payment-without-outcome.md) foi executada à parte e mostrou só a não tratada |

**Decisões que tomei, para o seu aceite:**

1. **Dois PRs pequenos.** Este traz o tratamento; o próximo traz a auditoria automática do fim do PRO. O `PAY-06` só termina
   com os dois.
2. **Tratar pagamentos e suspender organizações são autorizações separadas.** A mesma pessoa pode ter as duas, dadas uma
   a uma.
3. **`subscription.suspended` aparece para o Proprietário e o Administrador** como "A equipe que opera o Nexus interrompeu
   o plano PRO", sem dizer por quê. O motivo é financeiro, e o Administrador não vê nada financeiro.
4. **Mais uma função restrita que lista linhas de várias organizações**, que a aplicação não executa. Entra na mesma
   confirmação pendente da emenda ao [ADR-013](adr/ADR-013-lookup-function-ownership.md).
5. **O Pix encerrado sem pagamento é consultado ao menos uma vez por hora durante as 24 horas.** Antes a espera dobrava.
   São cerca de 25 consultas por Pix não pago, em vez de seis; em troca, o dinheiro tardio aparece em até uma hora.

**Continuam em aberto, e são suas** ([ADR-012](adr/ADR-012-subscription-expiration-and-reversals.md)): se um período
interrompido pode voltar, e se uma contestação deve impedir nova contratação. Hoje a resposta é não, para as duas.

**Defeitos encontrados antes da entrega, por mim:** os runbooks não diziam o formato do identificador do operador, e o
cadastro era recusado; os títulos de dois painéis do Grafana saíam cortados; e um teste dependia da ordem física das linhas no
banco. O laboratório de recuperação achou um erro de SQL na verificação nova, e mostrou que quatro dos seus controles
aceitavam uma verificação quebrada como se fosse uma recusa: agora toda recusa exige a sua causa. As mutações mostraram
ainda cinco regras sem teste; o código estava certo, e as cinco ganharam um. As duas que mais importam: dois operadores
que tratam divergências do mesmo pagamento ao mesmo tempo, sem que ninguém o encerre, e a contestação de um pagamento
antigo, que não pode interromper o PRO comprado depois.

**Revisão independente** (leitura do código, da migration, dos alertas, dos scripts e dos documentos, sem executar nada):
14 achados e três detalhes, nenhum bloqueador nem grave. Não achou forma de um operador confirmar um pagamento, iniciar um plano ou agir
em outra organização. Cada achado foi conferido no código antes de corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | Um dos changesets alterava uma tabela existente sem limite de espera pela trava: a migração poderia esperar para sempre por uma sessão aberta | Limite de 5 s, como nos demais |
| Média | Dinheiro que só aparece depois da última pergunta não tinha como ser registrado, e o runbook dizia que ele viraria divergência | O operador informa de novo a cobrança que o pagamento já tem, e a aplicação pergunta outra vez. O provedor continua decidindo. Um pagamento em aberto que o provedor nunca resolve segue sem saída por aqui, agora declarado |
| Média | O alerta das consultas que falham não veria um Pix encerrado cuja resposta nunca pôde ser aplicada: as consultas ficavam a mais de três horas uma da outra | A espera passou a ter o teto de uma hora também depois do encerramento |
| Baixa | O runbook mandava avisar a organização de que podia contratar mesmo quando nada tinha mudado para ela, e não dizia o que fazer de uma cobrança em análise que depois é recusada | Textos corrigidos |
| Baixa | A consulta de diagnóstico misturava divergências já tratadas e lia valores com o superusuário | Mostra só as não tratadas, sem valores, e aponta para as consultas do operador |
| Baixa | Dois textos diziam que o Proprietário vê a devolução no próprio pagamento, e ele não vê | Corrigidos; o limite está declarado em [pagamentos](architecture/PAYMENTS.md), seção 4.7 |
| Baixa | Informar uma cobrança e encerrar antes da resposta deixa o cliente sem o PRO e com dinheiro a devolver | Aviso no runbook. Nada se perde: vira divergência, e há teste |
| Baixa | Uma linha da tabela de esperas, dois Javadocs, uma contagem e um link | Corrigidos |

**Limitações conhecidas:** o painel do provedor não foi exercitado, porque depende da conta de homologação (`EXT-03`). A
plataforma não avisa a organização de que o plano foi interrompido; o runbook manda avisar o Proprietário. Uma devolução feita
no provedor e não registrada aqui não é percebida. Continuam abertos o `R-19` e o `R-20`.

### Reconciliação dos pagamentos sem desfecho (`PAY-06`, primeira parte)

Branch `feat/payment-reconciliation`, criada da `main` em `b59798d` (merge do PR 112). Uma contratação passa a chegar
ao desfecho sozinha: uma rotina da própria aplicação pergunta ao provedor por todo pagamento que ainda pode mudar.
Até aqui, confirmar existia e nada confirmava. O único provedor continua simulado e nenhum dinheiro se move. O desenho:
[pagamentos](architecture/PAYMENTS.md), seção 4; o que mudou no backend: [auditoria](BACKEND_AUDIT.md), seção 13.16.

| O que foi pedido | Onde está |
|---|---|
| Resultado desconhecido resolvido por consulta | Todo pagamento sem desfecho é perguntado de novo, com espera crescente de 1 minuto até 1 hora, sem limite de tentativas |
| Uma resposta desconhecida não provoca nova cobrança | A rotina só consulta: nenhum caminho dela cria cobrança. Um cartão sem resposta continua a ocupar o lugar da contratação em aberto e nunca é encerrado pelo tempo |
| Agendador mínimo, sem RabbitMQ | `@Scheduled` na própria aplicação, a cada 10 segundos, até 20 pagamentos por rodada |
| Proteção contra execução concorrente e processamento duplicado | No banco, e não em memória: quem vai perguntar remarca a próxima pergunta antes de chamar o provedor. Doze trabalhadores sobre o mesmo pagamento fazem uma pergunta e uma ativação |
| Não depender de consulta por referência interna | O PagBank não a oferece. Sem a referência da cobrança, um Pix expira pelo relógio (ninguém recebeu o código) e um cartão espera uma pessoa, chamada pelo alerta |
| Pix vencido libera a organização | Dois minutos depois da validade, se o provedor ainda o mostra sem pagamento |
| Pagamento tardio | O Pix encerrado continua sendo consultado por 24 horas; o dinheiro achado vira divergência e não ativa nada |
| Quem está com a página aberta | Consultar o pagamento antecipa a pergunta da rotina, com pausa mínima de 15 segundos. O navegador continua sem poder confirmar nada |
| Alertar | Dois alertas, um para pagamento sem desfecho e outro para rotina parada, com [runbook](operations/runbooks/payment-without-outcome.md) executado no laboratório |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **3.837 testes, 0 falhas, 0 ignorados** (eram 3.729): 2.119 unitários e de arquitetura, 1.718 de integração com PostgreSQL real; formatação e SBOM no mesmo comando |
| Reconciliar em PostgreSQL real | `PaymentReconciliationIntegrationTest`, `PaymentReconciliationJobIntegrationTest`, `OverduePaymentsGaugeIntegrationTest` (hoje `PaymentsAwaitingAttentionGaugesIntegrationTest`) | 22 + 2 + 2 execuções aprovadas: duas instâncias sobre a mesma fila, queda no meio, pagamento que não pode ser lido, Pix vencido, dinheiro tardio, cartão nunca encerrado pelo tempo, isolamento |
| Custo das consultas da rotina | `RuntimeQueryPlansIntegrationTest` | Com 300 consultas vencidas, a rodada lê as 20 que devolve; a contagem do alerta lê só os pagamentos em aberto |
| Alertas | `promtool test rules` | 23 cenários, 12 alertas |
| Tempo real dos alertas | `scripts/observability-alerts-demo.sh payments` | Rodado duas vezes. Pagamento sem desfecho: disparou em 323 s e 340 s (esperado 300 a 350). Rotina parada: 620 s e 622 s (esperado 570 a 660). Os dois apagaram depois da recuperação, e o pagamento foi confirmado sem ninguém tocar nele |
| Mutações | Um defeito por vez em cópias do código, da migration e das regras de arquitetura | **78 de 78 detectadas.** Duas passaram na primeira volta, apontadas para uma suíte que não era a dona da regra; repetidas na certa, foram detectadas. O tamanho da rodada, que só o PostgreSQL conferia, ganhou também um teste unitário |
| Recuperação | `scripts/operations/recovery-lab.sh` | 37 verificações aprovadas no banco restaurado e 18 recusas pela causa esperada, uma nova: restore que perdeu a próxima consulta de um pagamento ([runbook](operations/runbooks/database-recovery.md)) |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações do smoke test e **54 cenários** com a aplicação e o Keycloak reais, 0 falhas. O cenário novo contrata, espera a aplicação descobrir o pagamento e vê o PRO na página do plano |

**Decisões que tomei, para o seu aceite:**

1. **O `PAY-06` são duas entregas.** Esta encontra e resolve o que pode ser resolvido sozinho. A segunda traz o que
   precisa de uma pessoa: divergência, devolução, chargeback e o cartão sem referência, com registro auditável.
2. **Uma função restrita que lista pagamentos de várias organizações** (emenda ao
   [ADR-013](adr/ADR-013-lookup-function-ownership.md)). A rotina precisa saber quais têm trabalho. A função devolve só
   identificadores, e ler ou mudar o pagamento continua exigindo a organização dele, sob RLS.
3. **Um contexto de organização sem pessoa**, só para a rotina. Duas regras de arquitetura quebram o build se outra parte do
   sistema o pedir ou chamar a rotina.
4. **Dois minutos de margem** antes de dar um Pix como não pago, e **24 horas** procurando dinheiro tardio.

**Defeitos encontrados antes da entrega, por mim:** o laboratório de recuperação subia a aplicação com a rotina ligada, e
ela remarcaria as consultas do banco que ainda seria comparado com o backup; o laboratório de alertas falhava no último
passo por um defeito do próprio roteiro; e a métrica de pagamentos sem desfecho virava `NaN` num teste porque o objeto
medido era recolhido da memória. Os três foram corrigidos.

**Revisão independente** (leitura do código, da migration, dos alertas, dos scripts e dos documentos, sem executar
nada): 11 achados, nenhum bloqueador e nenhum que cobre ou ative duas vezes, perca dinheiro ou quebre o isolamento.
Cada um foi conferido no código, ou medido, antes de corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | Antecipar a pergunta era cortesia, mas uma falha nela tirava de quem consultou a resposta que já existia | A falha vira um `WARN`, e a resposta sai. Medido com a fila trancada: `200` em 8 s. O runbook passou a dizer que, nesse caso, contratar é recusado com `503` |
| Média | Um pagamento que não pudesse ser lido voltava em primeiro lugar a cada rodada. Vinte deles parariam a fila de todos, com a rotina contada como saudável | É adiado por um minuto em outra transação, provado em PostgreSQL real |
| Média | O runbook lia dinheiro que não confere como "o provedor ainda não decidiu" | Causa, consulta de divergências e a orientação de não pedir novo pagamento foram acrescentadas |
| Média | A regra de arquitetura fechava o contexto sem pessoa, mas um controller podia chamar a rotina, que o obtém | A rotina é citada pelo nome e só o agendador pode chamá-la, com três violações de prova |
| Baixa | Falha repetida ao aplicar a resposta não tem alerta próprio | Limite declarado. Resolvido pelo [tratamento operacional](#tratamento-operacional-dos-pagamentos-pay-06), com alerta próprio |
| Baixa | O painel mostrava `0` com o banco sem responder | **Reproduzido** no Grafana. Passou a mostrar "Sem resposta" |
| Baixa | Dois links e uma tabela quebrados, uma contagem de alertas antiga, um Javadoc que ficou falso e quatro textos que prometiam mais que o código sobre duas instâncias | Corrigidos |

**Limitações conhecidas desta parte:** um cartão cuja resposta de criação se perdeu continua bloqueando a organização e
mantém o alerta aceso, e uma divergência deixa só um `WARN` e o evento de auditoria. As duas foram resolvidas pelo
[tratamento operacional](#tratamento-operacional-dos-pagamentos-pay-06). As perguntas de uma rodada são feitas em
sequência, então um provedor lento atrasa a fila de todos. Nada foi provado no PagBank (`EXT-03`). Continuam abertos o
`R-19` e o `R-20`.

### Confirmação do pagamento e ativação do PRO (`PAY-04`)

Branch `feat/payment-confirmation`, criada da `main` em `a0a4372` (merge do PR 111). O sistema sabe confirmar um
pagamento e ativar o PRO, tudo ou nada. **Nada dispara essa confirmação ainda**, de propósito: a notificação do
provedor é o `PAY-05` e a reconciliação é o `PAY-06`. O único provedor continua simulado e nenhum dinheiro se
move. O desenho: [pagamentos](architecture/PAYMENTS.md), seção 3; o que mudou no backend:
[auditoria](BACKEND_AUDIT.md), seção 13.15.

| O que foi pedido | Onde está |
|---|---|
| Confirmação, período PRO e auditoria atômicos | Uma transação só. Uma falha depois de cada passo desfaz os três, e o pagamento volta a poder ser confirmado |
| Várias confirmações simultâneas, uma ativação | Doze ao mesmo tempo, cinco rodadas: um período, um evento de confirmação, um de ativação. Além dos locks, o banco recusa um segundo período para o mesmo pagamento |
| Nenhuma transação aberta durante a chamada ao provedor | Provado com o provedor parado e mais confirmações do que conexões. Além disso, a porta do provedor recusa uma chamada feita com transação aberta |
| Os 30 dias começam na confirmação válida | Início do período igual à hora da confirmação, lida do banco depois dos locks |
| Pagamento duplicado | Confirmado, sem segundo período, com a divergência para devolver |
| Pagamento tardio, de outro valor ou de outra moeda | Nada é ativado; a divergência fica gravada uma vez, com aviso no log. O alerta e o runbook entram com o `PAY-06` |
| Organização suspensa | Recebe o período e continua suspensa |
| Nada financeiro na auditoria geral | Proprietário e Administrador veem que o plano foi ativado, sem nada que leve ao pagamento; os demais eventos continuam fora da consulta |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **3.729 testes, 0 falhas, 0 ignorados** (eram 3.621): 2.043 unitários e de arquitetura, 1.686 de integração com PostgreSQL real |
| Confirmação em PostgreSQL real | `PaymentConfirmationIntegrationTest` (48) | Concorrência, rollback dos dois desfechos, provedor lento, corrida contra a troca de meio, uma compra e a criação de um projeto, dinheiro tardio e divergente, isolamento |
| Regras do período no banco | `PaidPeriodPersistenceIntegrationTest` (8) | Um por pagamento, da mesma organização, nunca sem pagamento e nunca sem fim |
| Autor da trilha | `AuditTrailIntegrationTest`, `AuditHttpIntegrationTest` | `SYSTEM` só sem identidade; operador sem identificador recusado; a aplicação não escolhe o autor |
| Interface | `npm run lint && npm test` e `npm run e2e` | Lint limpo; 1.819 testes de módulos (eram 1.817); 1.368 testes de navegador aprovados (eram 1.366), 0 falhas, 232 ignorados |
| Mutações | 48 defeitos introduzidos de propósito, um de cada vez, por script, em cópias isoladas | **48 de 48 detectados**, no código já corrigido pela revisão. Na primeira rodada, de 43, três passaram e mostraram testes que faltavam: o nível do aviso de divergência, uma gravação que não encontra a versão lida e a leitura do pagamento sem lock. Foram escritos |
| Recuperação | `scripts/operations/recovery-lab.sh` | 36 verificações aprovadas no banco restaurado e 17 recusas pela causa esperada, duas novas: pagamento confirmado sem período e período sem pagamento confirmado ([runbook](operations/runbooks/database-recovery.md)) |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações do smoke test e **54 cenários** com a aplicação e o Keycloak reais, 0 falhas. Nenhum confirma um pagamento, porque nada na aplicação em execução o faz ainda |

**Decisões que tomei, para o seu aceite:**

1. **A trilha tem um autor novo, a plataforma** (`SYSTEM`). Ninguém da organização confirma um pagamento. Quem decide
   é o banco, pela ausência de identidade; a aplicação não tem permissão para escolher.
2. **O Administrador vê que o plano foi ativado**, sem valor, meio ou identificador do pagamento (FR-ENT-08). Tudo o
   que é financeiro continua só do Proprietário.
3. **O vencimento do PRO na trilha** (decisão D2) fica proposto para o `PAY-06`: o vencimento é calculado, não
   agendado, e só uma rotina periódica pode registrá-lo.
4. **A confirmação não tem rota**, nem para o Proprietário. Quem espera o pagamento consulta a situação; quem pergunta
   ao provedor é a plataforma.

**Defeitos encontrados antes da entrega, por mim:** um teste conferia que havia "WARN" em algum lugar do log, o que
não provava o nível do aviso de divergência; outro dizia cobrir a falha da trilha e só exercitava a da ativação; e um
documento dizia que um recuo do relógio do banco seria recusado, quando o código mostra o contrário. Os três foram
corrigidos.

**Revisão independente** (leitura do código, das migrations, dos scripts e dos documentos, sem executar nada): 18
achados, nenhum bloqueador e nenhum defeito no caminho da confirmação. Cada um foi conferido no código antes de
corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | A migration do período travava `subscriptions` antes de `payments`, o contrário da contratação. Aplicada com uma compra em andamento, as duas se bloqueariam | **Reproduzido** num PostgreSQL descartável: a compra foi derrubada por deadlock. Com `payments` travada primeiro, as duas terminam. A ordem ficou escrita na migration e nas guidelines |
| Média | A migration da trilha dizia segurar o lock "por um instante", e na verdade lia a trilha inteira com ele, parando toda operação auditada | As regras são criadas sem conferir o passado e conferidas em outro changeset, com um lock que deixa ler e gravar eventos. Um teste cobra que nenhuma constraint fique sem conferência |
| Média | "Nunca chamar dentro de uma transação" era só um comentário | A porta do provedor recusa, para criar e para consultar; provado na unidade e em PostgreSQL real |
| Média | Faltavam cenários: projeto que espera a confirmação; Pix trocado depois da resposta do provedor; rollback do pagamento duplicado; pagamento ainda `CREATED`; histórico de cada desfecho | Escritos, todos determinísticos |
| Baixa | O verificador de recuperação não veria um período PRO se os pagamentos tivessem sumido, nem havia controle negativo para um PRO não pago | A pergunta é feita mesmo sem pagamentos, e o laboratório prova a recusa |
| Baixa | Quem for disparar a confirmação não tem como criar o contexto: hoje só o `access` cria um, e só para membro ativo de organização não suspensa. E um desfecho contraditório não deixa rastro | Registrados como obrigação do item 50 do plano (`PAY-05`, `PAY-06`) |
| Baixa | Um recuo do relógio do banco depois de uma ativação esconderia o período | Registrado como limite conhecido |
| Baixa | O texto do aviso de divergência era falso para o pagamento duplicado; o contrato da ativação decidia algo ainda em aberto (estorno e nova compra) | Corrigidos |
| Baixa | Sete imprecisões em documentos, entre elas a ordem das conferências no diagrama de sequência e o autor dos eventos da contratação | Corrigidas |

**Defeito de teste encontrado na validação:** um cenário do ambiente real saía da página de passagem antes de ela
terminar de redirecionar, e falhava às vezes. Vinha das páginas de erro (`WEB-10`), não desta entrega; passou a
esperar a chegada, com o mesmo auxiliar do login.

**Limitações conhecidas:** nada dispara a confirmação, e nada foi provado no PagBank (`EXT-03`). Uma divergência deixa
um `WARN`, sem alerta nem runbook até o `PAY-06`. Devolver dinheiro é procedimento, feito por uma pessoa. Continuam
abertos o `R-19` e o `R-20`.

### Criação de cobranças com provedor simulado (`PAY-03`)

Integrada na `main` em 2026-12-29, no PR 111 (merge `a0a4372`). Os números abaixo são os da entrega.

Branch `feat/payment-creation`, criada da `main` em `a87438c` (merge do PR 110). O Proprietário contrata o PRO e
consulta a cobrança pela API. **Nenhum dinheiro se move:** o único provedor é simulado. O plano não muda até a
confirmação existir (`PAY-04`), e não há página (`WEB-09`). O desenho:
[pagamentos](architecture/PAYMENTS.md), seção 2; o que mudou no backend:
[auditoria](BACKEND_AUDIT.md), seção 13.14.

| O que foi pedido | Onde está |
|---|---|
| Aprovação, recusa, cancelamento, resposta desconhecida, timeout, indisponibilidade | Um cenário configurável do provedor simulado para cada um, com a resposta de criação e a de consulta |
| Expiração | O provedor simulado cancela uma cobrança pendente que passou do prazo, como o real. Encerrar a cobrança aqui é da reconciliação (`PAY-06`) |
| Duplicidade | A mesma chave é a mesma cobrança; a mesma organização tem uma em aberto. Provado com oito envios simultâneos, dois Proprietários e dois meios ao mesmo tempo |
| Confirmação concorrente | Uma contratação que espera a confirmação de outra encontra o PRO em vigor e desiste, sem chamar o provedor. A confirmação da própria cobrança por duas vias é do `PAY-04` |
| O provedor simulado nunca em produção por acidente | Sem provedor por padrão; a aplicação não sobe com o simulado em endereço público; aviso a cada subida; o provedor fica gravado na cobrança |
| Preço calculado pelo servidor | Lido do catálogo sob o lock do plano. Um valor enviado é ignorado; qualquer outro campo é recusado |
| Nenhuma transação aberta durante a chamada | Três passos; provado com o provedor parado e mais contratações do que conexões |
| Resposta desconhecida não gera nova cobrança | Fica `PROCESSING` e bloqueia outra até ser resolvida |
| Nada financeiro na auditoria geral | Os eventos são gravados e a consulta geral não os devolve, para nenhum papel |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **3.621 testes, 0 falhas, 0 ignorados** (eram 3.376): 1.995 unitários e de arquitetura, 1.626 de integração com PostgreSQL real |
| Contratação em PostgreSQL real | `PaymentCreationIntegrationTest` (26) | Os três passos, concorrência, corrida contra a confirmação, rollback, provedor lento |
| Contratação por HTTP | `PaymentHttpIntegrationTest` (12) | Respostas, valor adulterado, cartão recusado e fora do log, papéis, isolamento, suspensão, sessão e CSRF |
| Autorização | `AuthorizationBoundaryHttpIntegrationTest` | 360 combinações: 30 rotas da API do navegador por 12 chamadores (eram 336) |
| Mutações | 82 defeitos introduzidos de propósito, um de cada vez, por script, em cópias isoladas | **82 de 82 detectados**, no código já corrigido pela revisão. Na primeira rodada, de 78, cinco passaram: dois tinham sido apontados para a suíte errada; um mostrou uma condição redundante, retirada; dois mostraram testes que faltavam (a situação da cobrança ainda sem resposta e a medição do provedor), escritos |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações do smoke test e **54 cenários** com a aplicação e o Keycloak reais, 0 falhas; três novos, da contratação |
| Recusa do provedor simulado, na imagem real | A mesma imagem com `NEXUS_PUBLIC_BASE_URL` de um domínio público | Não sobe, e diz por quê |
| Log da aplicação depois da jornada | Busca pelo código do Pix e pela referência da cobrança | O código, nenhuma vez. A referência, uma vez, de propósito, ao lado do identificador do pagamento |

**Defeito encontrado antes da entrega, por mim.** Os eventos de pagamento apareceriam na trilha de auditoria
geral, que o Administrador lê, contra a decisão do responsável. Dois testes provaram o vazamento antes da
correção; o filtro está na instrução SQL e decide pelo tipo do recurso, então um evento novo também fica de fora.

**Revisão independente** (leitura do código e dos documentos, sem executar nada): nenhum achado bloqueador ou
alto. Cada um foi conferido no código antes de corrigir.

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | Se a resposta do provedor não pudesse ser gravada, a referência da cobrança se perdia. Sem ela não há como perguntar ao provedor, e a organização ficaria bloqueada | Corrigido, com testes escritos antes: a referência vai para o log assim que chega, antes da gravação; um defeito do adapter também avisa, com o identificador do pagamento |
| Média | Um Pix vencido continua sendo devolvido, e o contrato dizia "que ainda pode ser pago" | Contrato, código e documento corrigidos; o comportamento ganhou teste. Encerrar o Pix é do `PAY-06`, porque só o provedor sabe se ele foi pago no último segundo |
| Média | Trocar de meio cancela o Pix sem perguntar se ele acabou de ser pago | Registrado como risco `R-20` e no ADR-007, seção 5, com proposta para o `PAY-06`. Não implementado: depende da consulta que o `PAY-06` traz e da decisão do responsável |
| Baixa | Sem provedor, a repetição de uma chave já usada dizia "nada foi cobrado" | A mensagem agora fala só desta requisição |
| Baixa | O evento do Pix cancelado era gravado antes do pagamento novo, fora da ordem de locks do ADR-006 | Os dois eventos passaram para o fim da transação |
| Baixa | Dois textos prometiam mais do que o código ou o teste faz | Corrigidos |
| Baixa | Quatro contagens de testes desatualizadas, duas delas de entregas anteriores | Corrigidas a partir de execuções reais |

**Limitações conhecidas:** nada foi provado no PagBank (`EXT-03`). Uma cobrança cuja resposta se perdeu bloqueia a
organização até a notificação (`PAY-05`) ou a reconciliação (`PAY-06`) existirem. Um Pix vencido e não pago também
continua em aberto até lá. O risco `R-19` (falha no instante do `COMMIT` respondida como "nada foi alterado")
continua aberto; aqui a `Idempotency-Key` protege quem repete com a mesma chave.

### Persistência de pagamentos (`PAY-02`)

Integrada na `main` em 2026-12-29, no PR 110 (merge `a87438c`). Os números abaixo são os da entrega.

Branch `feat/payment-persistence`, criada da `main` em `99c8b14` (merge do PR 109). Um pagamento passa a ser
gravado antes de qualquer provedor ser chamado, com o que só o banco pode garantir transformado em
constraint. **Nada aqui cobra:** não há caso de uso, rota nem chamada ao provedor. O desenho:
[pagamentos](architecture/PAYMENTS.md); o que mudou no backend: [auditoria](BACKEND_AUDIT.md), seção 13.13.

| O que foi pedido | Onde está |
|---|---|
| Identificadores internos e referência do provedor | UUID v4 gerado no servidor; referência única por provedor, aprendida uma vez e nunca trocada |
| Idempotência persistida | Único `(tenant_id, idempotency_key)`, com o SHA-256 do plano e do meio. A chave e a impressão são as mesmas classes da criação de organizações, agora em `shared` |
| Cobrança aberta por organização | Único parcial sobre os três estados em aberto, qualquer que seja o meio |
| Constraints | Uma para cada invariante do domínio; um teste compara no banco os 49 pares de estados |
| Versionamento | Comparação e troca pela versão lida; o banco move a versão |
| RLS e grants mínimos | Três tabelas com `ENABLE` + `FORCE`; a role da aplicação não apaga nada e não altera o que foi comprado |
| Histórico de estados | Escrito por trigger, na transação da mudança; só acréscimo |
| Auditoria | **Parcial, de propósito:** o histórico existe; os eventos da trilha, que dizem quem pediu, nascem com o caso de uso (`PAY-03`) |
| Índices necessários | Os três únicos e as chaves primárias. O da listagem vem com o `PAY-10`, que é quem lista |
| Preservar `ISO-04`, `ISO-05` e `AUD-02` | Inventário de privilégios, cenários adversariais e planos medidos estendidos às três tabelas |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **3.376 testes, 0 falhas, 0 ignorados** (eram 3.318): 1.814 unitários e de arquitetura, 1.562 de integração com PostgreSQL real |
| Persistência | `PaymentStoreIntegrationTest` (41) | Ciclo do Pix e dos cartões, corridas reais entre criações, confirmações e uma criação que espera a confirmação de outra, constraints, privilégios, histórico e divergências |
| Mutações | 107 defeitos introduzidos de propósito na migration, no repositório e nos value objects, um de cada vez, por script | **107 de 107 detectados.** Uma mutação a mais era equivalente (retirar o `REVOKE` de uma função não a abre: o projeto já revoga por padrão) e foi trocada por uma que abre de fato |
| Migração sobre banco com dados | O job do Compose sobre um volume com 4 organizações, 14 projetos, 38 tarefas e 111 eventos de auditoria | 6 changesets aplicados (72 → 78); as oito contagens conferidas iguais antes e depois; as três tabelas com RLS forçado e da role de migrations |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações do smoke test e 51 cenários de navegador contra a aplicação e o Keycloak reais, 0 falhas. Nenhum deles toca pagamentos, que não têm rota: provam que o restante segue inteiro com o schema novo |
| Backup e restauração | `scripts/operations/recovery-lab.sh`, estendido aos pagamentos | Aprovado: 34 verificações no banco restaurado, cinco novas; 15 recusas pela causa esperada, uma nova (restore que perdeu parte do histórico de um pagamento) ([runbook](operations/runbooks/database-recovery.md)) |

**Defeito que já estava na `main`, em teste.** Dois limites do `RuntimeQueryPlansIntegrationTest` passavam ou
falhavam conforme a ordem em que as suítes rodavam no banco compartilhado: no dataset, uma organização tinha
um quarto de todas as memberships, e ler a tabela inteira era um plano sensato. O pipeline podia ficar
vermelho sem defeito no produto. O dataset foi corrigido em commit próprio; nenhum limite foi afrouxado
([garantia de isolamento](architecture/ISOLATION_ASSURANCE.md), seção 3).

**Revisão independente** (leitura da árvore antes do commit por um agente sem acesso às conclusões de quem
implementou; cada achado foi conferido no código antes de corrigir). Nenhum bloqueador; 11 achados, todos
tratados:

| Severidade | Achado | Tratamento |
|---|---|---|
| Alta | Uma criação que espera a confirmação de outra é gravada em seguida, e o contrato não avisava: quem acabou de pagar poderia ser cobrado de novo | O contrato da porta obriga a ler o período vigente depois de gravar, na mesma transação. Um teste fixa a espera, com confirmação e com desistência |
| Alta | O histórico, que ninguém corrige, aceitaria uma mudança que o domínio proíbe, como confirmar um pagamento que nunca passou pelo provedor | O trigger recusa as transições que não existem; um teste compara o banco com o domínio nos 49 pares |
| Alta | "Uma cobrança em aberto" só era provado em `CREATED`; um índice que incluísse `CONFIRMED`, e impedisse toda renovação, passaria | Testes nos três estados em aberto, e a liberação provada também depois de `CONFIRMED` |
| Média | Comentários da migration diziam mais do que o código faz (quem audita, quando a confirmação é datada) | Corrigidos antes do registro do changeset, que depois disso é imutável |
| Baixa | A espera por lock estourada virava erro interno | Classificada como falha transitória (`503`), como nas outras tabelas, com teste |
| Baixa | O contrato de alteração não dizia uma mudança por estado, nem como gravar um Copia e Cola que chega tarde | Escrito, com teste do segundo caso |
| Baixa | A busca pelo nosso identificador, sem contexto de organização, não teria índice | Fica com o `PAY-05`, que é quem busca; anotado no desenho e no plano |
| Baixa | A migration do `ENT-01` prometia para o `PAY-02` a coluna que liga o período ao pagamento | Fica com o `PAY-04`, que é quem ativa; anotado |
| Baixa | Duas chaves estrangeiras sem índice e sem justificativa | Justificadas: memberships e planos não são apagados nem trocam de chave |
| Baixa | A chave de idempotência do provedor era descrita como fato | Descrita como derivada do identificador do pagamento, a provar em sandbox |
| Baixa | A asserção do `TRUNCATE` aceitaria a recusa de outra tabela | Exige o nome da tabela |

**Limitações conhecidas:** nada foi provado no provedor (`EXT-03`). A regra "ler o período depois de gravar" é
do chamador, e só vira comportamento observável no `PAY-03`. A retenção definitiva dos registros financeiros
continua pendente antes de produção (`GOV-39`).

### Preço no catálogo e domínio de pagamentos (`PAY-01`)

Integrado na `main` em 2026-12-29, no PR 109 (merge `99c8b14`). Os números abaixo são os da entrega.

Branch `feat/payment-domain`, criada da `main` em `e61637e` (merge do PR 108). Abre os pagamentos por três
partes que não dependem do sandbox do provedor: o contrato oficial reconferido (`PAY-00`, documental), o
preço no catálogo do backend e o domínio da cobrança. **Nada aqui cobra:** não há tabela de pagamentos, rota
nem chamada ao provedor. O contrato: [ADR-007](adr/ADR-007-payment-integration-strategy.md); as regras:
[domínio](product/DOMAIN_RULES.md), seção 4, e
[máquina de estados](architecture/data/state-machines.md), seção 2; o que mudou no backend:
[auditoria](BACKEND_AUDIT.md), seção 13.12.

| O que faltava | Onde está |
|---|---|
| Contrato do provedor (`PAY-00`) | Documentação oficial relida em 2026-12-29. O ADR-007 separa o que é fato, o que é inferência e o que não foi localizado. **Corrigido:** repetir a criação de uma cobrança só é possível dentro da requisição original, porque o documento do pagador e o cartão não são guardados. As provas em sandbox continuam pendentes (`EXT-03`) |
| Preço decidido pelo servidor | `plans` guarda 4.990 centavos, `BRL` e 30 dias para o PRO. O banco recusa um plano pago sem as três condições e um plano grátis com qualquer uma delas; um plano grátis não tem preço, em vez de ter preço zero |
| Dinheiro sem ponto flutuante | `Money`: centavos inteiros, sempre positivos, com a moeda fazendo parte do valor |
| Estados e transições (`GOV-05`) | `PaymentStatus`: sete estados, quatro terminais, uma tabela só |
| Regras da cobrança | `Payment`: só o Pix espera o pagador e só o Pix expira; cartão sem resultado nunca é encerrado pelo tempo nem por desistência; a confirmação exige o nosso identificador, a referência, o valor e a moeda exatos |
| Dinheiro que não cabe na cobrança (`GOV-39`) | `Settlement`: pagamento tardio, valor diferente e segunda cobrança do mesmo pagamento viram divergência, sem mudar o estado e sem ativar nada |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **3.318 testes, 0 falhas, 0 ignorados** (eram 3.101): 1.801 unitários e de arquitetura, 1.517 de integração com PostgreSQL real |
| Máquina de estados | `PaymentRulesTest` (198 testes) | Os 49 pares contra uma cópia independente da tabela, e todo destino que um chamador pode pedir, no Pix e em cada cartão |
| Catálogo | `PlanCatalogIntegrationTest` (15), `GlobalTableCatalogIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` | Preço gravado igual ao da interface; as constraints recusam cada combinação incompleta; a role da aplicação lê as colunas novas e não escreve nenhuma |
| Mutações | 54 defeitos introduzidos de propósito (42 no domínio, 12 no catálogo e na migration), um de cada vez, por script | **54 de 54 detectadas** |
| Migração sobre banco com dados | Job de migração sobre o ambiente do laboratório, com organizações, projetos e assinaturas | Aplicada; as contagens de organizações, projetos e assinaturas são as mesmas antes e depois, e `plans` continua com RLS habilitado e forçado |
| Migração com a tabela ocupada | Outra transação segurando `plans` durante o job | O job desiste por limite de espera de 5 s, com código de erro, nada alterado e nada registrado; repetido depois, aplica |
| Ambiente real em volume novo | Imagens construídas desta árvore, `scripts/smoke-test.sh` e `npm run e2e:runtime` | 64 verificações do smoke test e **51 cenários de navegador aprovados**; nenhum erro no log da aplicação |
| Interface | `npm run lint` e `npm test` | Sem achados; 1.817 testes em 71 arquivos. Só um comentário mudou na interface, então `npm run e2e` não foi repetido aqui: roda no pipeline do PR |

**Revisão independente** (leitura da árvore antes do commit por um agente sem acesso às conclusões de quem
implementou; cada achado foi conferido no código e nos documentos antes de corrigir). Nenhum bloqueador; 11
achados, todos tratados:

| Severidade | Achado | Tratamento |
|---|---|---|
| Alta | O prazo do Pix era o pedido, e nunca o devolvido pelo provedor. Com um prazo maior lá, a organização seria liberada com o primeiro QR Code ainda pagável | `awaitPayer` recebe o prazo do provedor, que substitui o pedido |
| Alta | Dinheiro de uma segunda cobrança do mesmo pagamento só gerava exceção, e o recebimento se perderia no rollback | Divergência própria (`ANOTHER_CHARGE`), em qualquer estado. O motivo do pagamento duplicado entra com o `PAY-04`, que é quem sabe do período vigente; está anotado para a tabela do `PAY-02` |
| Alta | Um só método cancelava por desistência e por verificação: um cartão com resultado desconhecido podia ser cancelado a pedido, liberando outra cobrança | Dois métodos: `giveUp`, só para um Pix que espera o pagador, e `cancelVerified`, para o que o provedor mostra |
| Média | Uma observação atrasada sobre um pagamento encerrado lançava erro, contra o que os documentos prometem: quem acabou de pagar receberia `409` | Absorvida sem efeito. A recusa ou o cancelamento de um pagamento confirmado continua recusado, porque é uma reversão |
| Média | O nosso identificador não era conferido, e todas as cobranças custam o mesmo | `ReceivedMoney` traz o identificador que o provedor mostra, e a confirmação o compara |
| Média | O mesmo dinheiro divergente volta a cada consulta, e o motivo podia mudar | Identidade da divergência definida (pagamento, referência, valor e moeda; fica o primeiro motivo); o `PAY-02` a transforma em constraint |
| Média | A tabela do ADR-007 mandava um cartão para `AWAITING_PAYMENT`, estado que ele não tem | Linha corrigida: cartão vai a `PROCESSING` |
| Baixa | Confirmar um pagamento ainda em `CREATED` é recusado, e o texto prometia cobrir todos os casos | Precondição escrita no contrato do método |
| Baixa | O documento dizia que o teste percorria todos os destinos, e ele só percorria os do Pix | Teste estendido aos dois cartões |
| Baixa | A migration esperaria pela tabela sem limite, com a quota de projetos na fila atrás dela | Limite de 5 s, provado no laboratório, e regra para as próximas migrations |
| Baixa | Dois links do checklist apontavam para esta seção antes de ela existir | Resolvido |

**Para o aceite do responsável:** (1) as transições de pagamento, agora implementadas (`GOV-05`); (2) um
cartão cuja resposta se perdeu mantém a organização sem poder iniciar outra cobrança até a notificação
chegar ou alguém conferir no painel do provedor. É o preço de nunca cobrar duas vezes; (3) um Pix cuja
resposta se perdeu libera a organização sozinho, depois da validade e de uma margem, a fixar no `PAY-06`.

**Limitações conhecidas:** nada foi provado no provedor (`EXT-03`): a repetição da criação com a mesma chave,
o prazo devolvido e os estados de cartão são leitura da documentação; pagamento com valor diferente numa
cobrança ainda aberta deixa a organização bloqueada até o tratamento operacional, a definir com o runbook
(`PAY-04`, `PAY-06`).

### Páginas de erro (`WEB-10`, segunda parte)

Integrada na `main` em 2026-12-29, no PR 108 (merge `e61637e`). Os números abaixo são os da entrega.

Branch `feat/web-error-pages`, criada da `main` em `bfebc70` (merge do PR 107). O login que não termina, o
endereço que não existe e a aplicação que não pode atender deixavam a pessoa diante de um documento JSON.
Agora cada um tem uma página, enviada como corpo da mesma recusa: **o formato é negociado; status,
cabeçalhos da falha, cookies, log e métrica, não.** As APIs e os endereços operacionais continuam só em
JSON. O desenho: [interface web](architecture/WEB_FRONTEND.md), seção 3.10; a regra de escolha:
[catálogo de erros](api/ERROR_CATALOG.md), seção 1; o que mudou no backend:
[auditoria](BACKEND_AUDIT.md), seção 13.11. Nenhuma migration, permissão, rota ou dependência nova, e
nenhuma mudança no contrato OpenAPI. Código em `8284680`, commit a que os números abaixo se referem; a
documentação e as capturas vêm no commit seguinte. Com esta entrega o `WEB-10` fica completo para revisão.

| O que faltava | Onde está |
|---|---|
| Falha no retorno do login | "Não foi possível concluir a entrada": as causas comuns, sem dizer qual foi, e um login novo. Vale também para a sessão que venceu ao pedir a entrada |
| Endereço que não existe | "Página não encontrada", com o caminho para o início. O status continua `401` para quem não tem sessão: a aplicação não diz a um visitante quais endereços existem |
| Indisponibilidade | "O Nexus não conseguiu atender agora", para `429` e `5xx`, com o `Retry-After` de sempre. Não depende de script nem de estilo para ser lida |
| Erros compreensíveis | As duas últimas situações mostram o código de suporte, o mesmo identificador que está no log |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **3.101 testes, 0 falhas, 0 ignorados** (eram 2.984): 1.594 unitários e de arquitetura, 1.507 de integração com PostgreSQL real |
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.817 testes em 71 arquivos**, 0 falhas, 0 ignorados (sem mudança: as páginas não têm script) |
| Build de produção | `npm run build` | `dist/` com quinze documentos: as doze páginas com endereço e as três de erro |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **1.366 aprovados, 232 pulados, 0 falhas** (eram 1.323 e 209) |
| Navegador contra o ambiente real | Imagens construídas da árvore de `8284680`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **51 aprovados** (eram 49) |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **64 verificações aprovadas** (eram 62): duas pedem um endereço como um navegador e conferem a página da recusa |
| Limite de pedidos esgotado de verdade | Pressão contínua sobre `/home` e o navegador aberto no mesmo endereço | `429` com `Retry-After`, a página, e o código de suporte igual ao `X-Correlation-Id` da resposta. Com os arquivos de estilo também recusados, o texto e os links continuam legíveis |
| Mutações | 54 defeitos introduzidos de propósito (40 no backend, 14 nos documentos), um de cada vez, por script, em cópias da árvore | **54 de 54 detectadas** |
| Larguras | `responsive.spec.js` e leitura das telas | Sem rolagem horizontal da página em 1440, 1366, 1024, 768, 390 e 360 px |
| Acessibilidade | axe em cada página, percurso por teclado | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. Leitor de tela não foi usado |
| Capturas | Script contra o ambiente real, com as imagens de `8284680` | Três novas. As demais não foram refeitas: nenhuma tela existente mudou ([origem de cada uma](assets/screenshots/README.md)) |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json`, `package-lock.json` e lockfiles do backend inalterados |

**Dois defeitos que já existiam, corrigidos aqui.** (1) A recusa do firewall HTTP (endereço com `//` ou `;`)
e a do limite de corpo (`413`) acontecem antes de qualquer cadeia de segurança e saíam sem nenhum cabeçalho
de segurança, em JSON inclusive. (2) O log de uma recusa do firewall registrava sempre `method=GET`,
qualquer que fosse o método, porque o container refaz o pedido ao desenhar o erro.

**Revisão independente** (leitura da árvore antes do commit por um agente sem acesso às conclusões de quem
implementou; cada achado foi conferido no código antes de corrigir). Nenhum bloqueador e nenhum achado
alto; 9 achados, 7 corrigidos e 2 mantidos com o motivo:

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | O `413` do limite de corpo continuava sem cabeçalhos de segurança: a correção cobria só a recusa do firewall | Os cabeçalhos entram onde a resposta de erro começa, nos dois caminhos, e não em cada filtro; o teste confere cada um deles, uma única vez |
| Média | Um `POST` ou `DELETE` recusado pelo firewall recebia a página, porque o container o apresenta como `GET` | O método é lido do pedido original (`OriginalRequest`); quatro métodos cobertos |
| Média | "Tentar novamente" e o link "Ir para o conteúdo" da página de indisponibilidade descartavam o que vem depois do `#`, que num convite é o próprio convite | A página pede para atualizar, o que preserva o endereço, e é a única sem o link de pular. Um cenário confere o endereço inteiro depois de recarregar |
| Baixa | O texto da falha de login não cobria o provedor fora do ar, a sessão encerrada nem quem já estava com sessão | Texto refeito, e a segunda saída leva ao início, onde quem tem sessão continua com ela |
| Baixa | Dois testes não provavam o que o nome dizia | Reforçados; as mutações correspondentes são detectadas |
| Baixa | Comentários que a mudança tornou falsos | Reescritos |
| Baixa | Uma biblioteca HTTP antiga do Java pede HTML sem que o programador saiba, e fora das APIs recebe a página | Documentado e fixado em teste: o status não muda, e nas APIs a resposta é JSON |
| Informativo | Um endereço que o container recusa antes da aplicação (`%2F`, cabeçalhos acima de 8 KB) responde JSON também a quem navega | Mantido: nesse ponto a aplicação ainda não recebeu o pedido. Está nas limitações |
| Informativo | Os comentários do HTML vão na página enviada | Mantido, como em todas as páginas: o repositório é público e nenhum traz segredo |

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) o status não muda para o navegador:
um endereço desconhecido continua `401` para quem não tem sessão; (2) o `429` no retorno do login mostra a
página de indisponibilidade, e não a de falha: o pedido foi recusado antes de ser processado e ainda vale;
(3) o motivo da recusa nunca é escrito na página; (4) a página de endereço inexistente não mostra código de
suporte, porque um endereço errado não é caso de suporte.

**Limitações conhecidas:** com a aplicação fora do ar por completo não há página do Nexus, porque quem
responde é o navegador ou, numa implantação, o proxy à frente dela; os endereços recusados pelo container
respondem JSON; a tela de erro do próprio Keycloak não tem a identidade visual do Nexus; só o Chromium é
exercitado; leitor de tela e alto contraste não foram verificados (`WEB-11`); os testes contra o ambiente
real rodam localmente, e não no pipeline (`WEB-12`).

### Auditoria e configurações (`WEB-10`, primeira parte)

Branch `feat/web-audit-and-settings`, criada da `main` em `4180841` (merge do PR 106). Duas páginas novas,
`/audit?organization=<id>` e `/settings?organization=<id>`, sobre a consulta do `AUD-03` e a leitura e a
alteração de nome do `ORG-03`, sem nenhuma mudança nelas. O desenho, o que cada papel encontra e o que a
trilha não permite mostrar: [interface web](architecture/WEB_FRONTEND.md), seções 3.8 e 3.9. No backend, duas
entradas no catálogo de páginas ([auditoria](BACKEND_AUDIT.md), seção 13.11). Nenhuma migration, permissão,
rota da API ou dependência nova. Código em `5bc6e68`; a documentação e as capturas vêm no commit seguinte.
Integrada na `main` em 2026-12-29, no PR 107 (merge `bfebc70`). Os números abaixo são os da entrega.

O `WEB-10` sai em dois PRs. Este não conclui o item: as páginas próprias para a falha no retorno do login, o
endereço que não existe e a indisponibilidade ficam para o segundo.

| O que foi pedido | Onde está |
|---|---|
| Histórico paginado | Vinte e cinco eventos por página, do mais recente ao mais antigo, pelo cursor da API |
| Filtros | Recurso, ação e período; ficam no endereço da página e só valem quando a pessoa os aplica |
| Ator atual, data e horário, recurso e ação | Uma frase por evento, com o nome atual de quem agiu, o item, a data com a hora e, numa troca de papel, os dois papéis |
| Apresentação compreensível dos eventos | Nenhum código na tela; cada evento leva ao projeto, quando identifica um, e ao histórico do seu item |
| Nenhum dado financeiro na auditoria geral | A trilha não tem nenhum hoje, e um tipo de evento que a interface não conhece é dito desconhecido, sem o código |
| Dados da organização | Nome, identificador, situação, papel de quem lê e o código usado pelas integrações |
| Alteração de nome | Só para o proprietário; muda em todos os lugares da página sem recarregar |
| Tratamento de concorrência | Num `412`, o que foi digitado fica, o nome atual é mostrado e só um segundo envio, decidido pela pessoa, o substitui |
| Restrições conforme papel | Os dois endereços só aparecem para proprietário e administrador; os demais leem de quem é a página, e nenhum pedido sai |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **2.984 testes** (1.507 unitários e de arquitetura, 1.477 de integração), 0 falhas, 0 ignorados (eram 2.964). Os 20 a mais são da entrega das duas páginas: endereço, política, cache e endereços parecidos recusados |
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.817 testes em 71 arquivos**, 0 falhas, 0 ignorados (eram 1.700 em 64) |
| Build de produção | `npm run build` | `dist/` com doze páginas (`audit` e `settings` são as novas) |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **1.323 aprovados, 209 pulados, 0 falhas** (eram 1.162 e 186). `audit.spec.js` tem 40 cenários por projeto e `settings.spec.js`, 30 |
| Navegador contra o ambiente real | Imagens construídas da árvore de `5bc6e68`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **49 aprovados** (eram 42). Cinco são da jornada nova: o nome alterado em duas abas (a segunda recebe `412` e só salva num segundo envio), as duas alterações na trilha sem o nome nelas, filtros, período e páginas respondidos pela aplicação, o que cada papel encontra; os outros dois, as duas páginas devolvendo à entrada quem não tem sessão |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **62 verificações aprovadas**, nenhuma falha (eram 58) |
| Mutações da interface | 69, aplicadas uma a uma por script, em cópias da árvore | **69 de 69 detectadas.** A primeira rodada detectou 66: uma das três mostrou uma verificação que faltava num teste, corrigida; as outras duas estavam mal apontadas (uma retirava mais do que dizia, a outra rodava a suíte errada). Rodadas antes do último ajuste do texto do aviso de conflito, que não muda comportamento; as suítes de módulos, de navegador e do ambiente real rodaram depois dele |
| Larguras | `responsive.spec.js` e leitura das telas | Sem rolagem horizontal da página em 1440, 1366, 1024, 768, 390 e 360 px. No telefone a linha de seções rola dentro de si, com a seção aberta à vista |
| Acessibilidade | axe em cada estado das páginas | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. Leitor de tela não foi usado |
| Capturas | Jornada automatizada contra o ambiente real, com as imagens de `5bc6e68` | Três novas; 22 refeitas, porque a navegação ganhou duas seções, o aviso da landing mudou ou o estado de validação foi corrigido; 9 iguais pixel a pixel e 6 em que só mudaram datas ou a ordem das pessoas foram mantidas ([origem de cada uma](assets/screenshots/README.md)) |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Revisão independente** (leitura da árvore antes do commit por um agente sem acesso às conclusões de quem
implementou; cada achado foi conferido no código antes de corrigir). Nenhum bloqueador e nenhum achado
alto; 1 médio e 8 baixos, todos corrigidos:

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | O cenário "o papel mudou no intervalo" simulava um `412` que o backend não dá: a permissão é julgada antes da versão, e a resposta é `403`. A tela tinha um texto só para esse caso, praticamente inalcançável, e a documentação repetia o engano | O texto saiu do código; o cenário usa a resposta real e confere o que foi digitado, o botão e o papel; documentação corrigida |
| Baixa | "Ver todos os eventos" esvaziava os filtros e deixava a mensagem de erro num campo vazio | Os dois caminhos que limpam os filtros limpam também os erros; cenário novo |
| Baixa | O campo do nome cortava em silêncio um nome colado com espaços a mais, e contava diferente da criação de organização | Sem `maxlength`; o limite é dito no campo, com a contagem do backend |
| Baixa | O aviso de conflito dizia para refazer a mudança, e o diálogo logo abaixo dizia que ela continuava no campo | Texto próprio, que aponta para o que o diálogo mostra |
| Baixa | A nota do item era reescrita a cada página e a mensagem de um filtro podia ser anunciada duas vezes por leitor de tela | A nota só é escrita quando muda, com cenário que conta as escritas; o formulário sai da região anunciada |
| Baixa | Um cenário esperava um tempo fixo e passaria mesmo sem o cancelamento | Espera o pedido abandonado ser cancelado |
| Baixa | Dois títulos de teste prometiam mais do que conferiam | Um conferia só que havia um alerta e agora lê o texto; o outro conta os avisos |
| Baixa | A jornada real não provava o fim do período | Um período que terminou ontem não pode trazer o que a própria jornada criou |
| Baixa | Três comentários da landing diziam que a tela de tarefas não existe | Reescritos |

**Defeito herdado do `WEB-05`, corrigido aqui:** o tema dos campos apagava a borda e o espaço que indicam um
campo recusado, em todos os formulários do produto. Só o texto e um ícone pequeno diziam qual campo estava
errado, e no prazo de uma tarefa o ícone cobria o botão do calendário. A borda voltou, também com o campo em
foco, e o ícone tem espaço próprio.

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) os filtros são aplicados por um
botão, porque uma data digitada passa por outras no caminho; (2) os dias do período são os de quem consulta,
no fuso dessa pessoa, com o último dia incluído; (3) não há filtro por autor, porque a API não tem um; (4) as
configurações abrem só para proprietário e administrador, como no PRD, e os demais papéis encontram nome e
identificador na visão geral; (5) projetos, tarefas e convites aparecem pelo final do identificador, e a tela
diz por quê; (6) o dashboard ganhou o link para o histórico completo; (7) os links no fim de um cartão têm
agora 44 px de altura no toque, em todas as páginas.

**Limitações conhecidas:** não há filtro por autor nem busca por nome, e a trilha não é exportada; quem perde
a administração com as configurações abertas deixa de ver o botão e a seção, e os dados, que todo papel pode
ler, ficam na tela até a página ser recarregada; o campo de nome de um projeto e o de título de uma tarefa,
anteriores a esta entrega, ainda cortam em silêncio um texto colado acima do limite (fica para o `WEB-11`); só o
Chromium é exercitado; leitor de tela e alto contraste não foram verificados (`WEB-11`); os testes contra o
ambiente real rodam localmente, e não no pipeline (`WEB-12`).

### Plano e consumo (`WEB-08`)

Branch `feat/web-plan-and-usage`, criada da `main` em `44292ab` (merge do PR 105). Página nova,
`/plan?organization=<id>`, sobre as duas rotas de consulta do `ENT-05`, sem nenhuma alteração nelas. O
desenho, o que cada papel encontra e de onde vêm os números da oferta:
[interface web](architecture/WEB_FRONTEND.md), seção 3.7. No backend, uma entrada no catálogo de páginas
e um teste que compara os limites apresentados com os gravados ([auditoria](BACKEND_AUDIT.md), seção
13.10). Nenhuma migration, permissão, rota da API ou dependência nova. Código em `6e7ade6` e `f757135`
(correções da revisão), commit a que os números abaixo se referem; a documentação e as capturas vêm no
commit seguinte. Integrada na `main` em 2026-12-29, no PR 106 (merge `4180841`). Os números abaixo são
os da entrega.

| O que foi pedido | Onde está |
|---|---|
| Plano atual e vigência | Cartão "Plano em vigor": FREE sem prazo; PRO com início e fim, com a hora |
| Limite contratado, utilização e vagas disponíveis | Cartão "Consumo": três números da mesma resposta e um medidor |
| Situação acima do limite | O excesso escrito, que nada foi apagado e o que devolve as criações |
| Comparação FREE × PRO | Tabela com projetos ativos, preço, pagamento, validade e fim do período, com o plano em vigor marcado |
| Acesso à contratação para o proprietário | O lugar dela: o proprietário lê que ela cabe ao seu papel, e os demais, quem contrata. Todos leem que ela ainda não está disponível. O caminho para o checkout é do `WEB-09` |

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **2.964 testes** (1.507 unitários e de arquitetura, 1.457 de integração), 0 falhas, 0 ignorados (eram 2.953). Dez dos onze a mais são da entrega da página (endereço, política, cache e endereços parecidos recusados); o outro compara os limites da interface com o catálogo |
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.700 testes em 64 arquivos**, 0 falhas, 0 ignorados (eram 1.620 em 59) |
| Build de produção | `npm run build` | `dist/` com dez páginas (`plan` é a nova) |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **1.162 aprovados, 186 pulados, 0 falhas** (eram 1.097 e 171). `plan.spec.js` tem 26 cenários por projeto: FREE com vaga, no limite e acima dele; PRO com o período; os cinco papéis; as duas respostas que discordam; cada falha com a sua nova tentativa; organização suspensa, alheia e sessão encerrada |
| Navegador contra o ambiente real | Imagens construídas da árvore do commit `f757135`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **42 aprovados** (eram 38). Três são da jornada do plano: a proprietária lê o limite devolvido pela aplicação e um consumo que acompanha a criação e o arquivamento de projetos; quem é Membro, sem participar de nenhum projeto, lê os números da organização inteira; e o consumo volta a zero quando a jornada arquiva o que criou. O quarto confere que quem abre `/plan` sem sessão vai para a página de entrada. A recusa do sexto projeto já era provada na jornada de projetos |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **58 verificações aprovadas**, nenhuma falha (eram 56) |
| Mutações da interface | 64, aplicadas uma a uma por script, em cópias da árvore | **64 de 64 detectadas.** A primeira rodada, sobre `6e7ade6`, detectou 55 de 57: uma das duas mostrou uma lacuna num teste, corrigida; a outra, uma verificação redundante, removida do código |
| Larguras | `responsive.spec.js` e leitura das telas | Sem rolagem horizontal da página em 1440, 1366, 1024, 768, 390 e 360 px. Em 360 px nenhuma palavra da comparação quebra ao meio |
| Acessibilidade | axe em cada estado da página | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. Leitor de tela não foi usado |
| Capturas | Jornada automatizada contra o ambiente real, com as imagens do commit `f757135` | Duas novas (o plano para a proprietária e, no telefone, para quem é Membro); vinte e três refeitas, porque a navegação ganhou "Plano", o cartão de uso ganhou um link ou o aviso da landing mudou; seis idênticas pixel a pixel às versionadas, mantidas; cinco das tarefas em que só mudaram datas ou a ordem das pessoas, também mantidas. Fora da jornada: a referência do Design System foi comparada entre a `main` e esta branch e só difere no quadro do indicador animado; as três de estados de componentes não foram repetidas |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Revisão independente** (leitura de `6e7ade6` por um agente sem acesso às conclusões de quem
implementou; cada achado foi conferido no código antes de corrigir). Nenhum bloqueador e nenhum achado
alto; 2 médios, 7 baixos e 4 de documentação, corrigidos em `f757135` e no commit desta documentação:

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | Só o proprietário lia que a contratação ainda não existe. Os outros quatro papéis liam "quem contrata é o Proprietário" e iriam pedir a ele o que ninguém pode fazer | O aviso vale para todos os papéis |
| Média | O nome da organização acima do título não quebrava sem espaço: um nome longo alargava a página do plano e também as de membros, projetos e projeto, que já estavam na `main` | O texto quebra. A varredura de larguras usa agora o nome mais longo que o produto aceita (150 letras, sem espaço), e falha nas quatro páginas sem a correção |
| Baixa | O selo "Em vigor" saía em maiúsculas, com o estilo dos rótulos de tabela | Corrigido; o cenário lê o texto como desenhado |
| Baixa | Uma falha sem código de suporte pedia que a pessoa informasse o código de suporte | O texto só menciona o código quando há um na tela |
| Baixa | Uma resposta de consumo sem dizer se o limite foi ultrapassado era desenhada, e o excesso não seria avisado | É tratada como falha de leitura |
| Baixa | Nada ligava o limite do PRO escrito na interface ao catálogo do banco | `PlanCatalogIntegrationTest` compara os dois limites; com 60 no lugar de 50, ele falha |
| Baixa | O comentário de `StaticPage` dizia que a página repete só o que a landing publica, e ela diz mais | Reescrito |
| Baixa | Um teste usava um código de erro que a API não tem | Usa `tenant.not_found`; e um cenário novo cobre quem acabou de sair da organização |
| Baixa | O par "o que é" e "valor" estava escrito em quatro lugares | Um componente, `detail-list.js` |
| Documentação | Trechos que contradiziam o código ou ficaram para trás: a decisão de preço dada como pendente, "um único arquivo" para números que a landing também tem, o aviso antigo da landing e o resumo em inglês sem o `WEB-08` | Reescritos |

**Achado na primeira execução da suíte de navegador:** dois cenários das telas de projetos falharam por
contar três seções na navegação e nenhum link no cartão de uso. As telas estavam certas; os cenários
passaram a exigir os nomes das quatro seções e que o único link do cartão leve à página do plano.

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) todo papel lê a página, como na
matriz; (2) a comparação aparece mesmo quando o plano não pôde ser lido, sem marcar qual é o atual; (3) o
lugar da contratação diz a todos que ela ainda não está disponível, e não há botão desabilitado; (4) duas
respostas que discordam são mostradas como falha de leitura, e não uma delas; (5) preço e período do PRO
ficam escritos na interface até o catálogo do backend os ter (`PAY-01`), e os limites são comparados com
ele por teste; (6) nenhuma captura mostra um PRO em vigor, porque o produto ainda não chega a esse estado
sem gravar direto no banco.

**Limitações conhecidas:** os estados do PRO só são vistos com resposta simulada; a página mostra o
momento da leitura e não avisa que um período está perto do fim; o histórico de planos e pagamentos é do
`WEB-09`; só o Chromium é exercitado; leitor de tela e alto contraste não foram verificados (`WEB-11`); os
testes contra o ambiente real rodam localmente, e não no pipeline (`WEB-12`).

### Dashboard da organização (`WEB-05`)

Branch `feat/web-dashboard`, criada da `main` em `00a584e` (merge do PR 104). A página de uma
organização passa a ser o dashboard dela, sobre uma rota de resumo nova no backend, autorizada pelo
`GOV-41`. A rota, o recorte por papel e o custo medido:
[resumo da organização](architecture/ORGANIZATION_SUMMARY.md). O desenho da tela, o que cada papel
encontra e o primeiro acesso: [interface web](architecture/WEB_FRONTEND.md), seção 3.6. Nenhuma
migration, nenhuma permissão nova e nenhuma dependência nova. Backend em `18b23d3`, interface em
`00cfae9` e correções da revisão independente em `34891f8`, commit a que os números abaixo se referem; a
documentação e as capturas vêm no commit seguinte. Integrado na `main` pelo responsável em 2026-12-28
(PR 105, merge `44292ab`; [verificação](#verificação-da-main-depois-do-pr-105)). Os números abaixo são
os da entrega.

| Verificação | Comando | Resultado |
|---|---|---|
| Backend | `./gradlew clean check --no-build-cache` | **2.953 testes** (1.507 unitários e de arquitetura, 1.446 de integração), 0 falhas, 0 ignorados (eram 2.893). A matriz de autorização foi de 324 para 336 combinações |
| Custo da rota | `EXPLAIN (ANALYZE, BUFFERS)` como a role de runtime, com RLS e 1.053.500 tarefas | 16,6 a 17,6 ms no maior caso (25.000 tarefas contadas); 0,5 a 4,1 ms nos demais. O índice que o modelo relacional propunha foi medido e não criado |
| Mutações do backend | 19, aplicadas uma a uma, cada uma seguida dos testes que deveriam notá-la | **As 19 detectadas** |
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.620 testes em 59 arquivos**, 0 falhas, 0 ignorados (eram 1.473 em 51) |
| Build de produção | `npm run build` | `dist/` com as mesmas nove páginas |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **1.097 aprovados, 171 ignorados, 0 falhas** (eram 1.046 e 158). Os ignorados são os de teclado e a varredura de larguras, que rodam só no desktop. `overview.spec.js` tem 40 cenários por projeto: os números de cada papel; o que não é pedido em nome de quem não pode ler; o primeiro acesso e quando ele sai; cada parte com a sua falha e a sua nova tentativa; os atalhos, lidos uma vez só; o plano no limite; organização suspensa, alheia e sessão encerrada |
| Navegador contra o ambiente real | Imagens construídas da árvore do commit `34891f8`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **38 aprovados** (eram 35). +3 da jornada do dashboard com o Keycloak e o PostgreSQL reais: a proprietária lê os números da organização inteira, conferidos com o trabalho que a jornada criou (atrasadas, canceladas e projeto arquivado incluídos); quem é Membro lê só os dos próprios projetos, e a trilha de auditoria lhe é recusada pela API; o atalho cria um projeto que os números passam a contar. O primeiro acesso é conferido na jornada de criação de organização |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **56 verificações aprovadas**, nenhuma falha |
| Mutações da interface | 62, aplicadas uma a uma por script, em cópias da árvore | **As 62 detectadas** |
| Larguras | `responsive.spec.js` e leitura das capturas | Sem rolagem horizontal da página em 1440, 1366, 1024, 768, 390 e 360 px, com nomes longos sem espaço |
| Acessibilidade | axe em cada estado da página | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. Leitor de tela não foi usado |
| Cor | `design-tokens.test.js` sobre as quatro cores da barra, duas a duas | Todos os pares distinguíveis nas três formas de daltonismo (separação de 9,8 ou mais, com alvo de 8) e contraste de ao menos 3:1 com o fundo. O cinza de "A fazer" não tem croma, de propósito. Os números estão sempre escritos |
| Capturas | Jornada automatizada contra o ambiente real, com as imagens do commit `34891f8` | Duas novas (o dashboard da proprietária e o de quem é Membro); quatro refeitas, porque a página da organização mudou; dezoito idênticas pixel a pixel às versionadas, que foram mantidas; dez em que só mudaram a ordem das pessoas ou uma hora, também mantidas. Fora da jornada, as duas do Design System foram refeitas: a escala de cor ganhou um tom, e a dos componentes estava desatualizada desde o `WEB-02`. As três de estados de componentes não foram repetidas |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Revisão independente** (leitura de `18b23d3` e `00cfae9` por um agente sem acesso às conclusões de
quem implementou; cada achado foi conferido no código antes de corrigir). Nenhum bloqueador e nenhum
achado alto; 1 médio e 9 baixos, corrigidos em `34891f8`, salvo o que está dito:

| Severidade | Achado | Tratamento |
|---|---|---|
| Média | Depois de entrar de novo em outra aba, os cartões que não tinham sido lidos ficavam sem nenhum jeito de ler outra vez, e dois testes fixavam isso. A tabela de respostas da interface já prometia a nova tentativa | Cada cartão tem "Tentar novamente"; cenário que perde a sessão, volta e lê as três partes |
| Baixa | O verde de "Concluídas" encostava no índigo de "Em andamento" quando não havia tarefa bloqueada, e a tritanopia os confundia (separação 5,8, com alvo de 8) | Verde mais escuro da mesma escala: os seis pares ficam em 9,8 ou mais. Um teste novo mede todos os pares |
| Baixa | Com letras ampliadas no navegador, o quarto número caía sozinho na linha de baixo, ao lado de um vão cinza. A revisão deduziu, e o cenário novo reproduziu | O arranjo passa a depender da largura do cartão em relação ao tamanho da letra; conferido em quatro larguras e três tamanhos |
| Baixa | O cartão de quem lê só os próprios projetos se chamava "Números da organização" | "Números dos seus projetos"; os arquivados dele também passam a ser ditos |
| Baixa | Quem saía de um projeto por conta própria aparecia como quem "retirou uma pessoa" | "saiu de um projeto" e "entrou em um projeto" |
| Baixa | O teste de plano de execução cobria só o alcance da organização inteira | Mais um teste, para o alcance de três dos cinco papéis |
| Baixa | Um teste de leitura cancelada não esperava o bastante para falhar | Espera uma tarefa inteira |
| Baixa | Comentários que o código ou o contrato desmentiam (a hora da contagem, a virada do dia, os primeiros passos iguais para todos, a largura mínima da barra, a marca do endereço) | Reescritos |
| Baixa | A função de releitura da página não é chamada por ninguém hoje | Mantida, porque o anfitrião da página a exige; o comentário diz isso |
| Baixa | Uma remoção com muitas consequências pode ocupar os oito eventos do cartão | Não corrigido: registrado como limitação. O histórico completo é o `WEB-10` |

**Corrigido na mesma entrega, fora do escopo pedido:** a evidência de autorização dizia que tarefas não
tinham rota e que não existia rota de integração, o que tinha deixado de ser verdade.

**Falha no primeiro pipeline do PR 105, corrigida nele:** o job do frontend montava só `frontend/` no
container, e o teste que compara as frases dos eventos com o contrato lê `openapi/nexus-api.yaml`, fora
dela. O teste passava na máquina de desenvolvimento, onde o repositório inteiro está no disco, e o gate
pré-push não executa os checks do frontend. A falha foi reproduzida no mesmo container (1 de 1.620), e o
job passou a montar `openapi/` só para leitura (1.620 de 1.620). O teste não mudou.

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) o dia que decide o que está
atrasado vem de quem lê e é obrigatório na rota, porque o prazo não tem fuso; (2) só contam tarefas de
projetos ativos; (3) o número de membros não é informado a quem é Leitor; (4) as atividades recentes não
citam nome de projeto nem de tarefa, porque a trilha de auditoria não os guarda; (5) os primeiros passos
saem sozinhos com a primeira tarefa ou o primeiro projeto arquivado, e não há botão para dispensá-los;
(6) nenhum índice novo; (7) os textos da landing não mudaram.

**Achado durante as capturas, anterior a esta entrega e não corrigido nela:** o tema dos campos (`WEB-01`)
anula o espaçamento e a borda que o Bootstrap dá ao estado de validação. A borda do campo recusado fica
cinza, e no campo de prazo o ícone de erro cobre o botão do calendário, que continua funcionando. A
mensagem, a ligação com o campo e o foco não são afetados. A correção muda todos os formulários e ficou no
`WEB-10`, a próxima entrega com formulário, que a fez
([registro](#auditoria-e-configurações-web-10-primeira-parte)).

**Limitações conhecidas:** não há histórico nem tendência; a página não se atualiza sozinha; as tarefas
atrasadas são contadas, e não listadas; a remoção de uma pessoa com muitas tarefas pode ocupar sozinha as
atividades recentes; só o Chromium é exercitado; leitor de tela e alto contraste não foram verificados
(`WEB-11`); os testes contra o ambiente real rodam localmente, e não no pipeline (`WEB-12`).

### Tarefas (`WEB-07`, segunda parte)

Integrado na `main` pelo responsável em 2026-12-28 (PR 104, merge `00a584e`;
[verificação](#verificação-da-main-depois-do-pr-104)). Os números abaixo são os da entrega.

Branch `feat/web-tasks`, criada da `main` em `cfa8ef4` (merge do PR 103). Completa o `WEB-07`: as
tarefas ficam na página do projeto, em quadro e em lista, com filtros no endereço, criação, edição,
mudança de situação e responsável. O desenho, o que cada papel faz e o que cada recusa mostra:
[interface web](architecture/WEB_FRONTEND.md), seção 3.5. As regras que a tela segue:
[tarefas](architecture/TASKS.md). Nenhuma mudança no backend, no contrato nem nas dependências.
Código em `ac1e80c`; a documentação e as capturas vêm no commit seguinte.

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.473 testes em 51 arquivos**, 0 falhas, 0 ignorados (eram 1.290 em 44). Os de data rodam em São Paulo, UTC e Auckland |
| Build de produção | `npm run build` | `dist/` com as mesmas nove páginas: as tarefas entram na página do projeto |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **1.046 aprovados, 158 ignorados, 0 falhas** (eram 862 e 138). Os ignorados são os de teclado e a varredura de larguras, que rodam só no desktop. `tasks.spec.js` é novo, com 93 cenários: o que cada papel encontra; quadro e lista com os mesmos botões; paginação por coluna; filtros no endereço; cada mudança de situação do ciclo de vida, por botão, diálogo e arrastando; cartão desatualizado que não vira outra mudança; `412` em cada variante, sem nenhum reenvio automático; criação com cada recusa e sem resposta; segundo clique ou Enter enquanto o diálogo fecha; projeto arquivado; nomes que não puderam ser lidos |
| Navegador contra o ambiente real | Imagens construídas da árvore do commit `ac1e80c`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **35 aprovados** (eram 29). +6 da jornada de tarefas com o Keycloak e o PostgreSQL reais: a proprietária cria uma tarefa para uma pessoa, que a inicia e conclui na própria sessão; a mesma tarefa editada em duas abas, com `412` na segunda e um segundo envio deliberado; "Iniciar" num cartão desatualizado de uma tarefa já concluída, que não vira reabertura; um cartão arrastado; quem passa a leitor perde as tarefas abertas e a concluída não pode ser reaberta para ele; o projeto arquivado só para consulta |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **56 verificações aprovadas**, nenhuma falha |
| Mutações | 97, aplicadas uma a uma por script, cada uma seguida dos testes que deveriam notá-la: 45 com testes de módulo e 52 em navegador, em cópias da árvore | **As 97 detectadas.** Na primeira execução foram 95: as duas que passaram mostraram cenários fracos (soltar em outra coluna um cartão que ainda está sendo alterado; o aviso sobre os nomes que continuava depois de trocar de vista). Os dois cenários foram reforçados e as duas mutações, repetidas |
| Larguras | `responsive.spec.js` (dentro dos 1.046) e leitura das capturas | Sem rolagem horizontal da página em 1440, 1366, 1024, 768, 390 e 360 px, com títulos no tamanho máximo que o campo aceita. Onde as cinco colunas não cabem, o quadro rola dentro dele mesmo |
| Acessibilidade | axe na página em cada estado e nos diálogos | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. Leitor de tela não foi usado |
| Teclado | `keyboard.spec.js` e `tasks.spec.js` | Tudo o que se faz arrastando se faz por botão. Depois de cada mudança o foco continua nas tarefas; ao fechar um diálogo, volta a quem o abriu |
| Capturas | Jornada automatizada contra o ambiente real, com as imagens do commit `ac1e80c` | Seis novas, das telas de tarefas; dez refeitas, porque a página do projeto e os textos mudaram; doze idênticas pixel a pixel às versionadas, que foram mantidas; quatro da tela de membros em que só mudaram a ordem das pessoas e a hora de um convite, também mantidas. As cinco do Design System e dos componentes não saem dessa jornada e não mostram nada que tenha mudado |
| Backend | `./gradlew clean check --no-build-cache` | **2.893 testes** (1.481 unitários e de arquitetura, 1.412 de integração), 0 falhas, 0 ignorados: os mesmos da entrega anterior, porque o backend não mudou |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Achados da revisão independente, feita por um revisor sem o contexto da implementação, antes do
primeiro commit do código.** O revisor só leu. Resultado: 1 achado alto, 3 médios e 7 baixos,
cada um conferido no código. Dez foram corrigidos por inteiro e um em parte (a última linha). Cada
correção tem teste, conferido por mutação.

| Severidade | Achado | Correção |
|---|---|---|
| Alta | Um segundo clique ou Enter durante os 150 ms em que o diálogo de criação fecha criava uma segunda tarefa: o botão já estava livre e a rota não aceita chave de idempotência. **Já existia na `main`**, na criação de projeto, em que custaria uma vaga do plano | Um diálogo que começou a fechar não recebe mais clique nem tecla, no componente comum. A primeira versão da correção ainda falhava em 10 de 32 repetições do cenário de Enter, porque o navegador só tira o foco de um elemento inerte ao pintar a tela; o foco passou a ser retirado na hora, e 150 repetições passaram |
| Média | Depois de uma mudança, o cartão aceitava outro clique antes de ser redesenhado, e a tela atribuía a "outra pessoa" o que a própria pessoa tinha acabado de fazer | O cartão fica ocupado até ser redesenhado, e os textos deixaram de nomear alguém quando a situação já é a pedida |
| Média | O diálogo mostrava uma tarefa mais nova do que a do quadro, e o quadro continuava antigo depois de fechá-lo | Quando as versões diferem, as tarefas são lidas de novo no fechamento |
| Média | A nota de que os nomes não puderam ser lidos sumia quando uma coluna sem responsáveis terminava de carregar | A nota é decidida pelo conjunto das colunas |
| Baixa | (Leitor de tela) O quadro estava dentro da região anunciada da página, e cada mudança leria os números das colunas | A seção saiu do anúncio; o aviso da mudança continua anunciado |
| Baixa | O código de suporte de uma falha não aparecia no diálogo da tarefa | Aparece |
| Baixa | (Teclado) O foco se perdia ao tentar de novo a leitura de uma tarefa | Fica no diálogo |
| Baixa | Um responsável malformado no endereço chegava à API, que recusa o pedido inteiro | Conta como ausente |
| Baixa | Dois comentários contradiziam o que é lido depois de uma alteração | Código e comentários alinhados |
| Baixa | Um cartão redesenhado enquanto era arrastado deixava as colunas marcadas, e um comentário dizia que o toque nunca arrasta | O arrasto termina com o redesenho; texto corrigido |
| Baixa | O número de uma coluna ficava ao lado do erro dela, e o filtro de situação podia não refletir "Limpar filtros" | Corrigidos. **Aceito sem correção:** com a lista além da primeira página, o aviso de criação não diz que a tarefa nova está na primeira, como nas demais listas |

**Encontrado durante a implementação, e que já existia na `main`:** em telas de toque, o botão
"Fechar" dos diálogos tinha menos de 44 px. Corrigido no tema compartilhado, para todos os diálogos.

**Corrida nos próprios cenários, corrigida em commit separado (`60e5f79`).** Numa das execuções da
suíte de navegador, um cenário da tela de membros falhou no telefone. A causa não era o produto: desde
o `WEB-06`, os cenários de membros e de projetos começavam quando o título aparecia, antes de as listas
terem sido lidas. Com um atraso proposital de 400 ms no registro de cada pedido, 24 execuções desses
cenários falharam (desktop e telefone somados). Eles passaram a esperar as leituras, e os cenários de
membros e de projetos terminaram, sob o mesmo atraso, com 426 aprovados e nenhuma falha. O auxiliar
que deveria atrasar os diálogos só atrasava a abertura, e passou a atrasar também o fechamento.
Nenhum teste foi desativado, repetido automaticamente ou afrouxado.

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) as tarefas ficam na página
do projeto, e não numa página própria; (2) o quadro abre a partir de 992 px e a lista abaixo disso, e
a escolha fica no endereço; (3) o cartão oferece só o passo mais comum, e o diálogo, todos; (4) só o
cancelamento pede confirmação, porque é a única mudança sem volta; (5) não há filtro de atrasadas nem
de "sem responsável", que o contrato não oferece; (6) arrastar é um extra para o mouse.

**Limitações conhecidas:** a tela não se atualiza sozinha com o que outra pessoa faz; uma criação de
tarefa sem resposta não pode ser repetida com segurança, porque a rota não aceita chave de
idempotência; o leitor vê os responsáveis pelo final do identificador; a escolha do responsável lê até
mil participantes e mil membros; os testes contra o ambiente real rodam localmente, e não no pipeline
(`WEB-12`); só o Chromium é exercitado; leitor de tela e alto contraste não foram verificados
(`WEB-11`); o risco `R-19` continua aberto e vale também para a criação de tarefa
([auditoria](BACKEND_AUDIT.md), seção 13.8).

### Projetos (`WEB-07`, primeira parte)

Integrado na `main` pelo responsável em 2026-12-28 (PR 103, merge `cfa8ef4`;
[verificação](#verificação-da-main-depois-do-pr-103)). Os números abaixo são os da entrega.

Branch `feat/web-projects`, criada da `main` em `db21dc7` (merge do PR 102). O `WEB-07` foi dividido
em duas entregas, um PR por vez: esta, com a lista, o uso do plano, a página de um projeto e os
participantes; e a seguinte, com as tarefas. O desenho das páginas, o que cada papel encontra e o que
cada recusa mostra: [interface web](architecture/WEB_FRONTEND.md), seção 3.4. As regras que as telas
seguem: [projetos](architecture/PROJECTS.md), [arquivamento](architecture/PROJECT_ARCHIVING.md),
[participantes](architecture/PROJECT_PARTICIPANTS.md) e [planos](architecture/ENTITLEMENTS.md).
Código em `f81d81d`; a documentação e as capturas vêm no commit seguinte.

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.290 testes em 44 arquivos**, 0 falhas, 0 ignorados (eram 1.054 em 32) |
| Build de produção | `npm run build` | `dist/` com as nove páginas (`projects` e `project` são as novas) |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **862 aprovados, 138 ignorados, 0 falhas** (eram 588 e 104). Os ignorados são os de teclado e a varredura de larguras, que rodam só no projeto de desktop. `project.spec.js` tem 73 cenários e `projects.spec.js`, 50: o que cada papel encontra; uso do plano com vaga, no limite, acima dele e com a leitura falhando; criação com cada recusa e sem resposta; edição só com o que mudou, sobre a versão lida; `412` em cada variante (conflito, mudança só da outra pessoa, mesmo valor, versão atual ilegível, projeto arquivado no intervalo), sem nenhum reenvio automático; arquivamento; participantes; projeto que some no meio do uso; organização suspensa; sessão encerrada |
| Navegador contra o ambiente real | Imagens construídas da árvore do commit `f81d81d`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **29 aprovados** (eram 22). +5 da jornada de projetos com o Keycloak e o PostgreSQL reais: a proprietária cria pela página e a aplicação conta no plano; o mesmo projeto editado em duas abas, com `412` na segunda, o texto mantido e um segundo envio deliberado (`412` e depois `200`, nada mais); a pessoa adicionada encontra o projeto, só lê e o perde na hora em que é removida; o projeto que excederia o plano é recusado, e a página diz por quê; o arquivamento devolve a vaga. +2: as duas páginas novas sem sessão devolvem o visitante à entrada |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **56 verificações aprovadas**, nenhuma falha (eram 52): a seção da interface passou de 18 para 22, com as nove páginas |
| Mutações | 79, aplicadas uma a uma por script, cada uma seguida dos testes que deveriam notá-la: 40 com testes de módulo, 37 em navegador e 2 no backend (o arquivo que cada página serve e os seletores dos alertas). As da interface rodaram em cópias da árvore, com servidor próprio cada uma; a árvore de trabalho não foi tocada | **79 de 79 detectadas.** Na primeira passada uma sobreviveu: escondida a nota que explica ao leitor por que não há nomes, nenhum teste falhava, porque a asserção lia também texto escondido. As três asserções desse tipo passaram a exigir que o texto esteja visível, e a mutação passou a ser detectada |
| Larguras | `responsive.spec.js` (dentro dos 862) e leitura das capturas | Sem rolagem horizontal nem elemento cortado em 1440, 1366, 1024, 768, 390 e 360 px, com nomes no tamanho máximo que o campo aceita. Os diálogos não entram na varredura: foram lidos em captura |
| Acessibilidade | axe nas duas páginas em cada estado e nos diálogos | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. Leitor de tela não foi usado |
| Teclado | `keyboard.spec.js` | Toda parada com indicador visível; o foco entra no diálogo, não chega à página por trás e volta a quem o abriu, ou ao conteúdo quando esse controle saiu da página |
| Capturas | Jornada automatizada contra o ambiente real, com as imagens do commit `f81d81d` | Oito capturas novas, das telas de projetos, e doze refeitas, porque a navegação da organização e os textos da landing mudaram. Seis da mesma jornada saíram idênticas, pixel a pixel, às versionadas, que foram mantidas; as cinco do Design System e dos componentes não mostram nada que tenha mudado. Conflito de edição provocado por uma segunda pessoa real, e recusa do plano respondida pela API |
| Backend | `./gradlew clean check --no-build-cache` | **2.893 testes** (1.481 unitários e de arquitetura, 1.412 de integração), 0 falhas, 0 ignorados; eram 2.875. +18, todos em `StaticPageDeliveryIntegrationTest` (de 88 para 106), pelas duas páginas novas no catálogo |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Achados da revisão independente, feita por um revisor sem o contexto da implementação, antes do
primeiro commit do código.** O revisor só leu: não executou build, lint nem teste. Resultado: nenhum
bloqueador, 7 achados e algumas observações menores. Cada achado foi conferido no código, e
cada correção tem teste, conferido por mutação: desfeita a correção, ele falha.

| Severidade | Achado | Correção |
|---|---|---|
| Alta | A palavra "false" aparecia escrita no aviso de versão alterada: uma expressão condicional chegava à função que redesenha a tela, que não descartava valores vazios | As duas funções que montam a tela descartam valores vazios (`shared/utils/dom.js`), e não só uma delas |
| Média | Uma adição de participante que falhava depois de a pessoa fechar o diálogo não era contada a ninguém | O desfecho aparece na página, que é lida de novo |
| Média | O cartão de uso falava do PRO e de contratação a quem não é proprietário, contra a regra do responsável de que a contratação só aparece para o `OWNER` | Só o proprietário lê sobre o PRO |
| Baixa | A recusa de um nome ou de uma descrição falava só do tamanho; o backend também recusa caracteres de controle, inclusive a tabulação de um texto colado de planilha | Os textos dizem os dois motivos |
| Baixa | Uma descrição terminada em espaço não separável parecia editada sem ninguém tocar nela, e o envio poderia sobrescrever o texto de outra pessoa | A comparação usa a mesma forma normalizada nos dois lados |
| Baixa | (Acessibilidade) O resumo do projeto era reescrito a cada releitura, dentro da região anunciada por leitor de tela | Só é reescrito quando a versão muda; o cartão de uso sai do anúncio |
| Baixa | (Teclado) O foco se perdia ao tentar de novo a leitura do uso e ao fechar uma confirmação cujo botão de origem tinha saído da página | O foco fica no cartão e volta ao conteúdo principal, por um módulo comum aos dois tipos de diálogo |

Das observações menores, foram atendidas: um texto sobre quem recebe tarefas, um comentário falso, a
marcação de uma pessoa repetida em três listas (agora um componente), cancelamentos feitos à mão no
lugar do utilitário existente, e uma medida e uma regra de CSS repetidas. Ficaram como estão: a frase
"Outra pessoa alterou", que aparece também para quem edita em duas abas, porque a API não diz quem
alterou e foi o texto pedido; e duas funções de permissão hoje iguais, porque representam permissões
distintas da matriz.

**Encontrado durante a implementação, e que já existia na `main`:**

| Severidade | Achado | Correção |
|---|---|---|
| Média | (Teclado) Durante os cerca de 450 ms da abertura de um diálogo, Tab seguido de Enter acionava um controle da página por trás e abria um segundo diálogo sobre o primeiro. Acontecia também na tela de membros | Tab fica retido até o diálogo estar na tela, na camada compartilhada, para os três tipos de modal |

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) "Projetos" aparece na
navegação para todo papel, porque todo papel lê os projetos de que participa; (2) a criação nunca é
impedida pelos números da tela: quem recusa é o backend, e a tela explica; (3) a lista não tem filtro
por situação nem busca, que o contrato não oferece; (4) a figura do projeto na landing continua
ilustração rotulada, pelo mesmo motivo da de membros, com as capturas reais no README; (5) nenhuma
tela oferece a contratação do PRO enquanto ela não existe.

**Limitações conhecidas:** as tarefas de um projeto ainda não têm tela, e a página diz isso; uma
criação de projeto sem resposta não pode ser repetida com segurança, porque a rota não aceita chave
de idempotência; o leitor vê os participantes pelo final do identificador; os nomes são lidos até mil
pessoas; o estado "acima do limite" só foi exercitado com backend simulado, porque ainda não há como
ativar um PRO; a tela não diz quem alterou o projeto; os testes contra o ambiente real rodam
localmente, e não no pipeline (`WEB-12`); só o Chromium é exercitado; leitor de tela e alto contraste
não foram verificados (`WEB-11`); o risco `R-19` continua aberto e, nestas telas, custa mais na
criação de projeto ([auditoria](BACKEND_AUDIT.md), seção 13.8).

### Membros e convites (`WEB-06`)

Integrado na `main` pelo responsável em 2026-12-28 (PR 102, merge `db21dc7`;
[verificação](#verificação-da-main-depois-do-pr-102)). Os números abaixo são os da entrega.

Branch `feat/web-members-and-invitations`, criada da `main` em `2b479b9` (merge do PR 101). O
desenho da página, o que cada papel encontra, os diálogos e o que cada recusa mostra:
[interface web](architecture/WEB_FRONTEND.md), seção 3.3. As regras que a tela segue:
[administração de membros](architecture/MEMBER_ADMINISTRATION.md), seção 8, e
[convites](architecture/INVITATIONS.md), seção 14. Código em `0fac7db`; `d2ca59f` registra o estado
da `main` depois do PR 101; `5c5699f` acrescenta uma asserção que a revisão da documentação mostrou
faltar; a documentação e as capturas vêm no commit seguinte.

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **1.054 testes em 32 arquivos**, 0 falhas, 0 ignorados (eram 714 em 26). Seis arquivos novos: regras por papel, datas, consequências de uma troca de papel, pedidos de membros e convites (com a recusa de identificador malformado antes de virar caminho), o que as duas listas compartilham (nome exibido, alteração por botão e por diálogo) e os componentes novos (diálogo, campos, lista paginada, navegação e estados da organização). Os demais acréscimos estão em endereços das páginas, identificadores, token do convite e componentes |
| Build de produção | `npm run build` | `dist/` com as sete páginas (`members` é a nova) e `assets/`; os 26 arquivos do build são idênticos, byte a byte, aos que a aplicação em execução serve |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **588 aprovados, 104 ignorados, 0 falhas** (eram 393 e 85). Os ignorados são os de teclado e a varredura de larguras, que rodam só no projeto de desktop. `members.spec.js` tem 62 cenários: o que cada um dos cinco papéis encontra (e que pedido deixa de sair do navegador para quem não pode ler); filtro de ativos e removidos e paginação por cursor, com um pedido por página; troca de papel com as consequências ditas antes, o papel de proprietário fora das opções do administrador, a troca do próprio papel e cada recusa (último proprietário, papel que mudou no meio, pessoa já removida); remoção e saída da organização com confirmação; criação de convite com o link exibido uma vez, o diálogo preso enquanto o pedido está em curso, a cópia do link, cada recusa posta no campo a que se refere e o limite de pedidos; revogação; as quatro situações de um convite (pendente, aceito, revogado e vencido); organização que passa a suspensa ou deixa de ser da pessoa no meio do uso, descoberta por uma alteração ou por uma leitura; sessão encerrada sem mexer nas listas. Os demais acréscimos estão em teclado, larguras e na landing |
| Navegador contra o ambiente real | Imagens construídas da árvore do commit `0fac7db`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **22 aprovados** (eram 15). +6 da jornada de membros com o Keycloak e o PostgreSQL reais: a proprietária convida pela tela e lê o link uma única vez; a única proprietária não consegue largar o papel nem sair; a pessoa convidada aceita com a conta dela e lê os membros com o papel que recebeu; a proprietária troca o papel de um membro, e a página dele passa a seguir o que o papel novo lê; a proprietária remove um membro, que perde a organização na hora; um convite pendente é revogado na tela, e o link dele passa a ser recusado com `409 invitation.not_pending` para a própria pessoa convidada. +1: `/members` sem sessão devolve o visitante à entrada. **Em execuções seguidas sobre o mesmo volume** o limite de criação de organizações (5, com uma nova a cada 6 minutos) se esgota: com uma criação restante foram 21 aprovados e 1 pulado, e com o limite esgotado, 17 aprovados e 5 pulados, todos com o motivo declarado. Nenhum limite foi relaxado |
| Entrega pela aplicação | `scripts/smoke-test.sh` contra o ambiente em execução | **52 verificações aprovadas**, nenhuma falha (eram 50): a seção da interface passou de 16 para 18, com as sete páginas servidas, as sete sob a política de conteúdo e os 17 arquivos que elas carregam |
| Mutações | 60, aplicadas uma a uma por script: 3 nas regras por papel, 4 nos pedidos e no token, 1 nas consequências da troca de papel, 6 nos componentes compartilhados, 17 na página em navegador, 27 sobre as correções da revisão independente e 2 na entrega da página pela aplicação. Depois de cada uma, os testes que deveriam notar | **60 de 60 detectadas** na árvore final; arquivos restaurados byte a byte e conferidos por `git status`. As duas do backend foram conferidas à parte: falham pelo teste certo (catálogo de páginas e guarda dos seletores de alerta), e não por erro de build. Uma 61ª, feita à mão para a asserção do commit `5c5699f` (rótulo do convite vencido trocado), também foi detectada |
| Larguras | `responsive.spec.js` (dentro dos 588) e leitura das capturas em 1440 e 390 px | Sem rolagem horizontal nem elemento cortado em 1440, 1366, 1024, 768, 390 e 360 px, com nomes e endereços do tamanho máximo que os campos aceitam, na visão de quem administra e na de quem só lê. Os diálogos não entram na varredura: foram lidos nas capturas de desktop, e no telefone são exercitados pelos cenários do projeto de telefone, sem medição de rolagem |
| Acessibilidade | axe na página em cada estado (listas preenchidas, vista de removidos, visão do gestor, sem permissão, erro de leitura de uma lista, organização suspensa, diálogo de papel, confirmação de remoção e de revogação, diálogo de convite, diálogo do link e erros de campo) | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente. A lista fora da região que anuncia o conteúdo e a borda da vista escolhida do filtro foram conferidas pela árvore de acessibilidade e pelo contraste medido, e não com leitor de tela |
| Teclado | `keyboard.spec.js` na página nova; filtro, diálogos e confirmações operados só com o teclado | Toda parada com indicador visível; o foco entra no diálogo, não chega à página por trás e volta a quem o abriu; as duas vistas do filtro se alternam pelas setas; Enter repetido no botão que abre um diálogo abre um só |
| Capturas | Jornada automatizada contra o ambiente real, com as imagens do commit `0fac7db` | 20 capturas tiradas e lidas uma a uma; 13 versionadas (cinco novas da tela de membros e oito refeitas, porque a landing e as páginas da organização mudaram); 5 iguais, pixel a pixel, às já versionadas, que foram mantidas; 2 não versionadas por serem redundantes. Só dados sintéticos; o diálogo que mostra o link do convite não é capturado. [Política e origem de cada uma](assets/screenshots/README.md) |
| Backend | `./gradlew clean check --no-build-cache --offline` | **2.875 testes** (1.481 unitários e de arquitetura, 1.394 de integração), 0 falhas, 0 ignorados; eram 2.864 (1.481 e 1.383). +11, todos em `StaticPageDeliveryIntegrationTest` (de 77 para 88), pela página nova no catálogo |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Achados do Code Review, corrigidos na entrega:**

| Severidade | Achado | Correção |
|---|---|---|
| Baixa | Comentários que não correspondiam ao código em `invitation-token.js`, `members-api.js` e `invitation-list.js` | Corrigidos antes do commit do código |
| Baixa | (Teste) Ao escrever este registro: o rótulo "Vencido" não era lido por nenhum teste, e a situação era reconhecida só pela data | Asserção acrescentada no cenário (`5c5699f`); com o rótulo trocado no código, o cenário falha |
| Baixa | (Documentação) Referências de seção erradas na seção 14 dos convites; a política de capturas dizia que o convite pendente estava num banco já descartado, o que ainda não era verdade; o README resumia os 18 achados da revisão como "tratados", sem distinguir os dois aceitos | Corrigidos |

**Achados da revisão independente, feita por um revisor sem o contexto da implementação, antes do
primeiro commit do código.** O revisor só leu: não executou build, lint nem teste. Cada achado foi
conferido no código antes de ser corrigido, e cada correção tem teste. Dos 18 achados (12
confirmados pela leitura e 6 que o revisor deu como plausíveis), 16 foram corrigidos e 2 foram
aceitos com o motivo registrado. Ficaram fora da leitura do revisor, e foram revistos só por quem
os escreveu: os testes de módulo de regras por papel, datas, troca de papel e do que as listas
compartilham (só os nomes foram lidos), a maior parte de `people-components.test.js`, os arquivos
de apoio dos testes, `roles.js`, os módulos de API de organizações e de sessão, a página de
referência do Design System, as configurações de lint, os testes de observabilidade do backend e a
documentação.

| Severidade | Achado | Correção |
|---|---|---|
| Alta | Um diálogo com formulário podia ser fechado (Escape, botão de fechar, clique fora ou "Cancelar") com o pedido em curso. Na criação de convite, o convite ficava gravado como pendente e o link, que o backend entrega uma única vez, nunca era mostrado; numa troca de papel, a lista não era lida de novo; numa falha, a mensagem ia para um diálogo já removido | Enquanto o pedido está em curso o diálogo não fecha e "Cancelar" fica desabilitado; a falha libera o diálogo, e as listas são lidas de novo quando ele fecha. Implementado uma vez, no auxiliar que as duas listas usam |
| Média | Uma leitura de lista recusada porque a organização foi suspensa ou deixou de ser da pessoa mostrava um erro genérico e mantinha na tela os nomes dos membros; a mesma recusa numa alteração trocava a página inteira | A lista paginada avisa a página de toda falha de leitura, e a página decide; os dois casos têm teste |
| Média | (Teste) O cenário real "um convite revogado deixa de funcionar" não provava isso: o link era aberto por uma conta que não era a convidada, que é recusada com ou sem revogação | O convite é emitido para uma conta que entra, revogado na tela e aberto por ela: recusa `409 invitation.not_pending` |
| Média | (Acessibilidade) As duas listas ficavam dentro da região que anuncia o conteúdo: cada releitura seria anunciada inteira por um leitor de tela | As listas saem do anúncio (`aria-live="off"`); o aviso de cada alteração continua anunciado. **Não verificado com leitor de tela** |
| Média | (Testes) Um teste usava um código de limite de pedidos que o contrato não tem e não conferia o tempo de espera; outro afirmava "um só pedido" sem poder falhar; o simulador do backend devolvia o e-mail como digitado, e a aplicação o grava em minúsculas | Código e tempo de espera conferidos; teste reescrito; o simulador normaliza o e-mail e revoga os convites de quem perde autoridade, como o backend |
| Baixa | A confirmação de remoção dizia que as tarefas abertas da pessoa ficam sem responsável; o backend desatribui todas, inclusive as concluídas e as de projetos arquivados | O texto diz que todas as tarefas atribuídas à pessoa ficam sem responsável, inclusive as concluídas; o do papel de leitor, que só atinge tarefas abertas de projetos ativos, diz exatamente isso |
| Baixa | Textos de recusa afirmavam "A lista foi atualizada" antes de a lista ser lida, e uma causa que a tela não conhece | Dizem só o que se sabe |
| Baixa | O texto de quem não tem permissão dizia que o gestor lê convites | Corrigido conforme a matriz |
| Baixa | O vencimento do convite aparecia só como dia, e ele vence numa hora | Dia e hora, no diálogo do link e na lista |
| Baixa | Depois de a página descobrir que a organização não pode mais ser mostrada, ainda saíam leituras das listas, e o título continuava com o nome dela | Nada mais é pedido; o título volta ao padrão |
| Baixa | Código repetido nas duas listas (botão "Cancelar", releitura ao fechar, tratamento de saída da página) | Um auxiliar compartilhado, com teste de módulo |
| Baixa | Dois comentários contradiziam o código | Corrigidos |
| Baixa | (Plausível, confirmado por reprodução) Enter repetido no botão que abre um diálogo abria dois, com identificadores duplicados | Quem abre perde o foco na hora, nos dois tipos de diálogo |
| Baixa | (Plausível) Uma sessão encerrada durante uma alteração fazia as listas serem lidas de novo e trocadas por estados de erro | A sessão encerrada é anunciada uma vez, e as listas ficam como estão |
| Baixa | (Plausível) Uma remoção confirmada antes, que termina com um diálogo de papel aberto, redesenha as listas por baixo dele, e o foco volta ao conteúdo, não ao botão | **Aceito:** a lista redesenhada é a verdadeira, e o botão que abriu o diálogo pode não existir mais |
| Baixa | (Plausível) Depois de uma releitura durante uma remoção em curso, o botão refeito aceita um segundo pedido | **Aceito, risco baixo:** o segundo pedido recebe `409`, e a tela diz que a pessoa já foi removida. Documentado nas limitações da interface |
| Baixa | (Plausível) Ao sair da página a partir de um diálogo, o erro do formulário e o alerta da página podiam ser anunciados os dois | O diálogo fecha sem escrever o erro; fica só o alerta da página |
| Baixa | (Plausível, acessibilidade) A vista escolhida do filtro se distinguia só por um tom de superfície de contraste fraco | Marcada por uma borda na cor primária. **Não verificado em `forced-colors`** |

Das observações menores do revisor, foram atendidas: "Saiu em" no lugar de "Remoção em", o texto
do último proprietário, o e-mail do convite conferido antes de entrar numa mensagem e o botão
ocupado até a página sair depois da troca do próprio papel. Ficaram como estão: a medida fixa do
ícone das listas, e o auxiliar de respostas de erro do simulador, anterior a esta entrega, que não
preenche `detail` nem `instance` (o contrato os exige; as telas não os exibem).

**Encontrados durante as correções:**

| Severidade | Achado | Correção |
|---|---|---|
| Média | (Teste) O cenário real de onboarding falhava numa segunda execução seguida: a repetição de uma criação de organização com a mesma chave de idempotência é contada pelo limite de criações e, com o limite esgotado, recebe `429` em vez da organização já criada | Os cenários que criam organização tratam o limite esgotado como caso previsto e se declaram pulados, com o motivo. O limite de produção não foi alterado. O comportamento do backend está descrito na [auditoria](BACKEND_AUDIT.md), seção 13.7, para decisão do responsável |
| Baixa | O roteiro de capturas chamava o procedimento de suspensão com nomes de coluna errados | Corrigido para a forma do [runbook](operations/runbooks/organization-suspension.md); o roteiro não é versionado |

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) a página é
`/members?organization=<id>`, com as duas listas; o único filtro é o de situação (ativos e
removidos), porque o contrato não tem busca por nome; (2) a criação de convite e a exibição do link
ficam no mesmo diálogo, que não fecha desde o envio até a pessoa confirmar que copiou; o token não
é guardado, registrado nem posto em aviso, e não aparece em nenhuma captura; (3) nenhuma alteração
é repetida sozinha: uma falha é relatada, e as listas são lidas de novo; (4) quem foi removido
aparece como "Pessoa removida (final xxxx)", porque a aplicação só responde nomes de quem participa
da organização naquele momento; (5) os botões da única proprietária não são escondidos: a recusa do
backend explica o motivo, e a tela a traduz; (6) organização suspensa ou que deixou de ser da
pessoa troca a página inteira, esconde a navegação da organização e para de pedir dados; (7) a
figura da lista de membros na landing **continua uma ilustração rotulada**, e não virou captura,
como o item herdado do `WEB-03` previa: uma captura dentro da landing não acompanha a largura da
página e envelhece a cada mudança da tela. A legenda e o aviso "Em construção" foram revistos, e as
capturas reais estão no README e na documentação da interface. Se o responsável preferir a captura,
a troca é pequena; (8) os cenários contra o ambiente real relatam o limite de criações esgotado
como pulado, em vez de falhar.

**Limitações conhecidas:** não há busca por nome nem nome de quem foi removido (o contrato não os
oferece); o papel é lido quando a página abre, e uma mudança de papel feita por outra pessoa só
aparece na recarga ou numa recusa; o convite vencido não foi reproduzido contra o ambiente real
(exigiria esperar 7 dias) e é coberto com backend simulado e nos testes do backend; copiar o link
com um clique exige contexto seguro do navegador, e o campo com o link continua selecionável quando
a cópia falha; num pedido sem resposta o diálogo fica preso até o limite de tempo do cliente (30
segundos); o seletor do cabeçalho continua mostrando a organização que a página acabou de
descobrir suspensa, até a próxima carga; a pessoa sintética de e-mail não verificado não foi usada
no navegador real; os diálogos não entram na varredura de larguras; os testes contra o ambiente
real rodam localmente, e não no pipeline
(`WEB-12`); só o Chromium é exercitado; leitor de tela e modo de alto contraste não foram
verificados (`WEB-11`); o risco `R-19` (falha de conexão durante o `COMMIT` respondida como `503`)
continua aberto, e nesta tela o caso com custo é a criação de convite, em que o link se perde e o
convite precisa ser revogado e refeito ([auditoria](BACKEND_AUDIT.md), seção 13.7).

### Autenticação, onboarding e seletor de organização (`WEB-04`)

Branch `feat/web-onboarding-and-organization-switcher`, criada da `main` em `1c53173` (merge do
PR 99). O desenho das páginas, a organização no endereço, o cabeçalho com o seletor e o que cada
estado mostra: [interface web](architecture/WEB_FRONTEND.md), seção 3.2. A página de aceite:
[convites](architecture/INVITATIONS.md), seção 13. Código em `b44116e` (nome da pessoa na sessão) e
`0b0ed77` (páginas, seletor e aceite); `62814bd` (teste do histórico da página de início) e
`9fc817f` (smoke test nas seis páginas) vieram da revisão feita depois.

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **714 testes em 26 arquivos**, 0 falhas, 0 ignorados (eram 589 em 17). Nove arquivos novos: destino de quem entra, endereços das páginas e organização lida do endereço, formato dos identificadores, textos dos papéis, identificador derivado do nome, token do convite lido do fragmento, cabeçalho com o seletor e o menu da conta, API de organizações, e o limite do FREE igual na landing e no formulário. Os demais acréscimos estão em componentes, formulário, mensagens de erro e API da sessão |
| Build de produção | `npm run build` | `dist/` com as seis páginas (`index`, `home`, `organizations`, `new-organization`, `overview`, `invitation`) e `assets/` |
| Navegador sobre o build, backend simulado | `npm run e2e -- --trace off` (Chromium, desktop e telefone) | **391 aprovados, 83 ignorados, 0 falhas** (eram 162 e 34). Os ignorados são os de teclado e a varredura de larguras, que rodam só no projeto de desktop. Cobrem, por página: o encaminhamento de `/home` nos quatro casos, sem deixar entrada no histórico; lista com a suspensa rotulada e o estado vazio; criação com conferência dos campos, identificador sugerido, nome contado como é gravado, recusa por identificador em uso, envio único em dupla ativação, repetição com a mesma chave depois de resposta que não chegou, limite de criação com o tempo de espera, sessão encerrada preservando o que foi digitado; página da organização com papel e situação lidos da resposta, confirmação de criação só para a proprietária, suspensa, inexistente e alheia tratadas igual, nome com marcação escrito como texto, duas abas; convite com aceite explícito, link usado fora do histórico, envio único, e-mail não verificado, organização suspensa, entrada em outra aba, troca de conta, troca de link na mesma aba, nada gravado no armazenamento do navegador; cabeçalho com seletor, menu da conta e saída com o token CSRF; páginas sem sessão, com sessão encerrada e sem JavaScript |
| Navegador contra o ambiente real | Imagem construída do commit `0b0ed77`, `docker compose up --detach --no-build --wait` sobre volume novo e `npm run e2e:runtime` | **15 aprovados** (eram 7). +5 da jornada de onboarding com o Keycloak e o PostgreSQL reais: organização criada pelo formulário, com a pessoa como proprietária; troca pelo seletor com duas abas em organizações diferentes; convite recusado para a conta que não o recebeu e ainda válido depois; pessoa convidada que entra a partir do convite, aceita e chega à organização; sessão perdida fechando as páginas de quem convidou. +3: três das quatro páginas internas novas devolvendo o visitante sem sessão à entrada (a quarta, o convite, oferece a entrada em vez de redirecionar, e está na jornada) |
| Entrega pela aplicação | `curl` das seis páginas, comparadas com o `dist/`; `scripts/smoke-test.sh` | Os seis documentos idênticos byte a byte aos do build; smoke com **50 verificações aprovadas** e nenhuma falha (eram 42): a seção da interface passou de 8 para 16, porque confere as seis páginas, e não só `/` e `/home` |
| Mutações | 53, aplicadas uma a uma por script: 36 sobre as páginas, o cabeçalho e os utilitários, e 17 sobre as correções da revisão independente. Depois de cada uma, build e os testes de navegador da página; os de módulos quando existem | **53 de 53 detectadas** na árvore final; arquivos restaurados e conferidos por `git status`. A rodada das 36 foi repetida inteira depois das correções da revisão: 32 detectadas de imediato; 3 não se aplicavam mais, porque a revisão mudou o trecho de código, e foram refeitas sobre o código atual e detectadas; 1 não foi detectada e revelou um teste que dependia do tempo (abaixo, em "Encontrados durante as correções"), corrigido antes de repetir |
| Larguras | `responsive.spec.js` (dentro dos 391) e leitura das capturas em 1440, 1366, 1024, 768, 390 e 360 px | Sem rolagem horizontal nem elemento cortado; nome longo de organização contido no cabeçalho em tela estreita |
| Acessibilidade | axe em cada página nova e em cada estado (vazio, erro, erros de campo, suspensa, inexistente, visitante, link incompleto, seletor aberto, menu da conta aberto); medição própria do contraste que o axe deixa sem decisão | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente |
| Teclado | `keyboard.spec.js` em cada página nova; formulário, seletor e menu operados só com o teclado; destino do foco depois de cada mudança de estado | Toda parada com indicador visível; depois de uma recusa final, de "Já entrei" e de uma saída que falhou, o foco vai para onde a pessoa continua (o botão seguinte, o título ou o menu da conta), e não para o documento |
| Organização suspensa, no ambiente real | Operador de laboratório registrado pelo bloco do [runbook](operations/runbooks/organization-suspension.md), `change_organization_status` com motivo `CUSTOMER_REQUEST`, capturas, operador desabilitado em seguida | Lista e seletor continuam mostrando a organização, rotulada "Suspensa"; a página dela explica a suspensão e não mostra dado nenhum. Feito à mão: o projeto `runtime` não suspende organizações |
| Capturas | Jornada automatizada contra o ambiente real, com a imagem do commit `0b0ed77` | 13 capturas tiradas e lidas uma a uma; 11 versionadas (três da landing refeitas e oito de telas de produto). Só dados sintéticos; nenhum token, e-mail ou segredo. [Política e origem de cada uma](assets/screenshots/README.md) |
| Backend | `./gradlew clean check --no-build-cache --offline` | **2.864 testes** (1.481 unitários e de arquitetura, 1.383 de integração), 0 falhas, 0 ignorados; eram 2.835 (1.478 e 1.357). +29, todos nos testes dos dois commits de código: a entrega das páginas pela aplicação foi de 52 para 77 (`StaticPageDeliveryIntegrationTest`), e os demais são do nome na sessão e do catálogo de páginas |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Achados do Code Review, corrigidos na entrega:**

| Severidade | Achado | Correção |
|---|---|---|
| Média | O smoke test da imagem conferia só `/` e `/home`: uma imagem empacotada sem as quatro páginas novas passaria | A lista de páginas do script tem as seis do catálogo, e cada uma é conferida (servida, política de conteúdo, arquivos que carrega). O procedimento de acrescentar página ganhou esse passo |
| Média | As iniciais do avatar eram texto dentro do botão do menu da conta: o rótulo visível passava a ter letras que o nome acessível não tem (WCAG 2.5.3), e quem usa comando de voz veria letras que não pode dizer | As iniciais são desenhadas pela folha de estilo a partir de um atributo; o nome ao lado continua sendo o rótulo |
| Baixa | O texto da recusa `organization.membership_already_exists` afirmava uma causa que a interface não conhece | Diz só o que se sabe: a participação foi registrada por outro pedido ao mesmo tempo, e onde conferir |
| Baixa | Comentários e um tipo de JSDoc que não correspondiam ao código, em `avatar.js`, `roles.js` e `invitation-page.js` | Corrigidos |
| Baixa | (Documentação) Uma frase dos convites afirmava mais do que os testes provam; o preâmbulo da auditoria do backend não refletia a entrega; um link partido em duas linhas na documentação da interface; a descrição da jornada de capturas dizia que ela falha em qualquer erro de console, e a segunda etapa só observa erros de página | Corrigidos |

**Achados da revisão independente, feita por um revisor sem o contexto da implementação, antes do
primeiro commit.** Todos foram conferidos no código antes de serem corrigidos, e cada correção tem
teste. O revisor não reviu os quatro arquivos de `web-fixture`, o `onboarding.spec.js`, as
diferenças linha a linha de `entry`, `responsive`, `sign-in` e `api-client`, a renderização do CSS
nem a documentação: essas partes foram revistas só por quem as escreveu.

| Severidade | Achado | Correção |
|---|---|---|
| Média | Na página do convite, o link "Pular para o conteúdo" trocava o fragmento do endereço, que é onde o token está: depois de usá-lo, recarregar a página perdia o convite | O fragmento fica reservado ao token: o link move o foco por script, sem mudar o endereço |
| Média | O token era lido uma vez. Abrir outro link de convite na mesma aba muda só o fragmento, o navegador não recarrega, e a página continuava com o token anterior | A página é carregada de novo quando o fragmento muda |
| Média | O texto de ajuda do identificador não correspondia às regras do backend | "É único na plataforma e não pode ser alterado depois." |
| Média | (Teste) Uma asserção sobre "o mesmo botão" era decidida pelo tempo de execução, e não pelo comportamento | Reescrita para não depender do tempo |
| Média | (Testes) O teste da organização suspensa e as asserções de descrição acessível aceitavam textos diferentes dos da página | Conferem a frase exata |
| Baixa | O aviso de sessão encerrada ignorava o destino escolhido pela pessoa e recarregava a página | Segue a escolha |
| Baixa | Depois de uma recusa final e depois de "Já entrei", o foco ficava no documento | Vai para "Ver suas organizações" e para o título |
| Baixa | O botão de aceite era liberado antes de o navegador sair da página: um segundo clique reenviava um convite já usado | Continua ocupado até a saída |
| Baixa | Uma sessão encerrada durante o aceite era anunciada duas vezes, pelo aviso de sessão e pela página | Anunciada uma vez, pelo aviso |
| Baixa | A marca de chegada `created=1` confirmava a criação para qualquer papel, e o endereço era reescrito com um identificador não validado | Confirma só para a proprietária; o endereço é reescrito com o identificador já validado |
| Baixa | A mensagem de `organization.invalid_name` falava só do tamanho, e o backend recusa o nome também por caracteres de controle | Explica as duas causas; o tamanho é contado como o nome é gravado |
| Baixa | "Situação: Ativa" estava fixo no código | Lido de `organization.status`; valor desconhecido aparece como "Não informada" |
| Baixa | Em "Já entrei", uma falha de leitura da sessão era tratada como "sem sessão" | Os dois casos têm textos diferentes |
| Baixa | (Anterior a esta entrega) Depois de uma saída que falhou, o foco ficava no documento | Volta ao botão do menu da conta |
| Baixa | JSDoc falso em `keyboard.spec.js` e `avatar.js`; um auxiliar e uma constante duplicados nos testes | Corrigidos e unificados |

**Encontrados durante as correções:**

| Severidade | Achado | Correção |
|---|---|---|
| Média | A mutação que faz a página de início sair com `location.assign`, em vez de `location.replace`, foi detectada numa rodada e não na seguinte. Uma navegação que o script inicia antes de o documento terminar de carregar substitui a entrada do histórico qualquer que seja a chamada: com respostas rápidas, o teste passava com o defeito | O teste responde a lista de organizações só depois do evento `load`, que é o caso de uma conexão lenta e o único em que a chamada faz diferença. Com a mutação aplicada, falhou em 20 de 20 execuções (desktop e telefone); sem ela, passou em 10 de 10 |
| Baixa | O teste "continua ocupado enquanto o navegador sai" falhou em três tentativas: as asserções do Playwright e a leitura de estado esperam a navegação em curso terminar, e leem a página seguinte | O estado é registrado de dentro da página, por um observador instalado antes de ela carregar |
| Baixa | Uma busca por texto nos testes podia encontrar o item correspondente dentro do seletor fechado do cabeçalho, que está oculto, e esperar por ele até o tempo esgotar | Buscas restritas à região principal da página; a mesma correção foi necessária na jornada de capturas |

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) o destino depois do login
é fixo, `/home`, e nunca vem do navegador; por isso o aceite de convite oferece a entrada em outra
aba, e o token não sai do fragmento da aba original; (2) o contrato da sessão passou a publicar
`displayName`; (3) a organização da tela vem do endereço, e nenhuma "organização atual" é guardada
no navegador; (4) quem é convidado, não participa de nenhuma organização e entra pela outra aba vê
ali o formulário de criação, e conclui o aceite na aba do convite; (5) a confirmação de criação
aparece só para a proprietária, e a de convite aceito mostra o papel recebido; (6) trocar de conta
na página do convite a recarrega; (7) a página de uma organização suspensa usa um título de alerta
e não mostra nenhum dado dela; (8) a captura da antiga página de início foi removida, porque a
página deixou de ter conteúdo próprio.

**Limitações conhecidas (na data da entrega):** o convite era emitido pela API (a tela de emissão foi
integrada depois, com o `WEB-06`, no PR 102); a página da
organização mostra só o papel e os dados básicos, com a nota "Em construção", até as telas de
membros, projetos e tarefas; a suspensão foi validada no ambiente real por laboratório manual e
pelas capturas, e não pelo projeto `runtime`; a recusa `auth.session_expired` real não é
reproduzível nos testes contra o ambiente (depende do prazo da sessão) e é coberta com backend
simulado; o teste que cria organização contra o ambiente real cria uma por execução e é pulado
quando o limite de cinco criações em dez horas se esgota; a pessoa sintética de e-mail não
verificado não foi usada no navegador real (a recusa é coberta com backend simulado e nos testes de
integração do backend); os testes contra o ambiente real rodam localmente, e não no pipeline
(`WEB-12`); só o Chromium é exercitado; leitor de tela e modo de alto contraste não foram
verificados (`WEB-11`); o risco `R-19` (falha de conexão durante o `COMMIT` respondida como `503`)
continua aberto e afeta o texto que a interface mostra nesse caso.

### Landing page (`WEB-03`)

Branch `feat/web-landing-page`, criada da `main` em `9bbfc1a` (merge do PR 98). O desenho da
página, as regras do texto público e a fonte de cada afirmação: [interface web](architecture/WEB_FRONTEND.md),
seção 3.1. Código em `9fb521f` (anel de foco) e `9eeddf5` (landing).

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **589 testes em 17 arquivos**, 0 falhas, 0 ignorados (eram 587). +2: os pares de contraste dos dois tokens novos de destaque e de ícone sobre a faixa escura |
| Build de produção | `npm run build` | `dist/` com `index.html`, `home.html` e `assets/` |
| Navegador sobre o build, backend simulado | `npm run e2e` (Chromium, desktop e telefone) | **162 aprovados, 34 ignorados, 0 falhas** (eram 135 e 31). Os ignorados são os de teclado e a varredura de larguras, que rodam só no projeto de desktop. +27 aprovados e +3 ignorados, todos da landing (`entry.spec.js` foi de 11 para 26 testes): cada seção alcançada pelo cabeçalho e pelo rodapé, parando à distância reservada ao cabeçalho fixo; entrada sempre à vista; limites e preço dos planos sem oferta de compra e com a nota de homologação; regras do convite e títulos dos passos; cada número igual em todos os lugares em que aparece; figuras com legenda própria e descrição fiel; garantias de senha e de auditoria com o seu limite; aviso de disponibilidade antes de tudo; perguntas com mouse e teclado; pontuação; axe sem sessão e com sessão; indicador de foco em toda parada do teclado; página completa sem JavaScript |
| Navegador contra o ambiente real | Imagem construída como no pipeline, `docker compose up --detach --no-build --wait` e `npm run e2e:runtime` | **7 aprovados**, os mesmos sete. O da entrega passou a exigir os seis títulos de seção, para provar que a imagem carrega a landing e não um build antigo da página de entrada |
| Entrega pela aplicação | `curl` de `/` e das folhas de estilo, comparados com o `dist/`; `scripts/smoke-test.sh` | Documento e folhas de estilo idênticos byte a byte aos do build; smoke com 42 verificações aprovadas e nenhuma falha |
| Mutações | 44, aplicadas uma a uma por script (página, estilos da página, script e estilos compartilhados), com build e os testes de navegador depois de cada uma | **44 de 44 detectadas**; arquivos restaurados e conferidos por checksum. 28 sobre conteúdo e layout: âncora ausente no cabeçalho, no rodapé e na seção, limite e preço, validade do convite em cada um dos quatro lugares em que aparece, papel, rótulo e legenda de figura, botão de compra, chamada final que ignora a sessão, cabeçalho que deixa de ser fixo, links de seção no telefone, alvo de toque, contraste na faixa escura e sobre o gradiente, figura mais larga que o telefone, espaço antes de pontuação. 16 das guardas acrescentadas na revisão: anel de foco removido (na landing e na referência do Design System), distância reservada ao cabeçalho removida e encurtada, legenda oculta e legenda sem o aviso, aviso de disponibilidade removido e esvaziado, chamada final e título de passo escritos de novo como ação disponível, preço sem a nota de homologação, descrição da figura com todas as tarefas atribuídas, garantias de senha e de auditoria exageradas, outro limite e outro prazo escritos em algarismos |
| Larguras | `responsive.spec.js` (dentro dos 162) e leitura das capturas em 1440, 1366, 1024, 768, 390 e 360 px, tiradas do ambiente real | Sem rolagem horizontal nem elemento cortado; console sem mensagens; nenhuma requisição à API feita por um visitante sem sessão |
| Acessibilidade | axe na landing com todas as perguntas abertas e o aviso de sessão encerrada e, à parte, para quem já tem sessão; medição própria do contraste que o axe deixa sem decisão | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente; nenhum texto ficou sem medição |
| Teclado | Varredura de todas as paradas da landing e da referência do Design System, comparando cada controle em foco com ele mesmo em repouso; leitura do estilo computado no ambiente real | Toda parada com indicador e nenhuma parada sem visitar. Botões em foco: `box-shadow` de 2 px na cor da superfície e 4 px na cor de foco. Sem a regra do anel (mutação), o teste falha e lista os botões como paradas sem indicador |
| Sem JavaScript | `entry.spec.js`, contexto com scripts desabilitados | Página completa: título, entrada, seis títulos de seção, aviso de disponibilidade, legendas, perguntas e âncoras |
| Backend | `./gradlew clean check --no-build-cache --offline` | Nenhum arquivo do backend mudou. Gate completo executado com a árvore desta entrega: **2.835 testes** (1.478 unitários e de arquitetura, 1.357 de integração), 0 falhas, 0 ignorados, o mesmo total da `main` |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Achados do Code Review, corrigidos na entrega:**

| Severidade | Achado | Correção |
|---|---|---|
| Média | Só o axe conferia o contraste, e ele deixa sem decisão o texto sobre gradiente e o texto da cor do próprio fundo: um título na cor da faixa escura passava como "a revisar" | O verificador comum mede esses casos no navegador e reprova o que fica abaixo do mínimo ou o que não consegue medir |
| Baixa | O limite do FREE e a validade do convite aparecem em vários lugares (texto, figura, descrição da figura) e só alguns eram conferidos | Teste que confere cada ocorrência e recusa outro prazo ou limite escrito em algarismos |
| Baixa | O Prettier do projeto ignora espaço em branco no HTML e move a pontuação que segue um elemento em linha: a página mostrava "e-mails :" | Pontuação dentro do elemento; teste que procura espaço antes de pontuação no texto renderizado |
| Baixa | Cartões dos planos com alturas diferentes, perguntas centralizadas, botões da apresentação com larguras diferentes no telefone, `theme-color` alterado por engano e um `id` sem uso | Corrigidos |
| Baixa | O teste contra a aplicação real não provava que a imagem carregava a landing | Exige os seis títulos de seção |
| Baixa | A captura de uma seção saía com o cabeçalho fixo desenhado por cima | Seção recortada da captura da página inteira |
| Baixa | Gradiente com parada ilegível fazia a medição cair na cor de baixo, que o gradiente cobre | Reportado como não medido, e o teste falha |

**Achados da revisão independente, feita por um revisor sem o contexto da implementação, antes do
primeiro commit.** A revisão cobriu o código da interface e os testes; a documentação desta entrega
foi revista só por quem a escreveu. Cada achado foi conferido antes de ser corrigido, e a correção
do anel de foco foi medida no navegador contra o ambiente real.

| Severidade | Achado | Correção |
|---|---|---|
| Alta | A página anunciava um fluxo que a interface ainda não oferece. A chamada final dizia "Entre com a sua conta, crie a organização e convide a equipe", os passos da colaboração eram escritos como ações, e as figuras mostravam telas que não existem. Quem entra hoje encontra só a página de início | Aviso "Em construção" como primeira coisa do conteúdo; legendas "Ilustração com dados de exemplo. Esta tela ainda não está disponível."; primeira pergunta "O que já funciona nesta versão?"; chamada final reescrita; títulos dos passos descritivos. Um teste para cada um, com mutação |
| Alta | Botões primário e secundário sem indicador de foco do teclado, **desde o `WEB-01`**. A sombra de repouso deles é declarada fora de camada de cascata e vence o anel do Bootstrap, que fica em camada, seja qual for a especificidade. O teste aceitava qualquer `box-shadow` no controle em foco, e um botão com sombra de repouso sempre tem um | Anel declarado pelo tema, fora de camada. O teste compara o controle em foco com ele mesmo em repouso (`tests/e2e/support/focus.js`), na referência do Design System e na landing. Commit próprio (`9fb521f`) |
| Média | O verificador de contraste media só as paradas do gradiente, e o ponto mais escuro pode ficar entre duas; ignorava `opacity`; juntava os seletores de um elemento dentro de frame ou de shadow tree, o que selecionaria outro elemento ou nenhum | Gradiente percorrido em 32 passos entre paradas; opacidade reduzida, gradiente fora de sRGB e elemento em frame ou shadow tree reportados como não medidos; comentário corrigido |
| Média | O teste "leva a cada seção pelo cabeçalho" não podia falhar pelo motivo que o comentário dava: media o título, que fica bem abaixo do topo da seção, durante a rolagem suave, e era pulado no telefone | Mede a borda da própria seção contra a distância reservada ao cabeçalho, com a rolagem instantânea, e repete pelos links do rodapé no telefone. Duas mutações (distância removida e encurtada) provam a guarda |
| Média | O preço do PRO aparecia como fato público, e a decisão `GOV-38` o aprova só para desenvolvimento e homologação, sem cobrança real | Nota ao lado dos planos e na resposta sobre o PRO: é o valor definido para a homologação e nenhuma cobrança é feita. Teste com mutação |
| Média | Cinco textos diferentes do que o sistema garante ou do que estava desenhado: a descrição da figura dizia "cada uma com responsável" e uma tarefa não tem; "Nenhuma senha guardada no Nexus", quando o provedor de identidade do produto guarda a senha; auditoria que "não pode ser editada", quando quem administra o banco pode; fim do PRO acima do limite sem dizer o que acontece; "pela própria plataforma" | Textos refeitos e travados por teste: "A senha não passa pela aplicação", "A aplicação não consegue editar nem apagar um registro", o que acontece com projetos acima do limite, descrição fiel da figura |
| Baixa | Comentários falsos ou em tom de diário de desenvolvimento em três arquivos | Corrigidos |
| Baixa | Testes que prometiam mais do que conferiam: expressão dos prazos estreita demais, legendas contadas e não ligadas a cada figura, nome de teste impreciso, axe só no estado sem sessão | Expressões ampliadas, legenda conferida figura a figura, nome corrigido, axe nos dois estados de sessão |
| Baixa | Cores primitivas e um valor solto (`44rem`) usados direto na página; uma classe sem regra | Quatro tokens semânticos novos, com os pares de contraste no teste de tokens; token de largura; classe removida |

**Encontrados durante as correções:**

| Severidade | Achado | Correção |
|---|---|---|
| Baixa | O verificador de contraste refeito reprovou 22 testes da referência do Design System: a seta de uma seleção e o ícone de validação de um campo são imagens de fundo | Marca sem repetição e menor que um quarto do controle é tratada como ao lado do texto; imagem maior ou repetida continua reprovando. Limite registrado na [interface web](architecture/WEB_FRONTEND.md), seção 3 |
| Baixa | A varredura de teclado da landing dizia cobrir todas as paradas e não provava | O auxiliar devolve as paradas que nunca receberam foco, e o teste exige a lista vazia. Conferido reduzindo o número de teclas: com 12 teclas em vez de 40, o teste falha e lista as 11 paradas que faltaram |
| Baixa | Tokens novos inseridos no meio do bloco de texto, com o comentário cobrindo os de link | Reordenados |
| Baixa | (Documentação) As capturas de página inteira da landing têm 9.234 px de altura no desktop e 16.040 px no telefone, em pixels de dispositivo: incorporadas ao README e à documentação da interface, empurrariam o resto do conteúdo para muito abaixo | O README e a documentação mostram a primeira tela (1440 × 900 e 390 × 844); a página inteira em 1440 px fica versionada e é referenciada por link |

**Decisões tomadas nesta entrega, para conhecimento do responsável:** (1) o aviso "Em construção" e
as legendas "Esta tela ainda não está disponível." são texto visível ao visitante; saem conforme as
telas forem entregues; (2) o preço do PRO fica na página, qualificado como valor de homologação;
(3) a correção do anel de foco, defeito do `WEB-01`, entrou neste PR porque derruba o critério
"acessível" da própria landing.

**Limitações conhecidas:** as figuras de produto são ilustrações rotuladas, e não capturas; a página
descreve capacidades cujas telas chegam de `WEB-04` a `WEB-10`; preço e limites são texto da página
até o catálogo trazer o preço; o realm local não tem cadastro aberto, e a página diz isso; abaixo de
992 px os links de seção ficam só no rodapé; a medição de contraste é uma amostragem sobre estilos
computados e não enxerga um elemento desenhado entre o texto e o fundo; modo de alto contraste do
sistema, Safari e leitor de tela não foram verificados (`WEB-11`); os testes de navegador rodam só
no Chromium.

### Cliente HTTP e componentes compartilhados (`WEB-02`)

Branch `feat/web-http-client-and-components`, criada da `main` em `6915497` (merge do PR 97). O
contrato da camada e o porquê de cada regra: [interface web](architecture/WEB_FRONTEND.md), seção 5.

| Verificação | Comando | Resultado |
|---|---|---|
| Lint da interface | `npm run lint` (ESLint, Stylelint, html-validate, Prettier) | Sem achados |
| Testes de módulos | `npm test` (Vitest 5.1.2, jsdom) | **587 testes em 17 arquivos**, 0 falhas, 0 ignorados |
| Evolução sobre os 148 do `WEB-01` | Títulos dos testes da `main` comparados com os da branch (relatório JSON do Vitest nas duas árvores) | **+439.** 441 acrescentados: 285 em oito arquivos novos (`error-messages` 82, `session-recovery` 78, `cursor-pager` 34, `form` 28, `organization-scope` 25, `cancellation` 17, `pagination` 14, `idempotency` 7) e 156 nos existentes. Dois substituídos, porque o contrato mudou: o cliente deixou de repassar o sinal de quem chama (agora o combina com o limite de tempo), e "repassa o sinal" virou "cancela a requisição enviada quando quem chamou cancela" e "termina com o motivo exato do cancelamento". Nenhum outro título da `main` deixou de existir |
| Build de produção | `npm run build` | `dist/` com `index.html`, `home.html` e `assets/` |
| Navegador sobre o build, backend simulado | `npm run e2e` (Chromium, desktop e telefone) | **135 aprovados, 31 ignorados, 0 falhas** (eram 88 e 26). Os ignorados são os de teclado e a varredura de larguras, que rodam só no projeto de desktop. +47: formulário com envio (um único envio com dois Enter, conferido pelo contador de envios; erro de campo com foco e descrição acessível; recusa do servidor sem texto do servidor na tela; alerta de quota; resultado desconhecido), estado de erro, paginação por teclado com foco preservado, aviso de sessão encerrada como diálogo (foco, `Esc`, fechamento sozinho, outra identidade com o diálogo aberto e depois de fechado, sessão ainda ausente, serviço indisponível, nenhuma requisição antes da simulação) e dentro de um diálogo já aberto (um só diálogo na tela, conteúdo digitado preservado, teclado preso no diálogo, rolagem da página travada e devolvida, retomada e fechamento normais), painel lateral que abre com a sessão já encerrada (aviso dentro do painel ainda abrindo e antes do corpo dele, nenhum diálogo por cima, foco na entrada quando a abertura termina, teclado preso no painel, retomada com o foco no painel, fechamento), foco devolvido ao botão ocupado quando é liberado e axe nas páginas e estados novos |
| Navegador contra o ambiente real | `docker compose up --detach --no-build --wait` e `npm run e2e:runtime` | **7 aprovados** (eram 4). Os três novos rodam os módulos do cliente contra a aplicação e o Keycloak reais: (1) alteração com token CSRF e `If-Match`, `412` com a versão antiga, `428` sem versão, nenhum cabeçalho `Authorization`, web storage vazio; (2) lista de auditoria percorrida por cursor, cursor recusado com `400` e retomada, organização alheia com `404 tenant.not_found`; (3) sessão apagada no meio do trabalho: dois `401`, um único diálogo, entrada em outra aba sem `window.opener`, diálogo fechado ao voltar, estado em memória da página intacto. Reexecutados depois das correções das duas revisões independentes, com a imagem reconstruída a partir do build final (`assets/home-CDR8LoBu.js`, conferido na resposta da aplicação), junto com `scripts/smoke-test.sh` (aprovado). Uma execução intermediária do cenário (3) falhou por defeito do ambiente de teste, e não do código: um servidor de desenvolvimento aberto para uma sondagem manual tinha ficado em execução e foi reaproveitado com módulos duplicados pelo recarregamento a quente; encerrado o servidor, as duas suítes de navegador foram repetidas em servidores novos |
| Mutações | 96, aplicadas uma a uma por script, com os testes de módulos depois de cada uma | **96 de 96 detectadas**; arquivos restaurados e conferidos por checksum. Sessão encerrada 37 (outra identidade aceita, identidade conferida só com aviso na tela, segundo diálogo sobre um diálogo aberto, aviso que sobrevive ao diálogo, leitura depois de parar ou em segundo plano, aviso desenhado no corpo que a tela redesenha, aviso removido ainda dado como visível, sobreposição abrindo não acompanhada, abertura ou fechamento cancelado ignorado, primeira sobreposição escolhida em vez da última, foco lido só na chegada do `401`, foco devolvido para trás da sobreposição, retorno durante uma leitura descartado ou lido duas vezes, entre outras), cliente HTTP 13 (repetição depois da recusa de CSRF retirada, token CSRF não enviado, `401` esperado anunciado como sessão perdida, resposta versionada sem `ETag` aceita, cancelamento anterior ao envio ignorado, limite de tempo que nunca dispara, `Idempotency-Key` sem validação, qualquer destino aceito, `If-Match` aceito em leitura, sessão perdida marcada sem observador ou nunca marcada, resposta de `HEAD` lida como corpo, toda recusa tratada como sem corpo), formulário 8, `problem` 8 (veredito do `503` em três variações, formato do código de suporte, recusa a `HEAD` sem corpo, perda de sessão anunciada), mensagens 5, controle de paginação 5, botão ocupado 5 (foco devolvido, foco tomado de onde foi, foco que nunca teve), escopo 3, paginação por cursor 3, cancelamento 3, estado de erro 3, regras de lint 2 e uma em `idempotency`. Duas rodadas tiveram sobreviventes, e nos dois casos o defeito era do teste ou do código, não da mutação: na primeira entrega, uma verificação redundante no componente de sessão (removida); depois da segunda revisão, dois testes fracos (o do foco devolvido para trás da sobreposição e o da saída anterior à leitura), reforçados antes da rodada final |
| Larguras | `responsive.spec.js` (dentro dos 135) | 1440, 1366, 1024, 768, 390 e 360 px sem rolagem horizontal nem elemento cortado, com as seções novas da referência |
| Acessibilidade | axe nas páginas e nos estados novos (lista paginada nas páginas 1 e 2, diálogo de sessão aberto, aviso de sessão dentro de um diálogo da página e dentro de um painel que acabou de abrir) | Sem violação nas regras WCAG 2.1 A e AA verificáveis automaticamente |
| Backend | `./gradlew clean check --no-build-cache --offline` | Nenhum arquivo do backend mudou. Gate completo executado com a árvore desta entrega: **2.835 testes** (1.478 unitários e de arquitetura, 1.357 de integração), 0 falhas, 0 ignorados, o mesmo total da `main` |
| Dependências | `npm audit --audit-level=high` | 0 vulnerabilidades; `package.json` e `package-lock.json` inalterados |

**Achados do Code Review, corrigidos na entrega:**

| Severidade | Achado | Correção |
|---|---|---|
| Alta | A garantia de "só a resposta mais recente" valia apenas para a tarefa que respeitasse o sinal de cancelamento: uma tarefa cuja resposta já tinha chegado, ou que ignorasse o sinal, ainda entregava o resultado antigo por cima do novo | `createLatestOnly` encerra a espera assim que a tarefa é substituída e confere de novo, depois de a tarefa terminar, se ela foi substituída; teste com tarefa que ignora o sinal e cuja resposta já tinha chegado |
| Alta | O escopo de organização aceitava um recurso que saía do caminho da organização (`/../../outra`, recurso sem barra inicial): a requisição iria para outro endereço com a aparência de estar dentro do escopo. O backend continuaria negando, mas a garantia do módulo seria falsa | O recurso é resolvido como endereço e precisa continuar sob o caminho da organização; identificador que não é UUID é recusado na criação do escopo; 25 testes |
| Média | O diálogo de sessão encerrada não fechava quando a pessoa voltava com a sessão restabelecida enquanto ele ainda abria: o Bootstrap ignora o pedido de fechar durante a animação de abertura. Encontrado pelo teste de navegador | O pedido de fechar é lembrado e cumprido quando a abertura termina; dois testes de módulo que reproduzem a situação |
| Média | A busca de mensagem por código usava acesso direto ao objeto: um código como `constructor` ou `__proto__` devolveria uma propriedade herdada em vez de um texto | Consulta só a propriedades próprias; teste com `constructor`, `toString`, `__proto__` e `hasOwnProperty`, nos códigos de erro e nos de campo |
| Média | Duas mensagens afirmavam mais do que a interface sabe. A de resultado desconhecido dizia que a resposta não chegou, e ela pode ter chegado como `500`; a de sessão encerrada prometia que nada seria perdido | Textos refeitos: "não recebemos a confirmação do servidor, então não sabemos se a alteração foi salva", e a orientação de entrar em outra aba "para não perder o que você fez nesta página" |
| Baixa | O código de suporte aparecia em todo erro, inclusive nos que a pessoa resolve sozinha (campo inválido, sem permissão) | Só em falha do serviço (`5xx`) e em resposta inesperada |
| Baixa | O texto padrão de `409` supunha uma causa (item alterado por outra pessoa) que nem todo conflito tem | Texto neutro; a tela nomeia a causa pelo código |
| Baixa | Ao trocar de página, o botão clicado ficava desabilitado e o foco do teclado caía no início do documento | O foco fica no controle de paginação; teste de navegador com teclado |
| Baixa | Lista dentro de cartão pintada com a cor de fundo da página; botões de diálogo quebrados em duas linhas desalinhadas no telefone | Tema da lista sobre a superfície que a contém; botões empilhados abaixo de 576 px |
| Baixa | Um utilitário sem uso e um teste que deixava um temporizador de aviso pendente para o teste seguinte | Utilitário removido; temporizadores encerrados no fim de cada teste |

**Achados da revisão independente, feita por um revisor sem o contexto da implementação sobre o
código da interface, e corrigidos antes do primeiro commit.** Nenhum achado alto. O revisor rodou
o lint e os testes de módulos; não rodou o navegador nem revisou CSS e documentação.

| Severidade | Achado | Correção |
|---|---|---|
| Média | Uma alteração respondida com `503` era tratada como "resultado desconhecido", contra o contrato: as 32 respostas `503` do `openapi/nexus-api.yaml` dizem "nada foi alterado e o pedido pode ser repetido". A pessoa era mandada conferir algo que com certeza não tinha acontecido, e ficava sem o botão de tentar de novo | O `503 platform.dependency_unavailable` da aplicação é um veredito e pode ser repetido. Um `503` sem esse código (escrito por algo na frente da aplicação) e qualquer outro `5xx` continuam sem veredito. Testes nos três módulos envolvidos |
| Média | A identidade só era conferida com o diálogo de sessão aberto. Fechado o diálogo, outra pessoa podia entrar por outra aba, e a página antiga, ainda com os dados de quem saiu, passava a agir em nome dela | A sessão é lida a cada retorno à aba, com ou sem aviso na tela; identidade diferente leva a página ao início. Efeito colateral aceito e documentado: voltar à aba conta como atividade para o limite de 30 minutos |
| Média | O diálogo de sessão abria por cima de um diálogo ou painel já aberto, o que o Bootstrap não suporta: o segundo toma a armadilha de foco e o bloqueio de rolagem do primeiro e não os devolve. Latente, porque nenhuma tela de produto abre diálogo ainda | Com um diálogo ou painel aberto, o aviso é desenhado dentro dele, com as mesmas duas saídas, e some com ele. Nenhuma API privada do Bootstrap usada; testes de módulo e de navegador, inclusive o do teclado preso no diálogo |
| Baixa | O erro de um campo não era lido quando o foco já estava nele (Enter pressionado no próprio campo) | A mensagem se anuncia (`role="alert"`) só nesse caso; nos demais a leitura vem da mudança de foco |
| Baixa | O formulário ficava em silêncio em todo `401`, supondo que a página observava a sessão; a de início não observa | O cliente marca o erro quando o entregou a um observador, e o formulário só se cala nesse caso |
| Baixa | Mensagem de validação local para um nome que não é campo do formulário se perdia | Vai para o alerta acima dos campos |
| Baixa | Comentário afirmava que os ouvintes dos sinais eram removidos quando qualquer um cancelava; só o que disparou era | O código passou a fazer o que o comentário diz; dois testes |
| Baixa | `HEAD` nunca terminava com sucesso: a resposta sem corpo era lida como JSON | `HEAD` responde `null` |
| Baixa | O código de suporte ia para a tela sem conferência de formato | Só no formato que o backend emite (8 a 64 caracteres); cinco testes com valores hostis |
| Baixa | Dois testes não provavam o que diziam: o de "um envio com Enter" não contava envios, e o de resposta atrasada usava um transporte simulado que já recusava no cancelamento | O primeiro confere o contador de envios; o segundo usa um transporte que ignora o cancelamento, de modo que só o escopo retém a resposta |
| Baixa | Quando o controle de paginação sumia com o foco (a lista encolheu para uma página), o foco caía no início do documento | O controle recebe a lista e devolve o foco a ela; três testes |

**Achados da segunda revisão independente, feita por outro revisor sem o contexto da implementação
depois das correções da primeira, também antes do primeiro commit.** Cada achado foi conferido no
código, no código-fonte do Bootstrap 5.3.9 e, quando dependia do navegador, numa sondagem em
Chromium, antes de qualquer correção. Nove corrigidos; um é do backend e permanece como risco.

| Severidade | Achado | Correção |
|---|---|---|
| Alta | O aviso de sessão dentro de um diálogo ou painel era inserido no corpo (`.modal-body`), que é a área que a tela redesenha. Um redesenho apagava o aviso, e os `401` seguintes não desenhavam outro, porque o componente ainda o dava como visível: a pessoa ficava sem explicação nenhuma | O aviso fica antes do corpo, fora da área redesenhada. Um aviso que saiu da página sem ter sido fechado conta como ausente, e o próximo `401` desenha outro. Testes com redesenho do corpo, sobreposição sem corpo e aviso removido |
| Alta | Uma sobreposição ainda abrindo não era vista: o Bootstrap só marca o diálogo como aberto no fim da transição. O `401` do que um painel carrega ao abrir abria o diálogo de sessão por cima dele, justamente o caso que a correção da primeira revisão queria impedir | As sobreposições são acompanhadas pelos eventos de abertura e fechamento do Bootstrap; abertura cancelada e fechamento cancelado são respeitados, e a que está fechando deixa de contar. 24 testes de módulo com `Modal` e `Offcanvas` reais e quatro de navegador com um painel que abre com a sessão encerrada |
| Média | O foco não voltava para o controle que a pessoa usava. Lido na chegada do `401`, o elemento ativo já era o `body`, porque o botão que enviou o formulário estava desabilitado. Confirmado em Chromium: o foco sai em um quadro, sem evento de entrada, e não volta quando o botão é reabilitado | O controle é lembrado enquanto o foco se move. O botão ocupado retoma o foco quando é liberado, se o foco não foi para outro lugar. Teste de navegador com teclado |
| Média | Uma falha de conexão na fase de `COMMIT` também é respondida com `503 platform.dependency_unavailable`, e nesse caso a alteração pode ter sido gravada; a interface a trata como "nada foi alterado" | **Não corrigido nesta entrega:** o defeito é do backend e já estava registrado como risco `R-19`, com a correção proposta. O comentário do código passou a declarar a lacuna. Aguarda decisão do responsável |
| Baixa | Voltar à aba durante uma leitura de sessão em curso era ignorado: quem tivesse entrado nesse intervalo só seria visto no retorno seguinte | A sessão é lida de novo quando a leitura termina, se a pessoa saiu e voltou no meio. Os dois eventos de um mesmo retorno continuam valendo uma leitura só; cinco testes |
| Baixa | Com a sessão encerrada, a região que não carregou se anunciava junto com o aviso da página (dois anúncios para o mesmo fato) e não oferecia carregar de novo | `401` aceita nova tentativa numa região, porque a sessão volta quando a pessoa entra em outra aba; a região não se anuncia quando a página já anunciou |
| Baixa | A recusa a um `HEAD`, que não tem corpo, era descrita como falha inesperada, qualquer que fosse o status | Descrita pelo status (`client.refusal_without_body`), só quando a resposta é da aplicação |
| Baixa | Três comentários afirmavam mais do que o código faz (um modal sobre outro perderia o bloqueio de rolagem, e só perde a armadilha de foco; "o único valor" do servidor que chega à tela, e são dois; o destino da mensagem de um campo que o formulário não tem), e um teste de navegador conferia a rolagem por uma classe que não tem efeito no Bootstrap 5.3.9 | Comentários corrigidos. O teste confere o `overflow` do `body` com o diálogo aberto e depois de fechado |
| Baixa | Regras de CSS de `.pagination` e `.page-link` sem uso: o controle de paginação não usa essas classes | Removidas, com a referência a elas no teste de larguras |
| Baixa | Um teste do formulário não provava a metade "nem o valor" do próprio título | Valor distintivo, campo que o formulário não tem, e conferência do texto e do HTML gerado |

**Achados próprios durante essas correções e no envio:**

| Severidade | Achado | Correção |
|---|---|---|
| Baixa | Fechado o aviso dentro de uma sobreposição, o foco era devolvido ao controle lembrado mesmo quando ele estava atrás dela (a linha que abriu o painel), para a armadilha de foco trazê-lo de volta em seguida | O foco fica na sobreposição quando o controle lembrado está fora dela |
| Baixa | Um filtro no componente de sessão protegia de um caso que não pode ocorrer (o diálogo do próprio aviso ser escolhido como sobreposição da página, o que só aconteceria com um aviso já na tela, e então nenhum outro é desenhado) | Filtro removido; o comentário explica por que o caso não existe |
| Baixa | Um teste de navegador novo teclava antes de o painel terminar de abrir e acusava uma fuga de teclado que não existe. Sondagem em Chromium: aberto, o painel contém o teclado, com e sem o aviso | O teste espera o fim da abertura, que é quando o Bootstrap passa a conter o teclado |
| Baixa | O gate pré-push recusou a primeira tentativa de envio: o Gitleaks classificou como credencial dois literais de teste (`generic-api-key`), uma chave de idempotência fixa de 32 caracteres atribuída a `idempotencyKey` em `tests/unit/http-client.test.js`. Não era segredo, e nada foi publicado | Os dois testes passaram a usar `newIdempotencyKey()`, a chave que a interface realmente gera, e o commit local foi refeito sem os literais. Nenhuma exceção nem supressão no scanner; a varredura do commit refeito não tem achados |

**Limitações desta entrega:** nenhuma tela de produto consome a camada ainda, então a prova é dos
módulos, da página de referência e dos três cenários contra a aplicação real, não de uma jornada;
os cenários contra a aplicação real carregam os módulos pelo servidor de desenvolvimento, não pelo
pacote de produção, porque o pacote ainda não contém tela que os use; depois de entrar de novo na
mesma aba a pessoa cai na página de início, não onde estava (`WEB-04`); os textos são só em
português e os textos genéricos por status servem de reserva, cabendo a cada tela dar o texto do
seu caso pelo código; só Chromium; entre a entrada de outra pessoa por outra aba e o retorno a
esta aba não há conferência de identidade, o que hoje não tem efeito porque nenhuma página faz
requisição sem ação da pessoa; a repetição de uma alteração depois de um `503` da aplicação se apoia
na frase do contrato, que tem a exceção registrada no risco `R-19`; o aviso de sessão só enxerga
diálogo e painel feitos com `Modal` e `Offcanvas` do Bootstrap, que é o único modo permitido pela
diretriz de frontend. O que não foi executado está na tabela "Não executado".

### Verificação da `main` depois do PR 128

Sobre `5169268`, merge do refinamento visual (`feat/visual-identity-refinement`, `GOV-47`) feito pelo responsável em 2027-01-02, às
17:22 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 8afd0a2 5169268` | Vazio: a `main` é igual ao último commit revisado no PR 128 |
| Pipeline de `5169268` | GitHub Actions, check runs do commit | 10 de 10 com sucesso na primeira execução, o último concluído às 17:43 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 17:43 UTC |

### Verificação da `main` depois do PR 127

Sobre `ca45aeb`, merge dos comentários em português (`docs/technical-comments-in-portuguese`, `GOV-42`) feito pelo responsável em
2027-01-02, às 16:28 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 1e49680 ca45aeb` | Vazio: a `main` é igual ao último commit revisado no PR 127 |
| Pipeline de `ca45aeb` | GitHub Actions, check runs do commit | 10 de 10 com sucesso na primeira execução, o último concluído às 16:45 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 16:46 UTC |

### Verificação da `main` depois do PR 126

Sobre `0fc3072`, merge do cartão de débito pelo PagBank (`feat/pagbank-debit-card-3ds`, `PAY-09`) feito pelo responsável em
2027-01-02, às 15:45 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 0ffa4f2 0fc3072` | Vazio: a `main` é igual ao último commit revisado no PR 126 |
| Pipeline de `0fc3072` | GitHub Actions, check runs do commit | 10 de 10 com sucesso na primeira execução, o último concluído às 16:02 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 16:03 UTC |

### Verificação da `main` depois do PR 125

Sobre `552c732`, merge da tela de contratação (`feat/checkout-and-payment-tracking`, `WEB-09`) feito pelo responsável em
2027-01-02, às 13:08 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff f827d49 552c732` | Vazio: a `main` é igual ao último commit revisado no PR 125 |
| Pipeline de `552c732` | GitHub Actions, check runs do commit | **Reprovado na primeira execução**, em um teste de navegador; 10 de 10 com sucesso depois de repetir o job, o último às 13:45 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 13:46 UTC |

**A falha da primeira execução.** No job `Frontend lint, tests and build`, 1.664 testes passaram e um falhou:
`responsive.spec.js`, "invitation fits 1366 px". A última linha do teste guarda uma imagem da página, e o Chromium
respondeu `Unable to capture screenshot`. Todas as conferências de layout do teste já tinham passado, e a mesma
árvore havia passado inteira no PR 125.

- **O que foi tentado:** 320 execuções do teste e 2.122 capturas isoladas, com a CPU saturada. Nenhuma falhou.
- **O que não se sabe:** a causa dentro do navegador. Por isso o teste não foi alterado: uma correção sem causa
  demonstrada só esconderia a próxima falha.
- **O que foi feito:** o job foi repetido uma única vez. Se a falha voltar, ela é tratada como defeito, e não repetida.

### Verificação da `main` depois do PR 124

Sobre `60aa365`, merge do cartão de crédito pelo PagBank (`feat/pagbank-credit-card-checkout`, `PAY-08`) feito pelo
responsável em 2027-01-02, às 10:05 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 5c7f869 60aa365` | Vazio: a `main` é igual ao último commit revisado no PR 124 |
| Pipeline de `60aa365` | GitHub Actions, check runs do commit | 10 de 10 com sucesso, o último concluído às 10:22 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 10:23 UTC |

### Verificação da `main` depois do PR 123

Sobre `bb68b79`, merge do Pix pelo PagBank (`feat/pagbank-pix-checkout`, `PAY-07`) feito pelo responsável em 2027-01-02, às
05:52 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 8ea6acc bb68b79` | Vazio: a `main` é igual ao último commit revisado no PR 123 |
| Pipeline de `bb68b79` | GitHub Actions, check runs do commit | 10 de 10 com sucesso, o último concluído às 06:11 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 06:14 UTC |

### Verificação da `main` depois do PR 122

Sobre `0d9adee`, merge da privacidade e da observabilidade financeira (`feat/financial-observability-and-privacy`) feito pelo
responsável em 2026-12-31, às 08:28 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff beb3bd4 0d9adee` | Vazio: a `main` é igual ao último commit revisado no PR 122 |
| Pipeline de `0d9adee` | GitHub Actions, check runs do commit | 10 de 10 com sucesso, o último concluído às 08:46 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum em 2027-01-02, às 05:04 UTC |

### Verificação da `main` depois do PR 121

Sobre `c69a4aa`, merge do histórico do projeto (`feat/project-history`, `PRJ-06`) feito pelo responsável em 2026-12-31, às
03:18 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 185b9d5 c69a4aa` | Vazio: a `main` é igual ao último commit revisado no PR 121 |
| Pipeline de `c69a4aa` | GitHub Actions, check runs do commit | 10 de 10 com sucesso, o último concluído às 03:35 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 03:44 UTC |

### Verificação da `main` depois do PR 120

Sobre `607ca82`, merge do resultado desconhecido de uma gravação (`fix/unknown-write-outcome`, `R-19`) feito pelo responsável em
2026-12-31, às 01:13 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 856cbfe origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 120 |
| Pipeline de `607ca82` | GitHub Actions, check runs do commit | 10 de 10 com sucesso, o último concluído às 01:32 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 01:26 UTC |

Com a integração, o risco `R-19` está encerrado. O que ficou de fora está dito na linha dele, na tabela de riscos.

### Verificação da `main` depois dos PRs 118 e 119

Integrados pelo responsável em 2026-12-30: o 118 (`feat/payment-notifications`) às 21:39 UTC e o 119
(`docs/blueprint-adherence-audit`, com o `R-20` e a auditoria) às 22:05 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff <head do PR> <merge>` | Vazio nos dois: a `main` é igual ao último commit revisado de cada PR |
| Pipeline de `fe5b28b` | GitHub Actions, check runs do commit | 10 de 10 com sucesso |
| Pipeline de `6ad266b` | Idem | 10 de 10 com sucesso, o último concluído às 22:20 UTC |
| PRs abertos | `GET /pulls?state=open` | Nenhum às 23:10 UTC |

O merge não muda os indicadores: `PAY-05` continua `Entregue para revisão` até o aceite do responsável.

### Verificação da `main` depois do PR 117

Sobre `b6a46f5`, merge do histórico de pagamentos (`feat/payment-history`, `PAY-10`) feito pelo responsável em
2026-12-30, às 04:53 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 0180c78 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 117 |
| Pipeline do commit de merge | GitHub Actions, check runs de `b6a46f5` | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52682470361) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52682470413): 10 de 10 com sucesso |
| Interface | `Frontend lint, tests and build` | 1.821 testes de módulos; 1.369 testes de navegador aprovados, 233 ignorados, 0 falhas |
| Imagem e ambiente | `Container image, vulnerability scan and smoke test` | Imagem construída e verificada; smoke test com 64 verificações `PASS` |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `PAY-10` continua `Entregue para revisão` até o aceite do responsável, incluída a decisão de mostrar no histórico o
dinheiro que divergiu e o que voltou. Os indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 116

Sobre `fb1aaa1`, merge do fim do PRO na trilha de auditoria (`feat/paid-period-end-audit`, última parte do
`PAY-06`) feito pelo responsável em 2026-12-30, às 01:56 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff a4452e4 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 116 |
| Pipeline do commit de merge | GitHub Actions, check runs de `fb1aaa1` | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52658658758) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52658658806): 10 de 10 com sucesso |
| Interface | `Frontend lint, tests and build` | 1.821 testes de módulos; 1.369 testes de navegador aprovados, 233 ignorados, 0 falhas |
| Imagem e ambiente | `Container image, vulnerability scan and smoke test` | Imagem construída e verificada; smoke test com 64 verificações `PASS` |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

Com isso, tudo o que o `PAY-06` previa está em `main`. O item continua `Entregue para revisão` até o aceite do
responsável, e os indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 115

Sobre `6e93829`, merge do tratamento operacional dos pagamentos (`feat/payment-operational-treatment`, segunda
parte do `PAY-06`) feito pelo responsável em 2026-12-30, às 00:28 UTC.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff cf7b3e1 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 115 |
| Pipeline do commit de merge | GitHub Actions, check runs de `6e93829` | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52646055576) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52646055521): 10 de 10 com sucesso |
| Interface | `Frontend lint, tests and build` | 1.369 testes de navegador aprovados, 233 ignorados, 0 falhas |
| Imagem e ambiente | `Container image, vulnerability scan and smoke test` | Imagem construída e verificada; smoke test com 64 verificações `PASS` |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `PAY-06` continua `Em andamento` até a auditoria automática do fim do PRO. Os indicadores do projeto não mudam
por causa do merge.

### Verificação da `main` depois do PR 114

Sobre `d78cb9c`, merge da correção da linha de seções no telefone (`fix/section-nav-late-typeface`) feito pelo
responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 6da9e9e origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 114 |
| Pipeline do commit de merge | GitHub Actions, check runs de `d78cb9c` | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52627862325) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52627862280): 10 de 10 com sucesso |
| O job que tinha falhado no merge do PR 113 | `Frontend lint, tests and build` | 1.369 testes de navegador aprovados, 233 ignorados, 0 falhas |
| O job que não tinha rodado | `Container image, vulnerability scan and smoke test` | Imagem construída e verificada; smoke test com 64 verificações `PASS` |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

Com isso a `main` volta a ter o pipeline verde, agora com a reconciliação dos pagamentos (PR 113), cuja imagem
não tinha sido verificada no próprio merge. Os indicadores do projeto não mudam.

### Verificação da `main` depois do PR 113

Sobre `6f5acb0`, merge da reconciliação dos pagamentos sem desfecho (`feat/payment-reconciliation`, primeira
parte do `PAY-06`) feito pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 0018064 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 113 |
| A mesma árvore antes do merge | Checks do PR 113 em `0018064` | 11 de 11 com sucesso, incluído o teste que depois falhou |
| Pipeline do commit de merge | GitHub Actions, check runs de `6f5acb0` | [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52620723827) com sucesso nas duas análises. [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52620723825): **seis jobs com sucesso, um com falha e um pulado.** `Frontend lint, tests and build` falhou em 1 dos 1.600 testes de navegador (1.367 aprovados, 232 ignorados): `settings.spec.js`, "is the last section of the organization, and stays in sight on a phone", no projeto de telefone. A imagem e o smoke test dependem desse job e por isso não rodaram |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

**Causa raiz: a tela, e não o teste.** No telefone, a linha com as seções da organização rola de lado, e a página
a posiciona para que a seção aberta fique à vista. Ela fazia isso uma vez, ao ser desenhada, com as letras que
houvesse. A Inter é servida com `font-display: swap`: enquanto não chega, o texto aparece na fonte reserva. Quando
chega, os nomes mudam de largura e a linha continuava onde estava, com a seção aberta cortada na borda. No CI,
68% de "Configurações" ficou visível. Depende de qual das duas coisas acontece primeiro, por isso a mesma árvore
passou no PR. Para quem usa, é mais provável na primeira visita, quando a fonte ainda não está no navegador. O
defeito existe desde o `WEB-10` (PR 107), que criou a sexta seção, e não tem relação com os pagamentos.

**Correção (branch `fix/section-nav-late-typeface`):** a linha é posicionada de novo quando a fonte termina de
carregar (`document.fonts.ready`), em `shared/components/organization-nav.js`, o componente de todas as páginas de
uma organização. Se a fonte não chegar, nada muda: a linha já está no lugar. O teste novo não conta com a sorte:
segura a fonte, usa uma reserva mais estreita, confere que a linha de fato alargou e só então mede.

| Verificação | Comando | Resultado |
|---|---|---|
| Reprodução, antes da correção | `settings.spec.js`, "stays in sight on a phone when the typeface arrives after the page" | Reprova sempre, com a mensagem do CI: 47% da seção visível |
| O mesmo teste e o que falhou no CI, com a correção | `npx playwright test ... --repeat-each 15`, projeto de telefone | 30 de 30 aprovados |
| Lint da interface | `npm run lint` | Sem achados |
| Testes de módulos | `npm test` | 1.819 em 71 arquivos, 0 falhas (inalterados) |
| Navegador sobre o build | Os projetos de `npm run e2e`: desktop e telefone | **1.369 aprovados, 233 ignorados, 0 falhas** (eram 1.368 e 232: o teste novo roda no telefone e é pulado no desktop) |

O job que falhou não foi reexecutado: uma segunda execução verde não corrigiria a causa e apagaria da página do
commit o sinal do defeito. A imagem e o smoke test da `main` voltaram a rodar no merge desta correção
([verificação](#verificação-da-main-depois-do-pr-114)).

A primeira parte do `PAY-06` fica em `main` até o aceite do responsável; o item continua `Em andamento` até a
segunda parte. Os indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 112

Sobre `b59798d`, merge da confirmação do pagamento com a ativação do PRO (`feat/payment-confirmation`,
`PAY-04`) feito pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff c19c40a origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 112 |
| Pipeline do commit de merge | GitHub Actions, check runs de `b59798d` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52503100851): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52503100996): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `PAY-04` fica `Entregue para revisão`, em `main`, até o aceite do responsável. Os indicadores do projeto não
mudam por causa do merge.

### Verificação da `main` depois do PR 111

Sobre `a0a4372`, merge da criação de cobranças com provedor simulado (`feat/payment-creation`, `PAY-03`)
feito pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff e130447 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 111 |
| Pipeline do commit de merge | GitHub Actions, check runs de `a0a4372` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52486034284): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52486033999): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `PAY-03` fica `Entregue para revisão`, em `main`, até o aceite do responsável. Os indicadores do projeto não
mudam por causa do merge.

### Verificação da `main` depois do PR 110

Sobre `a87438c`, merge da persistência dos pagamentos (`feat/payment-persistence`, `PAY-02`) feito pelo
responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff eb7ae54 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 110 |
| Pipeline do commit de merge | GitHub Actions, check runs de `a87438c` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52471441257): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52471441265): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `PAY-02`, o `ISO-04` e o `ISO-05` ficam `Entregue para revisão`, em `main`, até o aceite do responsável. Os
indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 109

Sobre `99c8b14`, merge da abertura dos pagamentos (`feat/payment-domain`, `PAY-00` documental e `PAY-01`)
feito pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 1e4322d origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 109 |
| Pipeline do commit de merge | GitHub Actions, check runs de `99c8b14` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52460651093): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52460651084): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `PAY-01` fica `Entregue para revisão`, em `main`, até o aceite do responsável, e o `PAY-00` continua
`Em andamento`: faltam as provas em sandbox. Os indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 108

Sobre `e61637e`, merge das páginas de erro (`feat/web-error-pages`, segunda parte do `WEB-10`) feito
pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff b35e23f origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 108 |
| Pipeline do commit de merge | GitHub Actions, check runs de `e61637e` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52441906307): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52441906273): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `WEB-10` fica `Entregue para revisão`, com as duas partes em `main`, até o aceite do responsável. Os
indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 107

Sobre `bfebc70`, merge da auditoria e das configurações (`feat/web-audit-and-settings`, primeira parte do
`WEB-10`) feito pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 7450d05 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 107 |
| Pipeline do commit de merge | GitHub Actions, check runs de `bfebc70` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52430978080): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52430977933): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `WEB-10` continua `Em andamento`: falta a segunda parte. Os indicadores do projeto não mudam por causa
do merge.

### Verificação da `main` depois do PR 106

Sobre `4180841`, merge da página do plano e do consumo (`feat/web-plan-and-usage`, `WEB-08`) feito
pelo responsável em 2026-12-29.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff f0cf409 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 106 |
| Pipeline do commit de merge | GitHub Actions, check runs de `4180841` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52417600231): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52417600138): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `WEB-08` fica `Entregue para revisão` até o aceite do responsável. Os indicadores do projeto não
mudam por causa do merge.

### Verificação da `main` depois do PR 105

Sobre `44292ab`, merge do dashboard da organização (`feat/web-dashboard`, `WEB-05`) feito pelo
responsável em 2026-12-28.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 6cbe9f4 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 105 |
| Pipeline do commit de merge | GitHub Actions, check runs de `44292ab` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52407581398): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52407581459): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `WEB-05` fica `Entregue para revisão` até o aceite do responsável. Os indicadores do projeto não
mudam por causa do merge.

### Verificação da `main` depois do PR 104

Sobre `00a584e`, merge das telas de tarefas (`feat/web-tasks`, segunda parte do `WEB-07`) feito pelo
responsável em 2026-12-28.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 3ae5587 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 104 |
| Pipeline do commit de merge | GitHub Actions, check runs de `00a584e` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52286829249): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52286829164): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

Com as duas partes na `main`, o `WEB-07` fica `Entregue para revisão` até o aceite do responsável. Os
indicadores do projeto não mudam por causa do merge.

### Verificação da `main` depois do PR 103

Sobre `cfa8ef4`, merge das telas de projetos (`feat/web-projects`, primeira parte do `WEB-07`) feito
pelo responsável em 2026-12-28.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 37e4853 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 103 |
| Pipeline do commit de merge | GitHub Actions, check runs de `cfa8ef4` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52252866827): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52252866995): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O `WEB-07` continua `Em andamento`: falta a segunda parte, as tarefas. Os indicadores do projeto não
mudam por causa do merge. As decisões que a entrega deixou registradas para o responsável continuam
valendo como descritas ([registro](#projetos-web-07-primeira-parte)).

### Verificação da `main` depois do PR 102

Sobre `db21dc7`, merge da tela de membros e convites (`feat/web-members-and-invitations`, `WEB-06`)
feito pelo responsável em 2026-12-28.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff a929334 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 102 |
| Pipeline do commit de merge | GitHub Actions, check runs de `db21dc7` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52229841383): os oito jobs, incluídos os dois da interface. [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52229841368): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

O aceite formal do `WEB-06` não foi registrado, e os indicadores do projeto não mudam por causa do
merge: só `Concluído` conta. As três decisões que a entrega deixou para o responsável continuam
abertas ([registro](#membros-e-convites-web-06)): a figura de membros da landing mantida como
ilustração rotulada, a lista sem busca por nome e o limite de criação de organizações relatado como
cenário ignorado nos testes contra o ambiente real.

### Verificação da `main` depois do PR 101

Sobre `2b479b9`, merge da correção do verificador de acessibilidade dos testes
(`fix/accessibility-check-page-at-rest`) feito pelo responsável em 2026-12-28.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff 2305684 origin/main` | Vazio: a `main` é igual ao último commit revisado no PR 101 |
| Pipeline do commit de merge | GitHub Actions, check runs de `2b479b9` | **10 de 10 com sucesso.** [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52194461665): os oito jobs, incluídos `Frontend lint, tests and build` (o que tinha falhado no merge anterior) e `Container image, vulnerability scan and smoke test` (o que tinha sido pulado). [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52194461613): as duas análises |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

Com isso a `main` volta a ter o pipeline completo sobre o mesmo conteúdo de produto do PR 100: a
correção mexeu só no verificador comum dos testes de navegador e na documentação
([causa e correção](#verificação-da-main-depois-do-pr-100)). O job que falhou no commit `54a1647`
continua registrado como falho na página daquele commit, de propósito: não foi reexecutado.

### Verificação da `main` depois do PR 100

Sobre `54a1647`, merge do `WEB-04` feito pelo responsável em 2026-12-27.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff cf4ea3d origin/main` | Vazio: a `main` é igual ao último commit revisado no PR |
| A mesma árvore antes do merge | Checks do PR 100 em `cf4ea3d` | 11 de 11 com sucesso, incluído o teste que depois falhou |
| Pipeline do commit de merge | GitHub Actions | [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52181124165) com sucesso nas duas análises. [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52181124129): **seis jobs com sucesso, um com falha e um pulado.** `Frontend lint, tests and build` falhou em 1 dos 474 testes de navegador (390 aprovados, 83 ignorados): `overview.spec.js`, "has no automatically detectable accessibility problem", no projeto de desktop, com `color-contrast` em `.nx-toast__title` e `.nx-toast__message`. `Container image, vulnerability scan and smoke test` não rodou, porque depende dele |
| PRs abertos | `GET /pulls?state=open` | Nenhum no momento da verificação |

**Causa raiz: o teste, e não a tela.** O aviso "Organização criada" não aparece de uma vez. O
Bootstrap o desenha sem opacidade, espera a duração de uma transição e só então o faz surgir;
medido em Chromium, são cerca de 150 ms sem opacidade e 150 ms de fade. O teste esperava o aviso
com `toBeVisible`, que o Playwright dá como verdadeiro já no primeiro desses instantes (um elemento
sem opacidade tem caixa), e chamava o axe em seguida. Quando a análise caía dentro do fade, o axe
lia o texto esmaecido e acusava contraste insuficiente em um estado que ninguém lê. Em repouso o
aviso passa. A falha é rara (80 execuções seguidas do teste passaram nesta máquina antes de
qualquer mudança), por isso a prova foi forçada: com as transições desaceleradas pelo relógio de
animações do navegador, a análise feita durante o fade reproduz, toda vez, exatamente o erro do
pipeline.

**Correção (branch `fix/accessibility-check-page-at-rest`), no verificador comum, e não só no
teste que falhou:** `expectAccessible` passa a analisar a página em repouso. Antes do axe ele
espera que nada esteja entre dois estados, por dois sinais, porque nenhum cobre as duas etapas: as
classes que o Bootstrap mantém no componente (`showing`, `hiding`, `collapsing`), único indício da
espera que antecede o fade, e toda transição ou animação em curso que tenha fim. A que se repete
para sempre (indicador de carregamento, esqueleto) é o repouso do elemento e não é esperada. Se a
página não para em cinco segundos, o teste falha dizendo o que ainda se move. Os 36 pontos em que
os testes chamam o verificador ficam cobertos, e as próximas telas, com diálogos, painéis e avisos,
nascem sem a corrida. Nenhuma regra do axe foi desligada, nenhum elemento foi excluído da análise e
nenhum teste foi removido ou afrouxado: o contraste de repouso continua sendo medido como antes.

| Verificação | Comando | Resultado |
|---|---|---|
| Reprodução da falha, antes da correção | Sondagem em Chromium com `Animation.setPlaybackRate` e análise durante o fade | O mesmo erro do pipeline: `color-contrast` em `.nx-toast__title` e `.nx-toast__message` |
| Testes novos do verificador | `accessibility-check.spec.js` (2 testes, só no desktop) | Aprovados: a análise espera um aviso que ainda está surgindo, e a página que nunca para é recusada com o nome do que se move |
| Mutações do verificador | 4, uma a uma: sem a espera; sem o sinal das classes; sem o sinal das animações; esperando também as animações sem fim | **4 de 4 detectadas**; arquivo restaurado e conferido byte a byte |
| Lint da interface | `npm run lint` | Sem achados |
| Testes de módulos | `npm test` | 714 em 26 arquivos, 0 falhas (inalterados) |
| Navegador sobre o build | `npm run e2e -- --trace off` | **393 aprovados, 85 ignorados, 0 falhas** (eram 391 e 83: +2 testes, que o projeto de telefone pula) |
| Repetição dos testes de acessibilidade | `npx playwright test -g "accessib" --repeat-each=10` | 320 aprovados, 20 ignorados, 0 falhas |
| Repetição do teste que falhou no pipeline | `overview.spec.js:316`, projeto de desktop, `--repeat-each=100` | 100 de 100 aprovados |
| Navegador contra o ambiente real | `npm run e2e:runtime`, imagem do commit `0b0ed77` (o código de produto da `main`) | 15 aprovados |

**Achados do Code Review feito antes do commit, sobre os arquivos relidos do disco:**

| Severidade | Achado | Correção |
|---|---|---|
| Média | Os dois testes novos tinham a própria corrida: o aviso fecha sozinho seis segundos depois de aparecer, e cada cenário o mantém na tela por vários segundos. Em uma máquina lenta o fechamento cairia no meio do cenário e decidiria o resultado. A folga era pequena por construção, e não por medição: o segundo cenário espera os cinco segundos do verificador, e o aviso fecha aos seis | O foco do teclado fica no botão de fechar do aviso, porque o Bootstrap só agenda o fechamento enquanto não há ponteiro sobre o aviso nem foco dentro dele. Sondado em Chromium: com o foco, o aviso continua na tela depois de 7,5 s; sem o foco, some |
| Baixa | A afirmação final do primeiro teste ("o verificador só voltou com o aviso pronto") usava uma espera com novas tentativas, que passaria mesmo se o verificador tivesse voltado cedo | Leitura única da opacidade, sem espera |
| Baixa | A mensagem de página que não para chamava de "pseudo-elemento" qualquer animação sem alvo, e não nomeava o pseudo-elemento quando ele existia | O alvo é nomeado com o pseudo-elemento (`button…::after`), e a ausência de alvo é dita como tal |

Todas as verificações da tabela acima foram repetidas depois dessas correções, e os números são os
da árvore final.

O job que falhou na `main` não foi reexecutado: uma segunda execução verde não corrigiria a causa
e apagaria da página do commit o sinal de que o teste é instável. A `main` voltou a ter o pipeline
completo, incluída a imagem e o smoke test, no commit de merge desta correção
([verificação da `main` depois do PR 101](#verificação-da-main-depois-do-pr-101)).

### Verificação da `main` depois do PR 99

Sobre `1c53173`, merge do `WEB-03` feito pelo responsável em 2026-12-27.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff origin/main 8c595fe` | Vazio: a `main` é igual ao último commit revisado no PR |
| Pipeline do commit de merge | GitHub Actions | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52162416280) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52162416353) com sucesso: 10 de 10 verificações, incluídas `Frontend lint, tests and build` e `Analyze (javascript-typescript)` |
| PRs abertos | `GET /pulls?state=open` | Nenhum |
| Gate completo, laboratórios e scanners sobre a `main` | — | **Não repetidos localmente depois do merge.** O conteúdo é idêntico ao do PR, cujo gate rodou com 2.835 testes, e o pipeline do merge repetiu gate, imagem, smoke e scanners com sucesso |

### Verificação da `main` depois do PR 98

Sobre `9bbfc1a`, merge do `WEB-02` feito pelo responsável em 2026-12-27.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff origin/main 46478b1` | Vazio: a `main` é igual ao último commit revisado no PR |
| Pipeline do commit de merge | GitHub Actions | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52105210533) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52105210510) com sucesso: 10 de 10 verificações, incluídas `Frontend lint, tests and build` e `Analyze (javascript-typescript)` |
| PRs abertos | `GET /pulls?state=open` | Nenhum |
| Gate completo, laboratórios e scanners sobre a `main` | — | **Não repetidos localmente depois do merge.** O conteúdo é idêntico ao do PR, cujo gate rodou com 2.835 testes, e o pipeline do merge repetiu gate, imagem, smoke e scanners com sucesso |

### Verificação da `main` depois do PR 97

Sobre `6915497`, merge do `WEB-01` feito pelo responsável em 2026-12-27.

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff origin/main 35443e8` | Vazio: a `main` é igual ao último commit revisado no PR |
| Pipeline do commit de merge | GitHub Actions | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52088580760) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52088580901) com sucesso: 10 de 10 verificações, incluídas `Frontend lint, tests and build` e `Analyze (javascript-typescript)` |
| PRs abertos | `GET /pulls?state=open` | Nenhum |
| Gate completo, laboratórios e scanners sobre a `main` | — | **Não repetidos localmente depois do merge.** O conteúdo é idêntico ao do PR, cujo gate rodou com 2.835 testes, e o pipeline do merge repetiu gate, imagem, smoke e scanners com sucesso |

### Verificação da `main` depois do PR 95

Sobre `463af92`, com a imagem construída dela e volumes apagados. Parecer:
[auditoria, seção 12](BACKEND_AUDIT.md#12-encerramento-verificado-na-main-2026-12-27).

| Verificação | Comando | Resultado |
|---|---|---|
| Conteúdo integrado | `git diff origin/main 2dfea7e` | Vazio: igual ao que foi revisado no PR |
| Pipeline do commit de merge | GitHub Actions | [`CI`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52043133286) e [`CodeQL`](https://github.com/GuilhermeDoSantoss/nexus-saas/actions/runs/52043133326) com sucesso, oito checks verdes |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.752 testes (1.447 unitários e de arquitetura, 1.305 de integração), 0 falhas, 0 ignorados |
| Ambiente do zero | `docker compose --profile observability up` | 71 changesets aplicados; os serviços com verificação de saúde ficaram `healthy` |
| Laboratórios | Os 12 scripts, o de observabilidade primeiro | 446 verificações, 0 falhas |
| Disparo real dos alertas | `scripts/observability-alerts-demo.sh` | Os 10 alertas dispararam e limparam dentro do esperado. Uma verificação HTTP falhou (`429` no lugar de `200`): defeito do laboratório, corrigido, com o grupo de banco repetido sem falha. [Tempos](operations/OBSERVABILITY.md), seção 5.1 |
| Achado: recusas `429` diluíam `NexusServerErrors` e `NexusReadLatencyHigh` | `promtool test rules` | Regra antiga reprovada no cenário novo; regra corrigida aprovada, 17 cenários. Laboratório de observabilidade repetido: 22 verificações, 0 falhas |
| Recuperação | `scripts/operations/recovery-lab.sh` | 29 verificações; 14 recusas esperadas |
| Segredos | Gitleaks em clone limpo | 234 commits, nenhum segredo |
| Vulnerabilidades | Trivy | Imagem da aplicação: 0. PostgreSQL sem VEX: 33 achados (31 CVEs, 1 crítica), saída 1; com VEX: 0, com os 33 suprimidos listados, saída 0 |
| Proteção da `main` | `GET /rules/branches/main` | Quatro regras ativas, oito checks obrigatórios, sem exceções |

### Correções de encerramento do backend (`OBS-07`, `SEC-02`, `SEC-04`, `SEC-01`)

Branch `fix/backend-closure`, criada da `main` em `078b469` (merge do PR 94). Resumo e percentuais:
[auditoria, seção 11](BACKEND_AUDIT.md#11-correções-de-encerramento-2026-12-26).

| Verificação | Comando | Resultado |
|---|---|---|
| Regras de alerta | `promtool test rules`, pelo `AlertRulesIntegrationTest` (3) | 15 cenários sintéticos aprovados |
| Disparo real dos alertas | `scripts/observability-alerts-demo.sh` | Os 10 alertas disparam e, salvo o de ciclo de reinício, foram vistos limpar. Primeira execução: 1 falha, `NexusConnectionPoolSaturated` em 236 s (esperado até 180) e oscilando; regra corrigida, grupo de banco repetido com 145 s e 0 falhas. [Tempos](operations/OBSERVABILITY.md), seção 5.1 |
| Limites com os valores de produção | `ProductionRateLimitsIntegrationTest` (5) | Aprovado: 5 de uma vez, 429 com `Retry-After`, 15 na primeira hora, 5 de 12 simultâneas, orçamentos independentes |
| Laboratórios, com pessoas próprias e volume novo | Todos os scripts de laboratório | 12 laboratórios, 446 verificações, 0 falhas: smoke 34, onboarding 24, organização 27, membros 31, convites 71, quota 45, projetos e tarefas 54, integração 27, vínculo 14, observabilidade 22, campanha adversarial 63, abuso 33 |
| Carga curta, para conferir a contagem por fase | `RATE=5 DURATION=20s scripts/performance/load-test.sh` | Aquecimento: 1.200 iterações e 1.247 requisições; medida: 101 e 106; 0 descartadas; 0 falhas |
| Recuperação (`VAL-03`), com a função nova no catálogo | `scripts/operations/recovery-lab.sh` | 29 verificações aprovadas; restaurações inválidas recusadas |
| VEX do PostgreSQL | Trivy com os argumentos do CI | Sem VEX: 33 achados (31 CVEs, 1 crítica), saída 1. Com VEX: 0 achados, 33 suprimidos listados, saída 0 |
| Achado do Code Review: função de lookup sem `STRICT` | `RestrictedLookupCatalogIntegrationTest` | Reprovada pela regra do catálogo e corrigida antes do primeiro commit |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.752 testes (1.447 unitários e de arquitetura, 1.305 de integração), 0 falhas, 0 ignorados. Antes: 2.740 (+12) |

### Upgrade de migrations com dados (`FND-14`)

Branch `test/migration-upgrade`, criada da `main` em `8392aef` (merge do PR 93).

| Verificação | Resultado |
|---|---|
| `MigrationUpgradeIntegrationTest` (2) e `DatabaseMigrationJobIntegrationTest` (5) | 7 aprovados; o de upgrade leva cerca de 5 s |
| Mutação: migration nova que trunca `tasks.title` | Morta pela comparação dos dados |
| Mutação: migration nova que remove `FORCE ROW LEVEL SECURITY` de `projects` | Morta pela linha de base de isolamento (`RLS_NOT_FORCED`) |
| Mutação: changeset já aplicado editado (nome de índice) | Morta pela lista de checksums |
| Mutação: dois changesets reordenados | Morta pela lista de checksums |
| Gate completo (`./gradlew clean check --no-build-cache`) | 2.740 testes (1.444 + 1.296), 0 falhas, 0 ignorados |

### Revisão final do backend

Branch `docs/final-backend-review`, criada da `main` em `1ca7125` (merge do PR 92). Detalhe, percentuais e parecer: [auditoria, seção 10](BACKEND_AUDIT.md#10-revisão-final-do-backend-2026-12-26-main-em-1ca7125). A máquina da sessão reiniciou no meio da revisão; o Docker foi religado e nenhum resultado anterior ao reinício foi reaproveitado.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | 2.738 testes (1.444 + 1.294), 0 falhas, 0 ignorados |
| Ambiente do zero | `docker compose --profile observability up --wait` sobre volume apagado | Job de migração: 70 changesets aplicados, saída 0; 8 serviços em execução |
| Laboratórios | Os 12 scripts | Smoke 34, onboarding 24, organização 27, membros 31, convites 71, quota 45, projetos e tarefas 54, integração 27, vínculo 14, observabilidade 16, campanha adversarial 63, abuso 28. Total: 434, 0 falhas |
| Achado no laboratório de abuso | Primeira execução | 25 de 27: duas verificações condicionais não rodaram, sem falhar. Corrigido para observar sempre uma recusa real; segunda execução: 28 de 28 |
| Recuperação | `scripts/operations/recovery-lab.sh` | 29 verificações; 14 cenários de recusa; restore em 3 s |
| Segredos | Gitleaks em clone novo do GitHub, 313 commits | Nenhum vazamento |
| Trivy | Imagem da aplicação, PostgreSQL (VEX), Keycloak, repositório | exit 0 nos quatro |
| Runbooks novos | Problemas de autorização e falha de quota | `403`, `404` e `409` reais provocados e diagnosticados (log pelo correlation id, membership, estado, contador e plano); deriva do contador em todo o banco: nenhuma linha |

### Performance e memória (`VAL-02`, `FND-10`)

Branch `test/load-and-memory-validation`, criada da `main` em `0c24a6f` (merge do PR 91). Máquina: 4 vCPU Xeon, 16 GB, Docker 29.9.3.

| Verificação | Comando | Resultado |
|---|---|---|
| Carga, execução 1 | `RATE=50 DURATION=10m scripts/performance/load-test.sh` | p95 de leitura de 3,84 ms (cliente) e 3,0 ms (servidor); escrita 5,42 ms; 0 falhas em 32.448 requisições; 0 recusas por limite. Tempo em ciclo de OOM durante toda a execução (66 reinícios) |
| Carga, execução 2 | Mesmo comando, com a primeira correção do Tempo | p95 de leitura de 3,53 ms (cliente) e 2,8 ms (servidor); 0 falhas em 32.449 requisições; o Tempo ainda caiu 1 vez, na compactação |
| Resistência, execução 3 | `RATE=50 DURATION=12m`, com a segunda correção | Tempo sem nenhum reinício, 6 compactações, pico de 302/384 MiB; p95 de leitura de 2,71 ms; 0 falhas em 38.689 |
| Memória, 4 GiB | `scripts/performance/memory-budget-simulation.sh 4G` | Pico residente 2.141 MiB, com cache 2.670 MiB; limite atingido 0 vezes; 0 OOM; smoke 34/34 antes e depois; compilação e 1.443 testes aprovados |
| Memória, 2,75 GiB | `scripts/performance/memory-budget-simulation.sh 2.75G` | Pico residente 2.198 MiB, com cache 2.509 MiB; 0 OOM; tudo aprovado |
| Achado do teste de pinagem | `InfrastructureImagePinningTest` | Reprovou o k6 listado no `versions.lock` sem uso em arquivo verificado. O script passou a declarar a imagem fixada e o teste passou a lê-lo; mutação (tag divergente) morta |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.738 testes (1.444 + 1.294; +1: imagem do gerador de carga fixada), 0 falhas, 0 ignorados; Trivy do repositório exit 0 |

### Segurança: campanha adversarial, provedor de identidade e imagens (`SEC-03`, `SEC-05`, `L3`, `L4`)

Branch `feat/security-hardening`, criada da `main` em `2f80029` (merge do PR 90).

| Verificação | Comando | Resultado |
|---|---|---|
| Campanha adversarial | `scripts/adversarial-campaign.sh` | 63 verificações, 49 ataques, 0 falhas. Na imagem da `main`: 4 falhas, exatamente ADV-36, ADV-43 (duas) e ADV-44, os achados corrigidos |
| Achado F-01 (erro do Tomcat em HTML) | `ContainerLevelRejectionIntegrationTest` (5) | Contrato de erro, cabeçalhos de segurança, métrica e guarda contra divergência. Mutações M1, M3 e M4 mortas |
| Achado F-02 (membro repetido) | `ProblemDetailsIntegrationTest` (36) | `400 request.malformed_body`; mutação M2 morta |
| `SEC-05` | `ProtectedResourceMetadataIntegrationTest` (3) | Sem documento de metadados e sem eco de `Host` |
| Realm (`L3`) | Campanha ADV-01 a ADV-10; importação do zero | Política de senha, bloqueio temporário, refresh token de uso único e nenhum para o BFF, PKCE obrigatório, eventos; `Realm 'nexus' imported` sem erro |
| Imagens (`L4`) | Trivy 0.77.0 nas imagens fixadas, com o mesmo comando do job novo | PostgreSQL 0 no gate (33 declarados em VEX), Keycloak 0; declaração removida → exit 1 |
| Configuração do collector e regras | `otelcol validate` (0.167.0), `promtool check rules` (v3.17.0) | Válidas; collector sem nenhum aviso de configuração obsoleta |
| Runtime com as imagens novas | Smoke; laboratório de observabilidade | 34/34; 16/16 |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.737 testes (1.443 + 1.294; +6: rejeição pelo container +2, membro repetido +1, `SEC-05` +3), 0 falhas, 0 ignorados |
| Trivy do repositório | Mesmo comando do job `dependencies` | exit 0 |

### Observabilidade (`OBS-01` a `OBS-07`)

Branch `feat/observability-stack`, criada da `main` em `8183af5` (merge do PR 89).

| Verificação | Comando | Resultado |
|---|---|---|
| Unitários | `./gradlew :backend:test` | 1.443 (+9: `SensitiveDataRedactorTest` 7, `ObservabilityConfigurationFilesTest` 2), 0 falhas. A regra de arquitetura de transações recusou a primeira versão do contador pós-commit (sincronização registrada no módulo de auditoria); o mecanismo foi para `shared.adapter.outbound.persistence` (`AfterCommit`) |
| Integração nova | `TelemetryIntegrationTest` (4) | Problema contado por status e código; provisionamento contado uma vez depois do commit; ação pós-commit não roda no rollback; nenhum medidor com rótulo de tenant ou identidade |
| Mutações | Rótulo `tenant_id` num painel; runbook inexistente num alerta | As duas reprovadas por `ObservabilityConfigurationFilesTest` |
| Ferramentas oficiais | `promtool check rules`, `otelcol validate` | `SUCCESS: 7 rules found`; configuração do collector válida |
| Laboratório de observabilidade | `scripts/observability-demo.sh` | 16 verificações aprovadas (uma execução falhou na linha do Loki logo depois de recriar a aplicação, por atraso de ingestão; a espera foi ampliada para 80 s) |
| Recusas por limite | Laboratório de abuso com o profile | Aumento da métrica igual às recusas de cada cenário; alerta `NexusRateLimitRefusals` em `firing`. Achado: sem controle de taxa, o laboratório media o limite por endereço, e não o da pessoa; corrigido |
| Runtime | Smoke e laboratórios com o profile ligado | Smoke 34/34; onboarding 24, project-workspace 54, invitation 71, abuso 27 |
| Memória medida | `docker stats` com a pilha inteira | 1.382 MiB no total; cerca de 430 MiB nos cinco serviços de observabilidade (limites 1.120 MiB). Não é a medição no notebook (`FND-10`) |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.731 testes (1.443 + 1.288; +13), 0 falhas, 0 ignorados |
| Trivy | Imagem `obs` | Sem HIGH/CRITICAL corrigível, com as dependências OTLP novas |

### Contratos para o frontend e resposta interrompida (`API-05`, `API-06`)

Branch `feat/api-contract-consistency`, criada da `main` em `a4b1fa5` (merge do PR 88).

| Verificação | Comando | Resultado |
|---|---|---|
| Conformidade das respostas | `OpenApiResponseConformanceIntegrationTest` | Todas as 27 operações com JSON de sucesso exercitadas e validadas contra `openapi/nexus-api.yaml`: obrigatoriedade, `null` só onde declarado, nenhum campo não declarado, enum e formato |
| Mutações do contrato | 5, cada uma revertida | Anulável sem `null`, enum reduzido, formato errado, campo não declarado, cursor não anulável: todas reprovadas, cada uma com a mensagem do campo e da rota |
| Coerência BFF e integração | Comparação das quatro leituras no contrato | Mesmos schemas de resposta, parâmetros e códigos de negócio; diferem só os códigos de autenticação de cada superfície |
| Resposta interrompida | `ResponseInterruptionIntegrationTest` (2, socket real) | Falha depois do início: **antes** o documento de erro era anexado ao corpo parcial (reproduzido); agora nenhum segundo corpo e o corpo chunked não é terminado. Desconexão do cliente: nenhum log de erro e nenhum `5xx` na métrica |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.718 testes (1.434 + 1.284; +3), 0 falhas, 0 ignorados |

### Proteção da borda HTTP (`SEC-02`, ADR-019)

Branch `feat/http-abuse-protection`, criada da `main` em `60e03b6` (merge do PR 87).

| Verificação | Comando | Resultado |
|---|---|---|
| Unitários | `./gradlew :backend:test` | 1.434 (+19: `TokenBucketTest` 5, `RateLimiterTest` 4, `RateLimitPolicyTest` 9, `RequestRateLimitedExceptionTest` 1), 0 falhas |
| Integração nova | `RateLimitHttpIntegrationTest` (7), `RequestBodyLimitHttpIntegrationTest` (5), `PendingLoginSessionIntegrationTest` (1); `HttpSecurityIntegrationTest` com headers em 4 superfícies | 0 falhas |
| Mutações | Cinco, cada uma revertida | Marcador compartilhado entre os dois filtros da cadeia de integração (o segundo pularia a requisição); pessoa contada por endereço; orçamento geral antes do sensível; corpo chunked sem contagem; sessão pendente sem timeout curto. Todas reprovadas |
| Contrato | `-PupdateOpenApi` e comparação estrutural com a versão anterior | `429` com `Retry-After` nas 34 operações, `413` nas 9 com corpo, nenhuma resposta existente alterada, componentes idênticos |
| Runtime, limites de produção | Compose, smoke e os 9 laboratórios | Smoke 34/34; os 9 laboratórios passam. Primeira rodada: 3 laboratórios falharam porque `organization-creation` (10/h) foi esgotado pela pessoa de demonstração comum a todos; valor recalibrado para 30 de rajada e 60/h, com justificativa |
| Laboratório do `SEC-02` | `scripts/http-abuse-protection-demo.sh` | Todas as verificações passam: headers, `413` anônimo, 600 requisições de uma pessoa (304 admitidas, 296 recusadas) com outra pessoa admitida no mesmo instante, service principal limitado, probes limitados, início de login recusado sem cookie, 1.500 tokens forjados com 1.252 recusados antes da verificação, aplicação saudável |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.715 testes (1.434 + 1.281; +35 em relação aos 2.680 do PR 87), 0 falhas, 0 ignorados |
| Trivy | Imagem `sec02` | Sem HIGH/CRITICAL corrigível |

### Job de migração separado (`GOV-36`, ADR-018) e aceite do `API-07`

Branch `feat/separate-migration-job`, criada da `main` em `a3413e9` (merge do PR 86).

| Verificação | Comando | Resultado |
|---|---|---|
| Banco vazio, reexecução, falha controlada, concorrência, credencial ausente, schema atrasado | `DatabaseMigrationJobIntegrationTest` (5), cada um num cluster novo provisionado como em produção | 70 changesets aplicados num banco vazio; a segunda execução aplica 0; changeset que falha no meio não deixa a tabela criada nem registro, e o lock fica livre; três jobs simultâneos aplicam cada changeset uma vez, sem duplicata. Esse teste **falhou** antes da correção (`relation "databasechangelog" already exists`), o que levou ao advisory lock; sem a credencial, o job sai com 1; a checagem de subida recusa o schema com um changeset faltando e aceita o schema em dia |
| Aplicação sem a credencial de migrations | `RuntimeWithoutMigrationCredentialIntegrationTest` | Nenhuma credencial nem bean do Liquibase no contexto; sessão `nexus_app` |
| Privilégios | Verificadores de catálogo, inventário de privilégios efetivos | Única leitura aprovada do histórico: `nexus_lookup` em `databasechangelog (id, author)`, por trás de `lookup.missing_changesets`, executável só por `nexus_app` |
| Upgrade de banco existente (Compose) | `docker compose up --wait` | Job aplicou 1 changeset (69 → 70) e saiu com 0; aplicação saudável depois dele; contêiner da aplicação sem `NEXUS_DB_MIGRATOR_PASSWORD`, contêiner do job com ela |
| Reexecução (Compose) | `docker compose up` de novo | Job aplicou 0 |
| Job com falha (credencial errada) | Compose com override | `up` com código 1, `service "migrate" didn't complete successfully: exit 1`; aplicação `Created`, não iniciada |
| Schema atrasado | Contêiner da aplicação sobre o banco sem o último changeset | Saída 1: `The database schema is behind the application: 1 changeset(s) not applied, for example [platform-missing-changesets-lookup::nexus]. Run the migration job first.`; o job em seguida aplicou o que faltava |
| Banco vazio (Compose) | `docker compose down --volumes` e `up --wait` | Job aplicou 70; smoke 34/34; 8 laboratórios sem falha |
| Fluxo no host | `./gradlew :backend:migrateDatabase` | Aplicou 0 sobre o banco em dia |
| Recuperação | `recovery-lab.sh` (job antes da aplicação, nos dois bancos) | 29 PASS, saída 0; no banco restaurado o job aplicou 0 |
| Caminho do CI | Mesma imagem com as tags `nexus-saas-app` e `nexus-saas-migrate`, `docker compose up --no-build --wait` | Job saiu com 0, aplicação saudável, smoke 34/34 |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.680 testes (1.415 + 1.265), 0 falhas, 0 ignorados |
| Trivy | Imagem `migjob` | Sem HIGH/CRITICAL corrigível |

### Privilégio do operador da suspensão (`GOV-35`)

Branch `feat/platform-operator-role`, criada da `main` em `23e56ac` (merge do PR 85).

| Verificação | Comando | Resultado |
|---|---|---|
| Procedimento e identidade | `OrganizationSuspensionIntegrationTest` (14) | Operador = login da sessão; membro do grupo sem registro, registro desativado, login desativado e administrador com `SET ROLE` recusados; operador sem acesso direto a tabela nenhuma nem objeto temporário; dois operadores ao mesmo tempo serializam; a desativação espera a mudança em andamento; falha na auditoria desfaz tudo; runtime sem `EXECUTE` em nenhuma das três funções |
| Privilégios exatos | `LifecycleAccessCatalogIntegrationTest` (4; hoje `OperatorAccessCatalogIntegrationTest`), inventário de privilégios efetivos, verificadores de catálogo | Exatamente o declarado para `nexus_lifecycle`, nos dois sentidos; funções `SECURITY DEFINER` com `search_path` fixo, `EXECUTE` só para `nexus_platform_operator` |
| Mutações | Cinco, cada uma revertida | `current_user` no lugar de `session_user`, sem trava do operador, `EXECUTE` para a runtime: reprovadas. Sem o filtro por login: equivalente (a política de trava só alcança o próprio login). Sem as duas barreiras: reprovada |
| Upgrade de banco existente | Compose criado antes do `GOV-35` | Migração interrompida pela precondição, 0 changesets aplicados e lock livre; passo do runbook de falha de migração executado literalmente; 65 → 69 changesets |
| Runbook com `psql` real | Blocos extraídos do runbook | Administrador cadastra em transação única; operador suspende, consulta, é recusado ao ler `tenants` direto, reativa e lê o histórico com o próprio `handle`; administrador desativa; o login desativado não entra; auditoria com `PLATFORM_OPERATOR` |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.674 testes (1.415 + 1.259), 0 falhas |
| Runtime | Imagem `g35` | Smoke 34/34; 8 laboratórios sem falha; Trivy sem HIGH/CRITICAL corrigível |
| Recuperação | `recovery-lab.sh` | Primeira execução: **falhou** (saída 1). A impressão digital comparava a filiação do login individual do operador, que é do cluster e não do dump. Corrigido: só esses logins ficam fora da comparação, e qualquer outra filiação de role da aplicação continua comparada. Reexecução: 29 PASS, saída 0 |

### Revisão independente do backend e correções (2026-12-26)

Branch `fix/backend-review-findings`, criada da `main` em `32e3744` (merge do PR 84). Revisão e
achados em [auditoria do backend](BACKEND_AUDIT.md), seção 9.

| Verificação | Comando | Resultado |
|---|---|---|
| Cobertura da revisão | Seis revisores independentes | 527 de 527 arquivos Java de produção, 27 migrations, infraestrutura, CI, realm e scripts lidos por inteiro; nenhum defeito crítico ou alto |
| Expiração por inatividade no Tomcat real | Compose com `NEXUS_SESSION_IDLE_TIMEOUT=1m`, login, 75 s sem requisição | Imagem da `main`: `401 auth.authentication_required`, cookie mantido (defeito reproduzido). Imagem corrigida: `401 auth.session_expired`, cookie apagado, `nosniff` presente |
| Unitários | `./gradlew :backend:test` | 1.415 testes, 0 falhas (regra do timeout do contêiner, formato do identificador da trilha, leitura de projetos em transação somente leitura) |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.666 testes (1.415 + 1.251), 0 falhas, 0 ignorados. A primeira execução falhou em `AuditTrailSensitiveDataHttpIntegrationTest`: o trecho `4111` apareceu num UUID aleatório; corrigido e reexecutado |
| Runtime | Imagem `review2` | Smoke 34/34; laboratórios 54, 45, 24, 27, 31, 71, 14 e 27 sem falha; recuperação 29 PASS com saída `0` e a nova conferência de falhas; Trivy sem HIGH/CRITICAL corrigível |
| Documentação | `linkcheck`, `check-naming.sh` | 0 links quebrados; nomenclatura limpa |

### Suspensão e reativação de organizações (`ORG-04`) e fechamento do `R-17`

Executado em 2026-12-26 na branch `feat/organization-suspension`, criada da `main` em `59db978`.

| Verificação | Comando | Resultado |
|---|---|---|
| Procedimento no PostgreSQL real | `OrganizationSuspensionIntegrationTest` (10) | Transições com histórico e auditoria (autor `PLATFORM_OPERATOR`); histórico imune a `UPDATE`, `DELETE` e `TRUNCATE`; organização ativa sem data ou motivo de suspensão; alvo inválido (`NXO04`); repetição (`NXO03`), organização inexistente (`NXO02`), operador inexistente ou desativado (`NXO01`), motivo errado (`NXO04`), referência inválida (`23514`) não mudam nada; falha injetada na auditoria desfaz tudo; nenhum outro dado muda; runtime sem `EXECUTE` nem privilégio; outra organização intacta; serialização com quem trava a linha da organização |
| Efeito em HTTP | `OrganizationSuspensionHttpIntegrationTest` (5) | 16 operações de sessões abertas antes e da integração: `403 tenant.suspended`; organização listada como `SUSPENDED`; nada gravado; B intacta; convite aceito só depois da reativação; reativação devolve o mesmo acesso, revogada continua fora; PRO vencido durante a suspensão volta no FREE; corrida de criações com a suspensão mantém o contador igual aos projetos ativos |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest` (329) | Organização suspensa pelo procedimento real |
| Mutações | Três, com SQL válido, cada uma revertida (antes das correções da revisão) | Sem evento de auditoria, sem checagem de operador, sem incremento de versão: 3 de 3 reprovadas |
| Upgrade de banco existente | Compose no esquema de `59db978` com duas organizações do laboratório de onboarding, uma suspensa por SQL, imagem nova | 59 → 65 changesets; a organização recebe `UNRECORDED` e a data; os 2 eventos antigos ficam `IDENTITY`; `FORCE ROW LEVEL SECURITY` mantido em `tenants` e no histórico |
| Correções da revisão independente | Mesmos testes | Regra de consistência por coluna; lock `FOR NO KEY UPDATE`; alvo inválido como argumento errado; histórico imune a alteração; autor `PLATFORM_OPERATOR` sem identificador exposto (`actor.kind` no contrato); verificação da recuperação corrigida (motivo nulo, suspensão sem histórico); `GOV-35` aberto para o privilégio do operador |
| Recuperação | `recovery-lab.sh` | 29 PASS, com a organização suspensa restaurada com motivo, histórico e auditoria e o procedimento funcionando no banco restaurado |
| `R-17` | `StatementTimeoutIntegrationTest` (6) | Também cobre a leitura da API de integração e confirma que o administrador (runbooks) e a role de migrations não recebem o limite |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.660 testes (1.409 + 1.251), 0 falhas, 0 ignorados |
| Runtime | Imagem `org04b` (com as correções da revisão) | Smoke 34/34; laboratórios 54, 45, 24, 27, 31, 71, 14 e 27 sem falha; Trivy sem HIGH/CRITICAL corrigível |

### Leitura de projetos e tarefas pela API de integração (`API-07`)

Executado em 2026-12-26 na branch `feat/integration-read-api`, criada da `main` em `6011549`.

| Verificação | Comando | Resultado |
|---|---|---|
| Ponta a ponta com o catálogo de produção | `IntegrationProjectApiHttpIntegrationTest` (11) | Página e cursor, leitura, filtros, `project.not_found` e `task.not_found`, scope por rota, 16 tentativas de escrita negadas sem alterar nada, vínculo decide a organização, revogação imediata, suspensão, claim de tenant ignorado, limites e cursores inválidos, sem token; os quatro handlers declaram `IntegrationAccess` |
| Transação somente leitura | `IntegrationTransactionIntegrationTest` (5) | PostgreSQL recusa a escrita (`read-only transaction`); só linhas da organização; aninhamento de outra organização recusado; sem acesso nada roda |
| Catálogo | `IntegrationRouteCatalogTest` | Exatamente quatro `GET`, cada uma com seu scope |
| Contrato | `OpenApiContractIntegrationTest` (5), `OpenApiExamplesConformanceTest` (3) | Quatro operações sob `/api/v1` com `integrationToken` e o scope exato, sem CSRF, só `GET` |
| Mutações | Três, cada uma revertida | Transação de leitura e escrita; leitura de tarefas sem conferir o projeto; listagem de tarefas aberta por `projects:read`: 3 de 3 reprovadas |
| Keycloak real | `scripts/integration-api-demo.sh` | 27 de 27; `service-principal-link-demo` 14 de 14 (verificação de `403` atualizada para leitura `200` em A e `404` em B) |
| Smoke | `scripts/smoke-test.sh` | 34 de 34; a verificação "token com todos os scopes" passa a esperar `404 tenant.not_found` sem vínculo, em vez de `403` sem rota |
| Tripwires antigos | `HttpSecurityIntegrationTest`, `IntegrationRouteCatalogTest` | Fixavam "nenhuma rota em produção"; agora fixam a lista exata (quatro `GET`), `403` para todo caminho não declarado e `404 tenant.not_found` para a rota declarada sem vínculo |
| Unitários | `IntegrationReadUseCasesTest` (5) | Só a transação somente leitura; organização inteira; tarefas de projeto ausente nunca lidas; `task.not_found` |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.642 testes (1.407 + 1.235), 0 falhas, 0 ignorados |
| Runtime | Imagem `m2m` | Smoke 34/34; laboratórios 54, 45, 24, 27, 31, 71, 14 e 27 sem falha; recuperação 27 PASS |

### Limite de execução das instruções (`R-17`)

Executado em 2026-12-26 na branch `fix/statement-timeout`, criada da `main` em `20e959b`. Desenho,
valores e medição no [STACK](architecture/STACK.md), seção 7.8; emenda no
[ADR-006](adr/ADR-006-transactions-and-quota-enforcement.md), seção 1.

| Verificação | Comando | Resultado |
|---|---|---|
| Medição das instruções legítimas | `log_min_duration_statement = 0` no Compose, smoke e sete laboratórios | 2.939 instruções de `nexus_app`: p50 0,04 ms, p95 0,52 ms, p99 4,67 ms, máximo 709 ms (insert com lock) |
| Limite e precedência | `StatementTimeoutIntegrationTest` (5) | `8s` em toda conexão do pool, `0` na role de migrations; cancelamento ao atingir 8 s com rollback completo; `lock_timeout` continua falhando como espera por lock; conexão volta limpa; pool saturado se recupera em menos de 1 s |
| Ponta a ponta | `ProblemDetailsIntegrationTest` | `503 platform.dependency_unavailable` sem a instrução nem o motivo |
| Mutação | Parâmetro removido | 4 de 5 reprovados |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.620 testes (1.402 + 1.218), 0 falhas, 0 ignorados |
| Runtime | Imagem `r17` | Parâmetro no `application.yaml` empacotado; smoke 34/34; laboratórios 54, 45, 24, 27, 31, 71 e 13 sem falha; recuperação 27 PASS (migrations não afetadas) |

### Aceite em lote das entregas da fundação (`D-B`)

Autorizado pelo responsável em 2026-12-26, condicionado a cada critério comprovado por código,
testes e evidência. Reconferido nesta data contra a `main` e o gate completo acima.

| Item | Evidência reconferida | Resultado |
|---|---|---|
| `FND-01` | Gate completo; lockfiles estritos; `spotlessCheck` no `check`; STACK atualizado | `Concluído` |
| `FND-02` | `ApplicationHealthIntegrationTest` (3); nove módulos com as três camadas | `Concluído` |
| `FND-03` | `ModularMonolithArchitectureTest` (18); `ArchitectureRulesDetectionTest` (35) com violações propositais | `Concluído` |
| `FND-04` | `DatabaseFoundationIntegrationTest` (15), PostgreSQL real; três roles | `Concluído` |
| `FND-06` | Imagem não-root, healthchecks, limites; `InfrastructureImagePinningTest` (8); Compose `healthy` nos laboratórios | `Concluído` |
| `FND-07` | `.gitignore`, `SECURITY.md`, `.editorconfig`, `.dockerignore`, `.env.example`, README | `Concluído` |
| `FND-08` | Gates rodam em todo PR e em cada commit da `main` | **`Bloqueado` (`EXT-06`)**: sem proteção da `main`, não bloqueiam merge |
| `FND-09` | CodeQL, Gitleaks, Trivy e SBOM executam | **`Bloqueado` (`EXT-07`)**: alertas do CodeQL não triados (API `403`) |
| `FND-11` | `RepositoryFilesTest` (3); entradas declaradas cobrem os arquivos lidos | `Concluído` |
| `FND-12` | Concorrência por SHA em `push`; `11dffec`, `ad31d88`, `06b8f2c`, `20e959b` com `CI` e `CodeQL` próprios | `Concluído` |
| `SEC-06` | Quatro suítes unitárias (22) e quatro de integração do provedor de identidade no gate | `Concluído` |
| `API-03` | `OpenApiContractIntegrationTest` (5), `ProductionClasspathTest` (2), `OpenApiExamplesConformanceTest` (3) | `Concluído` |

### Revisão final do contrato e gate pré-push (`API-03`, `INC-02`)

Executado em 2026-12-26 na branch `chore/pre-push-gate-and-openapi-review`, criada da `main` em `ad31d88`.

| Verificação | Comando | Resultado |
|---|---|---|
| Classpath de produção | `ProductionClasspathTest` (2), lockfile | springdoc, `swagger-core`, `swagger-models` e Jackson 2 fora de `compileClasspath`, `runtimeClasspath` e `productionRuntimeClasspath`; `swagger-annotations-jakarta` e Jackson 3 em produção |
| Jar empacotado | `unzip -l` do `bootJar` | `BOOT-INF/lib` sem springdoc, `swagger-core` nem Jackson 2; `application.yaml` sem springdoc |
| Mutações dos exemplos | Duas no contrato, cada uma revertida | 2 de 2 reprovadas: token opaco de 43 caracteres; slug inválido |
| Exemplos | `OpenApiExamplesConformanceTest` (3) | Os 9 corpos de requisição passam no Bean Validation e nos objetos de valor do domínio; todo exemplo de sucesso só usa campos declarados; nenhum e-mail fora de `example.com` nem valor opaco longo |
| Códigos de sucesso | Contrato × evidência de autorização | 27 de 27 conferem com a coluna OWNER que a suíte HTTP prova |
| Gate pré-push | `scripts/git-hooks/test-pre-push.sh` | 10 de 10, em 13 execuções seguidas: push limpo publicado; credencial sintética recusada com remoto inalterado; credencial apagada depois ainda recusada, também como branch nova (não criada); falha do scanner recusada; varredura com código 0 sem commit lido recusada; push limpo publicado de novo. Uma execução, antes da regra da varredura vazia, publicou a credencial no remoto descartável; ver [`PRE_PUSH_GATE.md`](operations/PRE_PUSH_GATE.md), seção 4 |
| Mutações do hook | Três, cada uma revertida | 3 de 3 reprovadas: achado ignorado; falha do scanner ignorada; varredura vazia ignorada |

### Contrato OpenAPI 3.1 (`API-03`)

Executado em 2026-12-26 na branch `feat/openapi-browser-contract`, criada da `main` em `1fe90b9` depois do PR 77.

| Verificação | Comando | Resultado |
|---|---|---|
| Compatibilidade | Aplicação com springdoc 3.2.0 e Boot 4.1.4 | Sobe e gera OpenAPI 3.1.0; `swagger-core` 2.2.55 traz Jackson 2.21.9 (gerenciado pelo BOM) ao lado do Jackson 3 da aplicação; lockfiles regenerados |
| Contrato | `OpenApiContractIntegrationTest` (5) | Gerado igual ao versionado e determinístico; as 28 rotas de `/app/api/**` mais login e logout presentes; cada operação com id único, resumo, uma tag conhecida, sessão, CSRF nas alterações, sucesso e `401`; todo código citado no catálogo com o mesmo status e exemplo coerente; nenhum tipo interno nem método de validação no contrato |
| Mutações do gate | Quatro defeitos, um de cada vez | 4 de 4 reprovadas: resumo alterado sem regenerar; código com status errado; CSRF retirado das alterações; tipo interno de volta ao contrato |
| Revisão do gerado | Leitura do contrato | Sete defeitos corrigidos antes do commit: esquemas de sucesso ausentes, `JsonNode` vazando, `400` genérico em rotas sem corpo, `instance` fixo nos exemplos, dois esquemas `Item` com o mesmo nome, métodos `@AssertTrue` como propriedades, `paths-to-match` com um prefixo inexistente |
| Exposição em runtime | Imagem da branch, Compose | `/v3/api-docs`, `/v3/api-docs.yaml` e `/swagger-ui.html`: `401` para anônimo e para uma sessão válida |
| Runtime | Smoke e laboratórios | Smoke 34/34; laboratórios 54/54, 45/45, 24/24, 27/27, 31/31, 71/71, 13/13 |
| Recuperação e scanners | `recovery-lab.sh`, Trivy, Gitleaks | 27 `PASS`; 0 HIGH/CRITICAL corrigível, inclusive nas dependências novas; Gitleaks no intervalo da branch registrado no PR |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.609 testes (1.397 unitários, 1.212 de integração), 0 falhas, 0 ignorados. A `main` em `1fe90b9` tem 2.604: +5 de integração, nenhum removido. O gate desta branch, antes do PR 77, falhou 2 de 2 vezes por `R-18`, corrigido à parte |

### Segurança da auditoria (`AUD-04`)

Executado em 2026-12-25 na branch `feat/audit-security`, criada da `main` em `ece1ad5`.

| Verificação | Comando | Resultado |
|---|---|---|
| Catálogo | `AuditActionTest` (38) | As 21 entradas cabem nos formatos da trilha, códigos únicos, tipo de recurso coerente com a ação, só a troca de papel leva papéis; 14 valores sensíveis ou livres (e-mail, nome, JWT, token, cartão com e sem separadores, CPF, senha, UUID em maiúsculas, entre chaves ou com espaço, `x`, vazio) recusados por todas as ações, sem repetir o valor na mensagem |
| Registros | `AuditRecordTest` (3) | Tipo sempre o da ação; troca de papel exige os dois papéis, outras ações nenhum; identificador sensível e troca de papel em lote recusados. Achou um defeito real antes do commit: meio par de papéis era aceito; corrigido |
| Documento | `AuditActionCatalogDocumentTest` (1) | Tabela do `AUDIT.md` igual ao catálogo, linha a linha; o documento passou a ser entrada declarada da tarefa de testes |
| Banco | `AuditTrailSecurityIntegrationTest` (2), papel de runtime | Sete identificadores aceitos pela constraint antiga (token, JWT curto, cartão, CPF, nome, UUID em maiúsculas, par com texto) recusados por `audit_events_resource_id_identifier` (`23514`); todo evento gravado no banco de testes segue o catálogo e não tem `@` |
| Fluxo HTTP | `AuditTrailSensitiveDataHttpIntegrationTest` (1) | Organização com nome de pessoa, convite para um e-mail, aceite, projeto com cartão e e-mail, tarefa com telefone e senha: os eventos existem e nenhum desses valores, nem o token do convite, aparece em coluna alguma da trilha nem na resposta da consulta |
| Regressão | Testes que montavam registros com texto livre | Migrados ao catálogo com identificadores UUID, sem mudar o que provam; o teste do par de papéis passou a usar um identificador válido para continuar isolando a regra que testa |
| Mutações | Oito defeitos, um de cada vez | 8 de 8 reprovadas: identificador não verificado; UUID em maiúsculas aceito; valor recusado repetido na mensagem; meio par de papéis aceito; lote sem verificação; constraint de volta só aos caracteres; linha do catálogo divergente do documento; criação de projeto auditada como alteração |
| Índices do `AUD-03` | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, índices removidos em transação desfeita | Antes: filtros seletivos com 481 a 546 buffers e até 2,76 ms; depois: 3 a 56 buffers e até 0,26 ms; sem filtro, igual. Escrita: +6,3 µs por evento (21,0 → 27,3 µs) ([tabela](architecture/AUDIT.md#64-confirmação-dos-índices-do-aud-03)) |
| Migration | Banco de laboratório | Constraint aplicada sobre 201.149 eventos sem nenhuma recusa; depois dos laboratórios, 0 desvios em 17 ações distintas |
| Runtime | Imagem da branch, Compose | Smoke 34/34; laboratórios 54/54, 45/45, 24/24, 27/27, 31/31, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` | 27 `PASS`, catálogo idêntico com 289 fatos (a constraint nova incluída); controles negativos com as mesmas contagens |
| Scanners | Trivy, Gitleaks | 0 HIGH/CRITICAL corrigível; Gitleaks no intervalo da branch registrado no PR |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.601 testes (1.397 unitários, 1.204 de integração), 0 falhas, 0 ignorados. A `main` em `ece1ad5` tem 2.556: +45 (42 unitários, 3 de integração), nenhum removido; alterados: dublês e fixtures que liam a ação como texto ou usavam identificadores livres |

### Consulta da trilha de auditoria (`AUD-03`)

Executado em 2026-12-25 na branch `feat/audit-trail-query`, criada da `main` em `b035170`.

| Verificação | Comando | Resultado |
|---|---|---|
| Caso de uso | `DefaultListAuditEventsUseCaseTest` (6) | MANAGER, MEMBER e VIEWER recusados antes de qualquer transação; OWNER e ADMIN leem numa transação somente leitura com duas consultas de negócio (página e um lote de nomes dos autores distintos); autor que saiu fica sem nome; linha a mais indica a próxima página |
| Cursor | `AuditCursorCodecTest` (2) | Ida e volta em microssegundos sem expor o identificador; cursor de outra organização, de outros filtros ou editado recusado |
| PostgreSQL real | `AuditTrailQueryIntegrationTest` (5), papel de runtime | Sete eventos no mesmo instante paginados de três em três sem lacuna nem repetição, desempate decrescente; cada filtro restringe; B nunca aparece em A; período `[from, to)` na fronteira exata; nome atual, nenhum para membro sem nome e para quem saiu; troca de papel com os dois papéis; runtime não altera, não apaga nem lê `correlation_id` (`42501`) |
| HTTP | `AuditHttpIntegrationTest` (2) | Três páginas pelo cursor; sem e-mail, `correlation_id` ou preço; `no-store`; seis filtros malformados com `400 audit.invalid_filter` sem ecoar o valor; cursor de outro filtro com `audit.invalid_cursor`; `limit=101` com `request.validation_failed` |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 27 rotas × 12 chamadores = 324 células, mais 5 cenários (329); linha nova publicada |
| Privilégios | `EffectivePrivilegeInventoryIntegrationTest` (3) | Nove colunas de `SELECT` na lista escrita; ausência de `correlation_id`, `UPDATE`, `DELETE` e `TRUNCATE` provada |
| Mutações | Oito defeitos, um de cada vez | 8 de 8 reprovadas: filtro de ação removido; desempate invertido; fim do período inclusivo; nomes não buscados; permissão removida; formato do identificador de recurso não validado; impressão digital do cursor ignorada; `correlation_id` concedido na migration |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, 200.000 eventos em 10 organizações | Sem filtro, página 200 e últimos 7 dias: 0,27 a 0,32 ms, 54 a 56 buffers. Filtro seletivo sem índice próprio percorria a trilha inteira da organização (pior caso 2,6 a 3,0 ms, 546 buffers, linear); com os dois índices novos, 0,12 a 0,35 ms, 2 a 56 buffers ([tabela](architecture/AUDIT.md#54-desempenho-medido)) |
| Runtime | Imagem da branch, Compose | Smoke 34/34; `scripts/member-administration-demo.sh` 31/31 (sete verificações novas da trilha); demais laboratórios 54/54, 45/45, 24/24, 27/27, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` | 27 `PASS`, 0 `FAIL`; controles negativos com as mesmas contagens de antes |
| Scanners | Trivy, Gitleaks | 0 HIGH/CRITICAL corrigível; Gitleaks no intervalo da branch registrado no PR |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.556 testes (1.355 unitários, 1.201 de integração), 0 falhas, 0 ignorados. A `main` em `b035170` tem 2.529: +27 (8 unitários; 19 de integração: 5 PostgreSQL, 2 HTTP, 12 células de autorização), nenhum removido; alterados: lista de privilégios efetivos e a garantia de leitura da runtime, agora restrita às colunas exibidas |

### Consulta de consumo e de assinatura (`ENT-05`)

Executado em 2026-12-25 na branch `feat/plan-and-usage-query`, criada da `main` em `3fcfff3`.

| Verificação | Comando | Resultado |
|---|---|---|
| Caso de uso | `DefaultGetEntitlementSummaryUseCaseTest` (8) | Os cinco papéis leem, numa transação somente leitura e numa leitura; FREE sem período; PRO vigente com datas e 50; depois do PRO, 8 ativos acima do FREE, 0 vagas; sem contador ou sem FREE, falha fechada |
| HTTP e PostgreSQL | `EntitlementHttpIntegrationTest` (3) | Organização nova FREE 0 de 5 nas duas rotas, `no-store`, sem preço nem pagamento; PRO vigente com fim do período e 43 vagas; plano cheio com 0 vagas e não acima do limite; depois do PRO, FREE, 0 vagas, acima do limite; projetos de B, da mesma pessoa, nunca somados em A |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 26 rotas × 12 chamadores = 312 células, mais 5 cenários (317); duas linhas novas publicadas |
| Mutações | Cinco defeitos, um de cada vez | 4 de 4 reprovadas ("acima do limite" como "zero vagas", pego pelo caso do plano cheio, acrescentado depois que esta mutação sobreviveu à primeira bateria; período mostrado no FREE; vagas negativas; período omitido no PRO). A remoção do `no-store` é mutante equivalente: o Spring Security já envia `no-store` em toda resposta; o cabeçalho explícito fica como defesa documentada |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` | 0,26 ms, índice da chave de `subscriptions` |
| Runtime | Imagem da branch, Compose | Smoke passou; `scripts/project-quota-demo.sh` 45/45 (as duas rotas com o contador real e FREE sem período); demais laboratórios 54/54, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação e scanners | `recovery-lab.sh`, Trivy, Gitleaks | 25 `PASS`, 0 `FAIL`; 0 HIGH/CRITICAL corrigível; sem vazamento |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.529 testes (1.347 unitários, 1.182 de integração), 0 falhas, 0 ignorados. A `main` em `3fcfff3` tem 2.494: +35 (8 unitários; 27 de integração, dos quais 24 células da suíte de autorização), nenhum removido |

### Plano vigente e expiração (`ENT-04`)

Executado em 2026-12-25 na branch `feat/plan-validity`, criada da `main` em `7c1d5ae`.

| Verificação | Comando | Resultado |
|---|---|---|
| Domínio | `ProjectQuotaRulesTest` (+1) | "Acima do limite" só estritamente acima; vagas livres nunca negativas; fronteiras do período (início conta, fim não), suspenso, futuro e sobreposto já cobertos |
| PostgreSQL real | `PlanValidityIntegrationTest` (6), papel de runtime, instantes do relógio do banco | PRO que ainda não começou deixa FREE; depois do PRO, 8 projetos ficam, um é renomeado, arquivar devolve uma vaga cada, criação recusada no limite e aceita com 4 ativos, contador igual aos ativos; **criação cuja transação começou antes do fim do PRO (conferido em `pg_stat_activity`) e só obteve a trava depois decide como FREE e é recusada**, 2 repetições; controle com a mesma espera sem vencimento passa; suspensão e reativação não mudam o fim do período |
| Mutações | Três defeitos, um de cada vez | 3 de 3 reprovadas: instante de volta ao `now()` (o caso obrigatório falha nas duas repetições); "acima do limite" incluindo o limite; vagas livres negativas |
| Regressão | Criação, arquivamento e concorrência de quota | 122 testes afetados pela mudança da trava, 0 falhas |
| Runtime | Imagem da branch, Compose | Smoke passou; laboratórios 54/54, 41/41, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` | 25 `PASS`, 0 `FAIL` |
| Scanners | Trivy, Gitleaks | 0 HIGH/CRITICAL corrigível; sem vazamento |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.494 testes (1.339 unitários, 1.155 de integração), 0 falhas, 0 ignorados. A `main` em `7c1d5ae` tem 2.487: +7 (1 unitário, 6 de integração), nenhum removido; alterados: dublês de `LockedUsage` (componente renomeado para `lockedAt`) |

### Regressão e isolamento de tarefas (`TSK-04`)

Executado em 2026-12-25 na branch `test/task-regression-and-isolation`, criada da `main` em `6863c0d`. Nenhuma linha de código de produção mudou (`git diff origin/main -- backend/src/main`: 0 linhas).

| Verificação | Comando | Resultado |
|---|---|---|
| Projeto arquivado | `TaskArchivedProjectIntegrationTest` (4), papel de runtime | Leitura por OWNER, MANAGER e MEMBER; criar e as seis alterações (título, prazo, estado, reabertura, responsável, remover responsável) por OWNER e MANAGER, e a do MEMBER responsável, recusadas com `409`; remover participante `409`; estado das tarefas e das participações idêntico e nenhum evento além de `task.created`; rebaixamento a VIEWER não toca as tarefas; saída do responsável desatribui as duas tarefas, com o OWNER como autor, e remove a participação |
| Arquivamento × rebaixamento | `TaskDemotionArchiveOrderIntegrationTest` (12), ordens fixadas por linha segurada e espera conferida em `pg_stat_activity`; 3 execuções da classe, 36 de 36 | Arquivamento antes: tarefa preservada, nenhum evento. Rebaixamento antes: tarefa desatribuída, um evento, arquivamento depois. Arquivamento por MANAGER enquanto o rebaixamento espera na tarefa: o arquivamento termina sem esperar, o rebaixamento desatribui (o PostgreSQL relê a tarefa, não o projeto do snapshot), auditado. Arquivamento por OWNER durante o rebaixamento: espera atrás dele, os dois terminam, sem deadlock, um `project.archived` |
| Isolamento (`ISO-05`) | `BusinessTablesIsolationIntegrationTest` (+1), pool de uma conexão | Tarefas de B invisíveis e inalcançáveis por `UPDATE` (0 linhas); `tenant_id`, `project_id`, criador, versão, datas e `DELETE` `42501`; `INSERT` para B `42501`; projeto, criador e responsável de B `23503`; sem contexto `42501`; estado de B inalterado. Declarações constantes com parâmetros |
| Policy de `tasks` | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` | Página por projeto `Index Only Scan` em `tasks_listing` com a policy no `Index Cond`, 0,41 ms; tenant sem tarefas 0,21 ms; tenant com 26.000 tarefas, contagem em varredura com o filtro da policy, 11,5 ms |
| IDOR/BOLA (`ACC-05`) | `AuthorizationBoundaryHttpIntegrationTest.tasksOfAnotherOrganizationOrProjectAreNotFoundThroughThisOne` | Tarefa de B e de outro projeto de A pela rota de um projeto de A `404 task.not_found` (`GET` e `PATCH`); projeto de B pela rota de A `404 project.not_found`; rotas de B `404 tenant.not_found`; membro de B como responsável `422 task.assignee_not_participant`; tarefas de A e B inalteradas. Suíte: 288 células e 5 cenários |
| Privilégios (`ISO-04`) | `EffectivePrivilegeInventoryIntegrationTest`, verificadores de catálogo | Inventário inalterado; `tasks` aceita pelos verificadores |
| Mutações | Cinco defeitos, um de cada vez | 5 de 5 reprovadas, cada uma pelo teste novo que a mira: policy de `tasks` aberta; `DELETE` concedido; alteração aceita em arquivado; rebaixamento alcançando arquivados; leitura sem filtrar o projeto |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` | Origem com 3 tarefas; catálogo (286 fatos) e dados (15 tabelas, 52 changesets) idênticos; 25 `PASS`, 0 `FAIL`, três novos de tarefas; controle negativo do invariante do VIEWER feito à parte (600 desvios apontados, rebaixamento desfeito) |
| Runtime | Imagem da `main`, Compose | Smoke passou; laboratórios 54/54, 41/41, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.487 testes (1.338 unitários, 1.149 de integração), 0 falhas, 0 ignorados. A `main` em `6863c0d` tem 2.469: +18 de integração (4 de projeto arquivado, 12 da corrida arquivamento × rebaixamento, 1 de isolamento, 1 cenário IDOR), nenhum removido; alterados: suíte de isolamento e suíte de autorização (um cenário cada) |

### Alterar, transicionar e atribuir tarefas (`TSK-03`)

Executado em 2026-12-25 na branch `feat/task-update-and-assignment`, criada da `main` em `b890f6a`.

| Verificação | Comando | Resultado |
|---|---|---|
| Matriz | `RolePermissionMatrixTest` | 120 células (permissão nova `TASK_HOLD_ASSIGNMENT`: P, P, P, P, ❌), cada uma perguntada sem fatos, com fatos favoráveis e quebrando cada condição |
| Casos de uso | `DefaultUpdateTaskUseCaseTest` (7), `ReleaseTasksOnRoleChangeTest` (5), `DefaultCreateTaskUseCaseTest` (+1), `MemberAdministrationUseCaseTest` (+1) | MEMBER com título e VIEWER recusados sem transação; ordem projeto → tarefa → associações → `UPDATE` → auditoria; MEMBER responsável só o estado, não responsável recusado na transação; um evento por tipo; VIEWER recusado como novo responsável e como responsável mantido numa reabertura, e reabertura sem ele no mesmo pedido; histórico de tarefa concluída preservado numa edição; arquivado → transição → `If-Match`; mudança sem efeito sem escrita; só rebaixamento a VIEWER libera tarefas, promoção não; mudança de papel entrega o papel anterior e o novo, depois da auditoria |
| PostgreSQL real | `TaskUpdateIntegrationTest` (8), papel de runtime | MANAGER atribuído muda tudo numa versão com um evento por tipo e autor; prazo removido com `null`; MEMBER responsável conclui e reabre a própria tarefa e nada mais; VIEWER recusado como responsável na criação e no `PATCH`; recusas sem efeito (arquivado, transição, versão velha, tarefa de outro projeto); **rebaixamento real a VIEWER libera `TODO`, `IN_PROGRESS` e `BLOCKED` de projeto ativo com o OWNER como autor, preserva `DONE`, `CANCELED`, arquivado e a tarefa da organização B; promoção não restaura**; reabertura com responsável VIEWER `422` e com outro responsável no mesmo pedido aceita; falha do lado das tarefas desfaz a mudança de papel; falha da auditoria desfaz o `PATCH` |
| Concorrência | `TaskUpdateConcurrencyIntegrationTest` (18) | Linha disputada segura e espera conferida em `pg_stat_activity`, cada cenário 3 vezes: 5 alterações da mesma versão → 1 gravada, 4 `412`; atribuir × rebaixar → nunca VIEWER responsável; rebaixamento enfileirado antes → atribuição `422` (determinístico); reabrir × rebaixar → nunca tarefa aberta com VIEWER; arquivamento enfileirado antes → alteração `409`; atribuir × remover do projeto → nunca responsável sem participação |
| HTTP | `TaskHttpIntegrationTest` (+1) | `428` sem `If-Match`; `200` com `ETag "1"`; `412 task.version_mismatch`; `400 task.invalid_status` (inclusive `null`), `task.invalid_title`, `task.invalid_due_date` para `2027-02-30`, `2027-3-1`, `31/03/2027` e data com hora; `422 task.assignee_not_eligible`; `403` para MEMBER não responsável, VIEWER e MEMBER renomeando; MEMBER responsável conclui; `409 task.invalid_transition`; CSRF |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 24 rotas × 12 chamadores = 288 células, mais 4 cenários (292); linha nova publicada |
| Prazo opcional (`GOV-13`) | HTTP, PostgreSQL | Coluna `date` sem hora nem fuso; só `AAAA-MM-DD` aceito na criação e no `PATCH`; devolvido como enviado; removido com `null`; sem notificação. Conforme a decisão |
| Atribuições legadas | Consulta como superusuário no banco do laboratório | 0 tarefas abertas de projetos ativos com VIEWER responsável; 0 com VIEWER em qualquer estado, entre 25.001 |
| Mutações | Quatorze defeitos, um de cada vez | 14 de 14 reprovadas: sem recusa antes da transação; sem reconferência na transação; "é o responsável" sempre verdadeiro; arquivado aceito; sem `If-Match`; reabertura sem revalidar; responsável novo sem travar a associação; sem auditoria; rebaixamento sem liberar; liberação alcançando arquivados; liberação alcançando concluídas; `UPDATE` sem comparar a versão; mudança de papel sem chamar o contrato; VIEWER podendo ter tarefas na matriz |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, laboratório | Ler a tarefa 0,15 ms; `UPDATE` com versão 1,28 ms; rebaixamento com 600 tarefas abertas (e 800 que não mudam) 8,93 ms ([tarefas](architecture/TASKS.md)) |
| Runtime | Imagem da branch, Compose | Smoke passou; `scripts/project-workspace-demo.sh` 54/54 (Carla, MEMBER responsável, inicia a tarefa com `ETag "1"`, não renomeia, `ETag` velho `412`, movimento auditado com ela como autora; saída deixa a tarefa `IN_PROGRESS` sem responsável); demais laboratórios 41/41, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 22 `PASS`, 0 `FAIL` |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.469 testes (1.338 unitários, 1.131 de integração), 0 falhas, 0 ignorados. A `main` em `b890f6a` tem 2.401: +68 (29 unitários, dos quais 15 células da matriz; 39 de integração, dos quais 12 células da suíte de autorização), nenhum removido; alterados: matriz, suíte de autorização, testes que constroem a mudança de papel (dublê ou contrato novo) e dublês de `TaskStore` |

### Criar, listar e ler tarefas (`TSK-02`)

Executado em 2026-12-25 na branch `feat/task-creation-and-listing`, criada da `main` em `8a34abe`.

| Verificação | Comando | Resultado |
|---|---|---|
| Casos de uso e borda | `DefaultCreateTaskUseCaseTest` (10), `TaskCursorCodecTest` (2) | Ordem transação → projeto `FOR SHARE` → associações → participação → `INSERT` → auditoria; sem responsável, só a associação de quem cria; MEMBER, VIEWER e título inválido recusados sem transação; papel travado decide (`404`, `403`, `404 tenant.not_found`); arquivado recusado depois da autorização; responsável sem associação ativa ou fora do projeto `422`; cursor de outro projeto, organização ou filtro, ou editado, recusado |
| PostgreSQL real | `TaskCreationAndReadingIntegrationTest` (8), papel de runtime | OWNER, ADMIN e MANAGER atribuído criam `TODO` na versão 0 com autor auditado; MEMBER e VIEWER `403`, MANAGER não atribuído, projeto desconhecido e de B não encontrados; arquivado `409`; responsável fora do projeto, revogado, desconhecido e de B recusados; papel perdido depois da resolução pego na transação; leitura e lista por todo leitor do projeto, `404` para quem não lê; tarefa de outro projeto `404 task.not_found`; páginas sem buraco nem repetição com o mesmo `created_at` (desempate por identificador) e filtro aplicado dentro da consulta; arquivado continua listando |
| Concorrência | `TaskCreationConcurrencyIntegrationTest` (12) | Linha disputada segura e espera conferida em `pg_stat_activity`: criar × arquivar → só os dois desfechos da ordem de locks (recusa `409` sem tarefa, ou criação e arquivamento com uma tarefa); arquivamento enfileirado antes da criação → criação `409` (determinístico, prova o `FOR SHARE`); criar com responsável × saída desse responsável → nenhuma tarefa fica atribuída a quem saiu, com `task.unassigned` quando a criação vence; 10 criações simultâneas no mesmo projeto → 10 tarefas e 10 eventos; cada um 3 vezes |
| HTTP | `TaskHttpIntegrationTest` (3) | `201` com `Location` e `ETag "0"`, título normalizado, corpo não escolhe estado nem versão; leitura com o mesmo `ETag`; `403`, `404 project.not_found`, `404 tenant.not_found`, `400 task.invalid_title`, `task.invalid_due_date`, `task.invalid_filter`, `422 task.assignee_not_participant` (inclusive malformado), CSRF, `404 task.not_found`, `409 project.archived`; segunda página pelo cursor e cursor de outro filtro `400 task.invalid_cursor`; nenhuma resposta cita SQL ou constraint |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 23 rotas × 12 chamadores = 276 células, mais 4 cenários (280); três linhas novas publicadas |
| Privilégios | `EffectivePrivilegeInventoryIntegrationTest` | Inventário inalterado: nenhum grant novo |
| Mutações | Doze defeitos, um de cada vez | 12 de 12 reprovadas: sem recusa antes da transação; matriz reconferida com permissão de leitura; arquivado aceito; responsável sem associação ativa aceito; responsável fora do projeto aceito; projeto sem `FOR SHARE` (pego pela corrida determinística); lista sem decisão de leitura; filtro de estado ignorado; cursor inclusivo (repete a última); cursor sem conferir a impressão digital; sem auditoria; leitura sem filtrar o projeto |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, projeto com 5.002 tarefas | 1ª página 0,23 ms e página do meio 0,24 ms por `tasks_listing`; filtro de estado 1,58 ms (lê ~255 linhas para 51); filtro por responsável 0,15 ms por `tasks_by_assignee`; leitura 0,17 ms ([tarefas](architecture/TASKS.md)) |
| Runtime | Imagem da branch, Compose | Smoke passou; `scripts/project-workspace-demo.sh` 48/48 (Ana cria tarefa para Carla no projeto, Carla MEMBER não cria, lista com filtro de responsável, filtro inválido `400`, saída de Carla deixa a tarefa `TODO` sem responsável com `task.unassigned` auditado); demais laboratórios 41/41, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 22 `PASS`, 0 `FAIL` |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.401 testes (1.309 unitários, 1.092 de integração), 0 falhas, 0 ignorados. A `main` em `8a34abe` tem 2.330: +71 (12 unitários; 59 de integração, dos quais 36 células da suíte de autorização), nenhum removido; 2 alterados (suíte de autorização; dublê de `ProjectMemberUseCasesTest`) |

### Domínio e persistência de tarefas (`TSK-01`)

Executado em 2026-12-25 na branch `feat/task-domain`, criada da `main` em `4c83c23`.

| Verificação | Comando | Resultado |
|---|---|---|
| Domínio | `TaskRulesTest` (37) | As 25 combinações de estado contra a tabela aprovada escrita à parte (permitidas mudam só o estado; mesmo estado é nada; demais `task.invalid_transition`); só `CANCELED` terminal; `DONE` só reabre; criação em `TODO`; prazo opcional que entra, muda e sai; mudança sem efeito não é mudança; título de uma linha (quebra vira espaço) e limites em code points; identificador só UUID v4 canônico |
| Casos de uso | `ProjectMemberUseCasesTest` (+1, alterado) | Remoção de participante desatribui as tarefas antes da participação, com `task.unassigned`; na saída, tarefas antes das participações |
| PostgreSQL real | `TaskStoreIntegrationTest` (7), `TaskUnassignmentIntegrationTest` (4), papel de runtime | Nasce `TODO` na versão 0; versão comparada no `UPDATE` e movida uma vez; responsável não participante recusado pela FK; nada cruza organizações (projeto, criador e tarefas de B); `project_id`, `tenant_id`, criador, versão, datas, `DELETE` e status no `INSERT` recusados (`42501`); constraints espelham o domínio; participação com tarefa atribuída não sai em silêncio (`tasks_assignee_fkey`); remoção de participante desatribui só naquele projeto, com autor auditado e versão movida; saída desatribui inclusive em arquivado; remoção em arquivado recusada sem efeito; rollback da auditoria |
| Concorrência | `TaskLockOrderConcurrencyIntegrationTest` (6) | Ordem emendada do ADR-006: saída × remoção de participante do mesmo membro e saída × arquivamento do projeto das tarefas, cada uma 3 vezes, sem deadlock, nenhuma atribuição restante, um `task.unassigned` por tarefa; suítes concorrentes existentes verdes |
| Privilégios | `EffectivePrivilegeInventoryIntegrationTest` | Inventário com os grants de `tasks`; verificadores de catálogo de RLS aceitaram a tabela sem ajuste |
| Mutações | Dez defeitos, um de cada vez | 10 de 10 reprovadas: sem `BLOCKED → DONE`; `DONE → CANCELED` permitido; mesmo estado como transição; sem conferir a tabela; revisão sem efeito gravada; `UPDATE` sem versão; desatribuição sem auditoria; remoção de participante sem desatribuir; saída sem desatribuir; desatribuição fora do projeto |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, 20.000 tarefas no laboratório | Ler 0,15 ms; inserir 2,15 ms; alterar 1,04 ms; desatribuir no projeto 1,10 ms e na saída (400) 6,11 ms por `tasks_by_assignee`; conferência da FK ao remover participação 0,20 ms ([tarefas](architecture/TASKS.md)) |
| Runtime | Imagem da branch, Compose | Smoke passou; laboratórios 41/41, 41/41, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 22 `PASS`, 0 `FAIL`; catálogo (286 fatos) e dados idênticos (15 tabelas, 52 changesets); dado sintético de tarefa fica para o `TSK-04` |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.330 testes (1.297 unitários, 1.033 de integração), 0 falhas, 0 ignorados. A `main` em `4c83c23` tem 2.275: +55 (38 unitários; 17 de integração), nenhum removido; 2 alterados (inventário; unitário de participantes) |

### Participantes de projetos (`PRJ-05`)

Executado em 2026-12-25 na branch `feat/project-participants`, criada da `main` em `d587439`.

| Verificação | Comando | Resultado |
|---|---|---|
| Casos de uso e borda | `ProjectMemberUseCasesTest` (10), `DefaultLockMemberPairUseCaseTest` (2), `ProjectMemberCursorCodecTest` (2), `MemberAdministrationUseCaseTest` (assertivas novas) | Ordem projeto → associações → escrita → auditoria; MEMBER e VIEWER sem transação; papel travado decide (`404`, `403`, `404 tenant.not_found`); arquivado `409`; só alvo ativo entra, qualquer um sai; auditoria só com mudança; saída audita cada projeto; par com a mesma pessoa vira uma identidade; cursor preso ao projeto; remoção entrega a saída ao contrato e recusa não entrega |
| PostgreSQL real | `ProjectParticipantsIntegrationTest` (12), papel de runtime | Atribuição por OWNER, ADMIN e MANAGER atribuído abre o projeto; repetição sem evento; remoção fecha; recusas sem efeito; revogado, de outra organização e desconhecido recusados igual e a FK composta recusa outra organização; arquivado `409` e lista; criador e a si mesmo removíveis; papel perdido na transação; rollback da auditoria; **saída remove todas as atribuições, inclusive de arquivados, com autor auditado, e a associação reativada não lista nenhum projeto**; rollback da limpeza desfaz a remoção; saída em B não toca A; páginas sem buraco nem repetição |
| Concorrência | `ProjectParticipantsConcurrencyIntegrationTest` (15) | Linha disputada segura e espera conferida em `pg_stat_activity`: 5 atribuições iguais → 1 linha e 1 evento; atribuir × remover o alvo da organização → nenhuma atribuição sobra; atribuir × desatribuir; atribuir × arquivar → nunca em arquivado; atribuir × rebaixar quem chama → papel do commit; cada um 3 vezes |
| HTTP | `ProjectParticipantsHttpIntegrationTest` (3) | `204` idempotentes, leitura aberta e fechada pela atribuição, lista com `identityId` e `assignedAt`; `403`, `404`, CSRF, `404 project.member_not_found` (outra organização, desconhecido, malformado), `409`; cursor de outro projeto `400` |
| Isolamento e privilégios | `BusinessTablesIsolationIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` | De A, `DELETE` em `project_members` não alcança B; inventário com `project_members DELETE` e `assigned_at SELECT` |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 20 rotas × 12 chamadores = 240 células, mais 4 cenários (244); três linhas novas publicadas |
| Mutações | Onze defeitos, um de cada vez | 11 de 11 reprovadas: saída sem limpar atribuições; alvo inativo aceito; sem reconferência da matriz; arquivado aceito; sem recusa antes da transação; sem auditoria; auditoria sem mudança; par sem `FOR SHARE` (pego só pela corrida com a saída); lista sem decisão de leitura; cursor sem conferir o projeto; par com `Set.of` |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, laboratório | Página de membros 0,09 ms pela PK; atribuir 0,16 ms; remover 0,12 ms; saída com 203 atribuições 0,38 ms pelo índice novo; saída com 10.000 (97% da tabela) 9,0 ms em varredura, escolha correta do planejador. Durante a medição, 200 atribuições do conjunto do laboratório foram apagadas por engano e recriadas, distribuídas pela mesma organização |
| Runtime | Imagem da branch, Compose | Smoke passou; `scripts/project-workspace-demo.sh` 41/41 (atribuição da MEMBER agora pela rota real, recusas de MEMBER e de MANAGER não atribuído, MANAGER atribuindo no próprio projeto, saída da empresa apagando as duas atribuições com autor auditado, volta como MANAGER sem nenhum projeto antigo); demais laboratórios 41/41, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 22 `PASS`, 0 `FAIL`; catálogo (257 fatos) e dados idênticos (48 changesets); verificação nova: nenhuma atribuição pertence a associação revogada. Limitação: o controle negativo dessa verificação não foi demonstrado, porque injetar uma linha falha antes pela diferença de dados |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.275 testes (1.259 unitários, 1.016 de integração), 0 falhas, 0 ignorados. A `main` em `d587439` tem 2.195: +80 (14 unitários; 66 de integração: 12 PostgreSQL, 15 de concorrência, 3 HTTP, 36 células do `ACC-05`), nenhum removido; 4 alterados (inventário, isolamento, administração de membros unitário e de integração, que passam o contrato novo) |
| Scanners e documentação | Trivy 0.77.0 na imagem; links; nomenclatura; `render-diagrams.sh --check` | Trivy: 0 HIGH/CRITICAL corrigíveis; links sem quebra; nenhum rótulo cronológico; diagramas completos (visão 48 nova) |

### Arquivamento de projetos (`PRJ-04`)

Executado em 2026-12-25 na branch `feat/project-archiving`, criada da `main` em `31d16b6`.

| Verificação | Comando | Resultado |
|---|---|---|
| Domínio e quota | `ProjectRulesTest` (+2), `ProjectSlotReleaseTest` (4) | Arquivar muda só o status; arquivado não é mudança; travar o contador falha fechado sem ele; devolver tira exatamente uma vaga e, do zero, é defeito, nunca sucesso silencioso |
| Caso de uso | `DefaultArchiveProjectUseCaseTest` (9), matriz real | Ordem `usage` → projeto → associação → `UPDATE` → devolução → auditoria para OWNER, ADMIN e MANAGER; MEMBER e VIEWER recusados sem transação; MANAGER não atribuído `404` sem devolver vaga; precondição depois da autorização; já arquivado sem escrita; versão movida antes da escrita não devolve vaga |
| PostgreSQL real | `ProjectArchivingIntegrationTest` (13), papel de runtime | Arquivam OWNER, ADMIN e MANAGER atribuído: `ARCHIVED`, `archived_at`, versão 0 → 1, contador − 1 = projetos ativos, um evento com o autor, continua legível; recusas sem efeito (MANAGER não atribuído, MEMBER e VIEWER atribuídos, outra organização, inexistente); revogada e suspensa; repetição com a tag atual sem efeito e com a antiga `412`; `428` e `412`; arquivado recusa alteração (`409`) e o banco recusa reativar até como superusuário; falha da auditoria e falha depois da devolução desfazem tudo; contador em zero não fica negativo; a instrução do adapter só arquiva projeto ativo da versão lida; revogação e rebaixamento depois da resolução pegos na transação; `usage` travado além de 5 s → transitório; fluxo FREE 5 → sexto recusado → arquivar → 4 → criar → 5, histórico `project.created project.archived` |
| Concorrência | `ProjectArchivingConcurrencyIntegrationTest` (9) | Uma conexão segura a linha disputada e o teste espera o PostgreSQL mostrar todos esperando (`pg_stat_activity`, sem `sleep`): 5 arquivamentos do mesmo projeto → 1 e 4 `412`, contador − 1, um evento; arquivar × alterar → um aplica, o outro `409` ou `412`; arquivar × sexta criação no limite FREE → arquivamento sempre aplica, contador 4 ou 5 = projetos ativos; cada cenário 3 vezes |
| HTTP | `ProjectArchivingHttpIntegrationTest` (3) | `204`, leitura `ARCHIVED` com `ETag` `"1"`, contador − 1, `PATCH` `409`, repetição `204` sem efeito e com a tag antiga `412`; `428`, `400`, `412`, CSRF ausente `403`, MEMBER `403`, MANAGER não atribuído `404`, outra organização `404`, inexistente `404`, nada alterado; MANAGER atribuído arquiva |
| Isolamento e privilégios | `BusinessTablesIsolationIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest`, `ProjectCreationIntegrationTest` | De A, o privilégio novo de `status` não alcança linha de B; inventário com `nexus_app projects.status UPDATE`; contagem de "Sexto" da criação restrita à própria organização (causa raiz de uma falha do gate: outro teste do banco compartilhado cria o próprio "Sexto") |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 17 rotas × 12 chamadores = 204 células, mais 4 cenários (208); linha `DELETE` publicada |
| Mutações | Onze defeitos, um de cada vez | 11 de 11 reprovadas: sem trava de `usage`; sem reconferência; sem precondição; sem o caso já arquivado; sem devolução; sem auditoria; devolução sem piso; `UPDATE` sem comparar versão; `UPDATE` sem exigir `ACTIVE`; domínio arquivando de novo; reconferência sem decisão de leitura |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, organizações de 10, 1.000 e 10.000 projetos (laboratório) | Trava do contador 0,06–0,08 ms; `UPDATE` do status 1,10 / 1,42 / 1,30 ms pela chave primária, sem crescer com a organização; devolução 0,08–0,16 ms ([arquivamento](architecture/PROJECT_ARCHIVING.md)) |
| Runtime | Imagem da branch, Compose | Smoke passou; `scripts/project-quota-demo.sh` 41/41 (novo: arquivar com `ETag` → `204`, contador 4, projeto `ARCHIVED` com data, legível, repetição `412` sem devolver de novo, sexta criação `201`, contador 5 = ativos, histórico, limite de novo `409`); demais laboratórios 28/28, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 21 `PASS`, 0 `FAIL`, recusas esperadas mantidas; catálogo (256 fatos) e dados idênticos (46 changesets); dados sintéticos com um projeto arquivado pela role de runtime; verificação nova: o banco restaurado recusa reativar o projeto arquivado, mesmo pelo administrador |
| Gate completo | `./gradlew clean check --no-build-cache` | 2.195 testes (1.245 unitários, 950 de integração). A `main` em `31d16b6` tem 2.143 (1.230 + 913): +52 (15 unitários; 37 de integração: 13 PostgreSQL, 9 de concorrência, 3 HTTP, 12 células do `ACC-05`), nenhum removido; 3 alterados (inventário, isolamento, contagem da criação) |
| Scanners e documentação | Gitleaks v8.30.1 no clone limpo; Trivy 0.77.0 na imagem; links; nomenclatura; `render-diagrams.sh --check` | Gitleaks: nada nos commits da branch; Trivy: 0 HIGH/CRITICAL corrigíveis; links sem quebra; nenhum rótulo cronológico; diagramas completos (visão 47 nova, claro e escuro) |

### Consulta e alteração de projetos (`PRJ-02`, `PRJ-03`)

Executado em 2026-12-25 na branch `feat/project-query-and-update`, criada da `main` em `60beaa7`.

| Verificação | Comando | Resultado |
|---|---|---|
| Domínio e borda | `ProjectRulesTest` (30, +10), `VersionPreconditionTest` (+2), `ProjectCursorCodecTest` (3), `UpdateProjectRequestTest` (8) | Revisão só de nome e descrição; edição sem mudança não é revisão; arquivado recusa; identificador só canônico v4; tag sem variante lida pela versão sozinha e tag com variante nunca casa; cursor ida e volta, recusado de outra organização, lista, edição ou ruído, e dentro de 128 caracteres; corpo do `PATCH` distingue ausente, `null` e texto, e recusa outro tipo JSON ou texto além de 600/8000 |
| Casos de uso | `DefaultListProjectsUseCaseTest` (9), `DefaultUpdateProjectUseCaseTest` (11), matriz real | Escopo de cada papel perguntado à matriz, uma consulta por página com `limite + 1`; oculto responde ausente; ordem trava projeto → trava membership → revisão → auditoria; MEMBER e VIEWER recusados antes da transação; precondição depois da autorização; edição sem mudança sem escrita nem evento; versão movida entre leitura e escrita → `412` |
| PostgreSQL real | `ProjectListingIntegrationTest` (10), `ProjectUpdateIntegrationTest` (14), papel de runtime | Cada papel vê o que a matriz permite; dez invisíveis antes de três visíveis não encurtam a página; páginas primeira, intermediária e última; empate no instante resolvido pelo identificador; pessoa em duas organizações; mudança de papel e de atribuição entre páginas; revogado e suspenso; oculto, alheio e desconhecido iguais; arquivado legível. Alteração por OWNER, ADMIN e MANAGER atribuído; recusas; cada campo sozinho; inválidos; sem mudança; `428`/`412`; trigger move a versão; papel perdido depois da resolução; arquivado `409`; auditoria que falha desfaz tudo; organização no limite altera; lock além de 5 s é transitório; o `UPDATE` compara a versão sozinho |
| Concorrência | `ProjectUpdateConcurrencyIntegrationTest` (3) | Dez alterações da mesma versão, todas esperando a linha do projeto (conferido em `pg_stat_activity`, sem `sleep`): 1 aplicada, 9 `412`, nenhum outro desfecho; versão 1, um evento, contador intacto; a organização B altera o seu projeto ao mesmo tempo sem interferência; repetido 3 vezes |
| HTTP | `ProjectQueryAndUpdateHttpIntegrationTest` (7) | Lista por papel com cursor; cursores inválidos, de outra lista, editados e de outra organização `400 project.invalid_cursor`; limites 0 e 101; leitura com `ETag` `"0"`; oculto, alheio, desconhecido e malformado `404`; `428`, `412`, `400` de precondição; `200` com `ETag` `"1"`; recusas por papel, nome `null`, tipo errado e sem CSRF; campos não editáveis ignorados; recuperação de um `412` relendo |
| Isolamento e privilégios | `BusinessTablesIsolationIntegrationTest`, `EffectivePrivilegeInventoryIntegrationTest` | De A, o `UPDATE` de nome não alcança B, atribuições de B invisíveis, status/criador/organização/versão/datas recusam `UPDATE` (`42501`); lista escrita de privilégios atualizada |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | 16 rotas × 12 chamadores = 192 células, mais 4 cenários (196); matriz publicada com as três linhas novas |
| Mutações | Quatorze defeitos, um de cada vez | 14 de 14 reprovadas: escopo da organização para quem só lê atribuídos; predicado de escopo removido; keyset com `<=`; leitura sem matriz; alteração sem reconferência; sem decisão de leitura antes da de alteração; sem precondição; `UPDATE` sem comparar versão (pega só pelo teste direto da porta, escrito para isso); sem auditoria; edição sem mudança gravada; sem `FOR UPDATE`; cursor sem conferir a organização; revisão ignorando a descrição; identificador não canônico aceito |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, organizações de 10, 1.000 e 10.000 projetos (laboratório) | Sem índice, a 1ª página de 10.000 era varredura da tabela inteira e ordenação (6,1 ms, 11.034 linhas); com `projects_listing`, 51 linhas e 0,12 ms. Leitura 0,15 ms, trava 0,18 ms, `UPDATE` com trigger 0,99 ms. Escopo "atribuídos" a 10.000 ainda usa hash (1,7 ms): observação registrada, sem índice especulativo ([consulta e alteração](architecture/PROJECT_ACCESS.md), seção 9) |
| Runtime | Imagem da branch, Compose | Smoke passou; `scripts/project-workspace-demo.sh` 28/28 (convites aceitos como MANAGER e MEMBER, listas por papel, alteração com `ETag`, duas alterações simultâneas → `200` e `412`, recuperação de conflito, segunda empresa isolada, contador e auditoria conferidos; atribuição da MEMBER por fixture, marcada); laboratórios existentes 30/30, 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 20 `PASS`, 0 `FAIL`, 14 recusas esperadas; catálogo (254 fatos) e dados idênticos; verificação nova: uma alteração de projeto no banco restaurado move a versão em um e o status continua fora do alcance da aplicação; Liquibase `Run: 0` |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 2.143 testes (1.230 unitários, 913 de integração), 0 falhas, 0 ignorados. A `main` em `60beaa7` tem 2.030 (1.187 + 843): +113 (43 unitários; 70 de integração: 10 de lista, 14 de alteração, 3 de concorrência, 7 HTTP, 36 células do `ACC-05`), nenhum removido |
| Scanners e documentação | Trivy 0.77.0 na imagem da branch; links; nomenclatura; `render-diagrams.sh --check`; `git diff --check` | Trivy: 0 HIGH/CRITICAL corrigíveis; 1.523 links, 0 quebrados; nenhum rótulo cronológico; diagramas completos (visão 46 nova, claro e escuro); sem erro de espaço |

### Criação de projetos com quota transacional (`PRJ-01`, `ENT-02`, `ENT-03`)

Executado em 2026-12-24 na branch `feat/project-creation-and-quota-enforcement`, criada da `main` em
`f3db8c2`.

| Verificação | Comando | Resultado |
|---|---|---|
| Domínio | `ProjectRulesTest` (20), `ProjectQuotaRulesTest` (8) | Nome e descrição (NFC, limites, controle, direção de texto, quebra de linha), identificador v4, status inicial; plano vigente com PRO em vigor, vencido, futuro, suspenso e sobreposto; recusa exatamente no limite |
| Casos de uso | `DefaultCreateProjectUseCaseTest` (10), `DefaultReserveProjectSlotUseCaseTest` (5) | Matriz real; MEMBER, VIEWER e entrada inválida recusados antes da transação; ordem reserva → papel → projeto → atribuição → auditoria; contador só avança depois do lock |
| PostgreSQL real | `ProjectCreationIntegrationTest` (16), papel de runtime | Papéis; FREE 0/4/5 → recusa; PRO 49/50 → recusa; PRO vencido ou suspenso com 12 ativos recusa sem tocar nada; falha depois do insert, do contador, da auditoria (com nova tentativa bem-sucedida) e logo após a reserva desfaz tudo; revogada e rebaixada durante a requisição; organização suspensa; provisionamento sem contador ou sem FREE falha fechado; reserva e lock fora de transação recusados; espera além de 5 s → `CannotAcquireLockException`; rebaixamento concorrente espera o commit da criação (`pg_stat_activity`) |
| Concorrência (`ENT-03`) | `ProjectQuotaConcurrencyIntegrationTest` (5) | 20 criações para 5 vagas, todas esperando a mesma linha antes da liberação: `{criadas: 5, recusadas por quota: 15}`, contador, projetos, atribuições e auditoria = 5, repetido 3 vezes; 1 vaga e 10 criações → 1; duas organizações disputando ao mesmo tempo → 5 e 5 |
| HTTP | `ProjectCreationHttpIntegrationTest` (7) | `201` com `Location`, `ETag` `"0"` e linha no banco; matriz; CSRF ausente, forjado e anônimo; organização alheia, inexistente, suspensa e associação revogada; validação; campos do servidor ignorados; `409 entitlements.quota_exceeded` com `correlationId` e sem nome de plano; token de integração recusado nas duas APIs |
| Isolamento | `BusinessTablesIsolationIntegrationTest` (+1), `EffectivePrivilegeInventoryIntegrationTest` | Projetos e atribuições de B invisíveis e inalcançáveis a partir de A; FKs compostas recusam mistura (`23503`); privilégios efetivos novos conferidos contra a lista escrita |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest`, `AuthorizationEvidenceDocumentTest` | A rota de criação entrou no oráculo do `ACC-05`: 13 rotas × 12 chamadores = 156 células, mais 4 cenários (160 testes), e a matriz publicada reproduz a linha nova |
| Mutações | Dez defeitos, um de cada vez, `--no-build-cache` | 10 de 10 reprovadas: `>=` → `>` na quota; sem `FOR UPDATE`; sem reconferência do papel; período suspenso tratado como vigente; contador sem incremento; sem matriz antes da transação; sem `FOR SHARE`; sem atribuição do criador; período mais antigo vencendo; espera de lock sem tradução. O `FOR SHARE` sobreviveu na primeira rodada: o teste pausava depois do insert, quando a FK do projeto já trava a membership; o teste passou a pausar entre a reconferência e o insert, a única janela que só o `FOR SHARE` cobre |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app` no contexto do tenant, 132 organizações | Lock do contador: `usage_pkey`, 3 buffers, 0,09 ms; períodos com limite: `subscriptions_pkey` + `plans_pkey`, 4 buffers, 0,13 ms; papel `FOR SHARE`: índice de identidade, 4 buffers, 0,05 ms; incremento: 11 buffers, 0,13 ms; insert do projeto com as duas FKs: 0,95 ms. Nenhuma instrução lê linha de outra organização; nenhum índice novo necessário |
| Runtime | Imagem da branch, Compose | Smoke passou; Liquibase aplicou os três changesets novos sobre o volume existente; `scripts/project-quota-demo.sh` 31/31 (Empresa A: 5 criados, sexto `409`, banco 5/5/5/5; Empresa B: quota própria, `404` cruzado, 8 paralelas para 4 vagas → 4 `201` e 4 `409`); laboratórios existentes 24/24, 27/27, 24/24, 71/71, 13/13 |
| Recuperação (`VAL-03`) | `scripts/operations/recovery-lab.sh` com a imagem da branch | 19 `PASS`, 0 `FAIL`: catálogo (251 fatos) e dados (14 tabelas) idênticos; duas verificações novas: cada organização vê só os seus projetos e todo contador é igual aos projetos ativos; 9 recusas de restore e 4 restaurações adulteradas reprovadas; aplicação com Liquibase `Run: 0` |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 2.030 testes (1.187 unitários, 843 de integração), 0 falhas, 0 ignorados. A `main` em `f3db8c2` tem 1.946 (1.144 unitários, 802 de integração): +84 (43 unitários: 20 + 8 + 10 + 5; 41 de integração: 16 de PostgreSQL, 5 de concorrência, 7 HTTP, 1 de isolamento, 12 células novas do `ACC-05`, que passou de 148 para 160), nenhum removido |
| Scanners e documentação | Trivy 0.77.0 na imagem da branch; links; nomenclatura; `render-diagrams.sh --check`; `git diff --check` | Trivy: 0 HIGH/CRITICAL corrigíveis; 1.503 links, 0 quebrados; nenhum rótulo cronológico; diagramas completos e atualizados (visão 45 nova, claro e escuro); sem erro de espaço |

### Paginação por cursor compartilhada (`API-02`)

Executado em 2026-12-24 na branch `feat/cursor-pagination`, criada da `main` em `2237b8f`.

| Verificação | Comando | Resultado |
|---|---|---|
| HTTP | `CursorPaginationHttpIntegrationTest` (16) | Primeira, segunda e última página; lista vazia, um item, exatamente o limite, padrão e máximo; limites 0, -1 e 101; empate de ordenação resolvido pelo identificador; cursores inválidos, incompletos, grandes e de formato anterior com o código da lista e sem eco; cursor de outra lista ou filtro recusado; cursor de outra organização só posiciona a da rota; membro removido entre páginas recebe `404`; inserção e remoção entre páginas sem repetição; formato da resposta preservado |
| Unitários | `OpaqueCursorTest` (5), `KeysetSliceTest` (9), `MemberCursorTest` (4) e os existentes | Verdes; unitários totais 1.124 |
| Suítes existentes de listas | Membros, convites, administração e isolamento | Verdes, sem mudança de asserção além do tipo de requisição de página |
| Mutações | Quatro defeitos, um de cada vez | 4 de 4 reprovadas (cursor sem vínculo ao tipo, posição a partir da linha extra, próxima página nunca sinalizada, filtro fora do tipo) |
| Desempenho | `EXPLAIN (ANALYZE, BUFFERS)` como `nexus_app`, 100, 1.000 e 10.000 linhas por organização | No máximo 0,30 ms; índices existentes a partir da posição em 10 mil linhas; nenhum índice novo ([paginação](api/PAGINATION.md) seção 5) |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.919 testes (1.124 unitários, 795 de integração), 0 falhas, 0 ignorados. A `main` em `2237b8f` tem 1.882: +37 (21 unitários, 16 de integração) |
| Runtime e scanners | Imagem da branch | Smoke passou; laboratórios 71/71, 24/24, 23/23, 24/24, 13/13; Trivy da imagem: 0 HIGH/CRITICAL. Sem migration |
| Revisão (2026-12-24, branch `docs/cursor-pagination-review`) | Busca de referências e leitura das consultas | Nenhuma referência aos tipos removidos; membros e colaboradores: uma instrução por página e uma para os nomes em lote; convites: uma instrução; nenhum `COUNT` nos adaptadores das listas |
| Compatibilidade de convites | `InvitationCursorCodecTest` | Teste novo: um cursor montado como o codec anterior montava continua a lista, e o codec atual emite o mesmo texto. Gate completo da branch: 1.920 testes (1.125 unitários, 795 de integração), 0 falhas, 0 ignorados; depois de trazer a `main` em `3dc5817` (com o `API-04`): 1.946 testes (1.144 unitários, 802 de integração), 0 falhas, 0 ignorados |
| Desempenho, refeito | `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` como `nexus_app`, três organizações com 100, 1.000 e 10.000 linhas cada, colunas reais, páginas primeira, intermediária e profunda, mediana de três execuções | Em 1.000 e 10.000 linhas, índices existentes e no máximo 67 linhas examinadas, execução entre 0,10 e 0,22 ms em qualquer profundidade; em 100 linhas, varredura de 458 linhas da tabela inteira, abaixo de 0,24 ms; nomes em lote, uma instrução de cerca de 2 ms. Tabela completa e correção da medição anterior em [paginação](api/PAGINATION.md), seção 5 |

### Precondições HTTP e concorrência otimista (`API-04`)

Executado em 2026-12-24 na branch `feat/http-conditional-requests` (PR #62), criada da `main` em `2237b8f` e atualizada com a `main` em `1fdc7a3`. Primeira versão publicada com CI verde em `92b84e2`; revisada no mesmo dia contra o texto das RFCs, com três correções ([precondições](api/CONDITIONAL_REQUESTS.md), seção 7).

| Verificação | Comando | Resultado |
|---|---|---|
| Interpretação do cabeçalho | `VersionPreconditionTest` | Ausente e `*` como condições próprias; lista e linhas repetidas viram o conjunto de versões aceitas; valor vazio ou só vírgulas é lista vazia; tags fracas, de outro papel, sem papel ou que não são versão não contribuem; vírgula dentro de aspas não divide a tag; sintaxe inválida, `*` em lista e mais de 16 elementos são inválidos |
| Avaliação | `VersionConditionTest` | Lista passa se contém a versão atual; sem ela, o `412` do recurso; ausente e `*` → `428` com orientação própria; inválido → `400`; o conjunto não muda depois de criado |
| Caso de uso | `OrganizationWorkspaceUseCaseTest` | Permissão recusada vence precondição ausente (`403`, sem tocar no banco); ausente, `*` e inválido avaliados depois do lock da associação, sem gravar nem auditar; lista com a versão atual grava a partir da versão lida |
| HTTP | `OrganizationWorkspaceHttpIntegrationTest` | Todas as formas pela rota real; lista e duas linhas com a tag atual passam; ADMIN e VIEWER recebem `403` com qualquer `If-Match`, não membro `404`; a tag muda quando o papel muda, sem mudança de versão; o `428` é Problem Details com `correlationId`, orientação e `Cache-Control: no-store`; cabeçalho de 20 KB recusado com `400` antes da aplicação; nada muda no banco em nenhuma recusa |
| Concorrência | `OrganizationWorkspaceIntegrationTest` | Dez alterações da mesma versão, cada uma em sua conexão: uma confirmada, nove `412`, versão 1, um evento; a seguinte com a versão nova passa. Falha de auditoria preserva nome e versão. Papel perdido entre resolução e escrita: `409`/`404` antes da precondição |
| Matriz de autorização | `AuthorizationBoundaryHttpIntegrationTest` (148) | Cada papel envia a tag da própria representação; resultados inalterados |
| Mutações | Seis defeitos, um de cada vez | 6 de 6 reprovadas: lista aceita qualquer versão; tag fraca corresponde; papel da tag ignorado; precondição avaliada antes da permissão; limite de elementos removido; `UPDATE` sem a condição de versão |
| Runtime | Imagem da branch, Keycloak real, `organization-workspace-demo.sh` | Smoke passou; `organization-workspace-demo.sh` 27/27, com a tag com papel, lista com e sem a tag atual, `403` antes da precondição e uma disputa de oito `PATCH` simultâneos com a mesma tag: um `200` e sete `412`, e o PostgreSQL mostra versão 2 e só as duas renomeações confirmadas na auditoria; demais laboratórios 71/71, 24/24, 24/24, 13/13; Trivy da imagem: 0 HIGH/CRITICAL |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.945 testes (1.143 unitários, 802 de integração), 0 falhas, 0 ignorados. Em relação à primeira versão do PR (1.932): +13 (`VersionConditionTest` +6, `OrganizationWorkspaceUseCaseTest` +3, `OrganizationWorkspaceHttpIntegrationTest` +5, `VersionPreconditionTest` reescrito de 20 para 19). A `main` em `1fdc7a3` tem 1.919 |

### Revogação de convites na perda de autoridade (`GOV-33`, alternativa A)

Executado em 2026-12-23 na branch `feat/revoke-invitations-on-authority-loss`, criada da `main` em `21621ca`.

| Verificação | Comando | Resultado |
|---|---|---|
| Regras aprovadas | `IssuedInvitationRevocationIntegrationTest` (11), pool de uma conexão | Removido, rebaixado a MEMBER, promovido a OWNER, OWNER rebaixado a ADMIN, recuperação sem reativação e convite novo, histórico de aceitos e revogados, vencido intocado, outros emissores e outra organização intocados, falha de auditoria com rollback e nova tentativa, último OWNER, 200 convites revogados e auditados uma vez cada |
| Concorrência | `IssuedInvitationRevocationConcurrencyIntegrationTest` (4), cinco execuções seguidas | Emissão × rebaixamento, revogação manual × automática, dois OWNERs no mesmo ADMIN, organizações diferentes: todas as ordens válidas, conferidas no banco |
| Aceite × perda de autoridade | `InvitationAcceptanceConcurrencyIntegrationTest` (8), cinco execuções seguidas | Mudança pelos casos de uso: convite `REVOKED`, aceite `not_pending`; mudança por SQL direto: a verificação de autoridade do aceite recusa |
| Unitários | `IssuedInvitationRevocationTest` (8), `DefaultRecordAuditEventsUseCaseTest` (3) | Matriz real decide o que segue concedível; lote de auditoria valida cada evento |
| HTTP | `MemberHttpIntegrationTest.demotingAnAdminRevokesTheInvitationTheyCanNoLongerGrant` | Listagem mostra `REVOKED`; mudança e revogação com o mesmo `correlation_id`, ator OWNER |
| Mutações | Nove defeitos, um de cada vez | 9 de 9 reprovadas (sem revogação na mudança ou na remoção, revogação excessiva, vencidos, outros emissores, histórico, auditoria ausente, atalhos de promoção) |
| Desempenho | `EXPLAIN ANALYZE` como `nexus_app`, dados sintéticos commitados, medição desfeita | 10, 1.000 e 10.000 pendentes: até 281 ms para revogar 9.000; nenhum índice novo (ver [convites](architecture/INVITATIONS.md) seção 12) |
| Laboratório com Keycloak real | `scripts/invitation-demo.sh` | 71/71 (parte 3: rebaixamento, revogação, recuperação sem reativação, convite novo, A intocada) |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.882 testes (1.103 unitários, 779 de integração), 0 falhas, 0 ignorados. A `main` em `21621ca` tem 1.853: +29 (11 unitários, 18 de integração) |
| Demais laboratórios, smoke e scanners | Imagem com o `GOV-33` | Smoke passou; 24/24, 24/24, 23/23, 13/13; Trivy na imagem e no repositório: 0 HIGH/CRITICAL. Sem migration, o catálogo de recuperação não muda |

### Suíte de autorização e isolamento (`ACC-05`)

Executado em 2026-12-23 na branch `test/authorization-and-tenant-boundaries`, criada da `main` em `40889e3`.

| Verificação | Comando | Resultado |
|---|---|---|
| Matriz e cenários | `./gradlew :backend:integrationTest --tests '*AuthorizationBoundaryHttpIntegrationTest'` | 148 testes (144 células rota × chamador, 4 cenários), 0 falhas; toda recusa confere o estado persistido do alvo |
| Documento igual ao oráculo | `AuthorizationEvidenceDocumentTest` | Verde; uma célula alterada no documento reprova o teste |
| Mutações na produção | Uma de cada vez, desfeitas em seguida | MEMBER lista membros: reprovada pela célula `MEMBER_LIST × MEMBER`; ADMIN concede OWNER: reprovada pelo cenário de escalada; resolvedor ignora a suspensão: reprovada pelas nove células da organização suspensa |
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.853 testes (1.092 unitários, 761 de integração), 0 falhas, 0 ignorados. A `main` em `40889e3` tem 1.704: +149 (148 de integração, 1 unitário) |
| Runtime | — | Não reexecutado: a entrega não muda código de produção, configuração nem imagem; só testes, a declaração de entrada do build e documentação |

### Aceite de convite (`ACC-04`, ADR-017)

Executado em 2026-12-23 na branch `feat/organization-invitation-acceptance`, criada da `main` em `8bc9578`.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache`, sobre a branch já atualizada com a `main` em `879b3c8` | `BUILD SUCCESSFUL`: 1.704 testes (1.091 unitários, 613 de integração), 0 falhas, 0 ignorados. A `main` em `879b3c8` tem 1.668 (1.084 + 584): +36 (+7 unitários, +29 de integração) |
| Concorrência | `InvitationAcceptanceConcurrencyIntegrationTest` (8), pool de 24 conexões só nessa classe, partida por barreira | 20 aceites simultâneos: 1 sucesso, 19 `invitation.not_pending`; 1 membership, 1 consumo, 1 auditoria. Aceite × revogação, × reemissão, × suspensão, × rebaixamento e × remoção de quem convidou (casos de uso reais do `ACC-02`) terminam numa ordem válida, conferida nas linhas gravadas; a variante determinística observa a espera em `pg_stat_activity` e prova a recusa depois do commit da mudança. Dez organizações em paralelo, todas aceitas. Cinco execuções seguidas com `--rerun`, todas verdes |
| Autoridade de quem convidou (regra aprovada) | `InvitationAcceptanceIntegrationTest` (16) | Removido, sem permissão e OWNER rebaixado: `409`, nada gravado; mudou de papel mas ainda concede: aceito; convite consumido não restaura acesso depois da remoção. Autoridade perdida e recuperada: o convite volta a valer (sonda não versionada) → `GOV-33` |
| Defeito encontrado na revisão do PR | `git diff --numstat origin/main...HEAD` | O commit de documentação esvaziou `docs/architecture/INVITATIONS.md` (−242 linhas) por um script de edição que truncava o arquivo antes de lê-lo; nenhum gate percebeu (o arquivo existia, os links resolviam). Restaurado a partir da `main` e reaplicada só a seção 11; nenhum outro arquivo afetado |
| Mutações | Dez defeitos, um de cada vez, e um a mais na revisão | 9 reprovadas; a sobrevivente (convite lido sem `FOR UPDATE`) é equivalente hoje: criação, revogação e aceite já se serializam pelas linhas de OWNER. Na revisão: tirar o `FOR UPDATE` das memberships é reprovado só pelo teste determinístico novo (`anAcceptanceWaitsForTheInvitersChangeAndThenRefuses`) |
| Teste intermitente achado | Cinco execuções seguidas com `--rerun` | Um caso de "token malformado" (`replace('-', '+')`) devolvia o próprio token quando ele não tinha `-`; trocado por um caractere fora do alfabeto. Cinco execuções verdes depois |
| Planos | `RuntimeQueryPlansIntegrationTest`, como `nexus_lookup` | Lookup pelo hash: 1 linha por `invitations_token_hash_key`, 0,071 ms |
| Banco existente | Imagem da branch sobre o banco do Compose | De 33 para 36 changesets |
| Laboratório com Keycloak real | `scripts/invitation-demo.sh` (convites e colaboração entre duas empresas) | 57/57 |
| Smoke, laboratórios e recuperação | Imagem gerada depois da correção do ReDoS: `scripts/smoke-test.sh`, `scripts/invitation-demo.sh` e os demais laboratórios, `recovery-lab.sh` | Smoke passou; 57/57, 24/24, 24/24, 23/23, 13/13; catálogo idêntico ao backup (218 fatos). Trivy na imagem e no repositório: 0 HIGH/CRITICAL |

### Vínculo de service principal (`IAM-05`, ADR-016)

Executado em 2026-12-23 na branch `feat/tenant-service-principals`, criada da `main` em `859cbbb`.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.657 testes (1.074 unitários, 583 de integração), 0 falhas, 0 ignorados. Antes (`main` em `859cbbb`): 1.638; +19 |
| Mutações | Sete defeitos injetados um de cada vez, arquivo restaurado e conferido byte a byte | 7 reprovadas. A do tenant lido da claim sobreviveu na primeira rodada: faltava o caso "vinculado a A, rota B, claim A"; o teste ganhou o caso e a mutação foi reprovada |
| Catálogos | `TenantIsolationCatalog`, `RestrictedLookupCatalog`, inventário efetivo | Tabela e função aceitas sem mudar verificador; 6 privilégios novos, nenhum da runtime na tabela |
| Atualização de banco existente | Imagem da branch sobre o banco do Compose | De 30 para 33 changesets |
| Laboratório com Keycloak real | `scripts/service-principal-link-demo.sh` | 13/13, também na segunda execução |
| Smoke e laboratórios | `scripts/smoke-test.sh` e os quatro laboratórios | Smoke passou; 24/24, 24/24, 23/23, 25/25 |
| Recuperação | `scripts/operations/recovery-lab.sh` | Catálogo idêntico (216 fatos), verificação aprovada, destino sem roles recusado |

### Convites (`ACC-03`)

Executado em 2026-12-23 na branch `feat/organization-invitations`, criada da `main` em `dcf1b67`.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.638 testes (1.069 unitários, 569 de integração), 0 falhas, 0 ignorados. Antes (`main` em `dcf1b67`): 1.545; +93 |
| Mutações | Dez defeitos injetados um de cada vez, testes alvo, arquivo restaurado e conferido byte a byte | 9 reprovadas; a sobrevivente (predicado `tenant_id` removido do `SELECT ... FOR UPDATE`) é equivalente: a policy RLS forçada continua escondendo o convite de outra organização |
| Planos | `RuntimeQueryPlansIntegrationTest`, como `nexus_app`, 4.492 convites | Listagem 51/51 por `invitations_listing`, também depois do cursor; liberação do endereço 1 linha por `invitations_one_pending_per_email` |
| Inventário de privilégios | `EffectivePrivilegeInventoryIntegrationTest` | 18 privilégios novos da runtime, exatamente os concedidos; `token_hash` só com `INSERT` |

### Nome de exibição (`GOV-27`, ADR-015)

Executado em 2026-12-23 na branch `feat/identity-display-name`, criada da `main` em `f01219d` e rebaseada sobre `c3db94a` (PR 52) antes de publicar.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.545 testes (1.016 unitários, 529 de integração), 0 falhas, 0 ignorados. Antes (`main` em `c3db94a`): 1.515; +30. O inventário de privilégios efetivos do PR 52 passou a cobrir a role e o schema novos |
| Mutações | Leitura sem filtro de organização; escrita sem o sujeito; ausência do nome não gravada | 3 de 3 reprovadas; arquivos restaurados byte a byte |
| Atualização de um banco existente | Imagem desta branch sobre o banco do Compose na versão da `main` | Sem o passo do runbook: precondição interrompe, nada aplicado (22 changesets). Com o passo: `Run: 5`, 27 changesets |
| Keycloak real | Login de `ana.synthetic` e `bruno.synthetic` pelo escopo novo | Nomes `Ana Synthetic` e `Bruno Synthetic` gravados; visão de colaboração mostra o nome (laboratório de membros 24/24) |
| Smoke e laboratórios | `scripts/smoke-test.sh` e os três laboratórios | 34/34, 24/24, 24/24 (duas verificações novas), 23/23 |
| Recuperação | `scripts/operations/recovery-lab.sh` | Primeira execução reprovou: o backup cria o schema `identity_profile`, que o destino provisionado já tem; o script de restauração passou a conhecer o schema e a role. Depois: catálogo idêntico (168 fatos), verificação aprovada, destino sem a role nova recusado |

### Segurança da sessão do navegador (`IAM-06`)

Executado em 2026-12-23 na branch `feat/session-security-controls`, criada da `main` em `8a4881f`.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.497 testes (999 unitários, 498 de integração), 0 falhas, 0 ignorados. Antes: 1.485 (+12: 7 unitários e 5 de integração) |
| Mutações | Sem limite absoluto; sem renovar a inatividade; sem invalidar a sessão vencida | 3 de 3 reprovadas (unitários e integração); arquivos restaurados byte a byte |
| Smoke e laboratórios | Imagem de laboratório desta branch, `scripts/smoke-test.sh` e os três laboratórios | 34/34, 24/24, 22/22, 23/23 |
| Limites com Keycloak real | Override temporário (20 s, 40 s) | Inatividade: `401 auth.session_expired` aos 45 s depois de renovar aos 12 s; absoluto: `401` aos 41 s com requisições a cada 12 s ([sessão do navegador](security/BROWSER_SESSION.md), seção 4) |
| Documentação | nomenclatura, links, diagramas (visão 41 nos dois temas), `git diff --check` | OK |

### Aceite do `ORG-03` (revisão final)

Conferido em 2026-12-23 sobre a `main` em `ba64eb1` (merge do PR 50; árvore idêntica ao head
`f4e52c6`; CI 51287537646 com os seis jobs verdes, inclusive Gitleaks e smoke da imagem; CodeQL
51287537563 verde; nenhum comentário ou revisão no PR). Proteção efetiva da `main`: nenhuma regra
ativa (ruleset `main-protection` desativado, `EXT-06`).

| Critério aceito | Evidência no código |
|---|---|
| Pessoa sem organizações: lista vazia | `aPersonWithoutOrganizationsGetsAnEmptyListAndNobodySeesAnotherPersonsList`; HTTP `aNewcomerGetsAnEmptyList` |
| Várias organizações, papel em cada uma | `theListShowsEachActiveMembershipWithItsRoleAndTheSuspendedOneWithItsStatus`; HTTP `theListCarriesEachOrganizationWithTheRoleAndNothingAboutOtherPeople` |
| Suspensa listada com status, não abre | Mesmo teste; HTTP `aSuspendedOrganizationIsListedWithItsStatusAndCannotBeOpened` (`403 tenant.suspended`) |
| Membership revogada ausente | Empresa D ausente da lista; mutação O5 reprovada |
| A → B → A e duas abas | `oneSessionMovesBetweenOrganizationsByRouteOnly`; `twoTabsOfTheSameSessionReadDifferentOrganizationsAtTheSameTime` (30 rodadas) |
| Sem N+1 | Uma chamada à função por listagem; plano medido (`OrganizationsOfPrincipalQueryPlanIntegrationTest`) |
| Acesso cruzado | `unknownForeignOrManipulatedOrganizationsAreNotFound` (inclui `X-Tenant-ID`); `eachOrganizationIsReadWithItsOwnRoleAndNothingElseIsReachable` |
| Concorrência no nome | `twoRenamesFromTheSameVersionStoreExactlyOne`; `twoOwnersRenamingAtOnceGetOneSuccessAndOneFailedPrecondition` |
| `ETag` desatualizado, `If-Match` ausente, CSRF | `anOlderVersionIsRefusedAndWritesNothing`, `aStaleVersionIsReportedEvenForTheCurrentName`; HTTP `refusalsAndInvalidRequestsChangeNothing` e `withoutASessionTheTokenOrWithAnIntegrationTokenNothingChanges` |
| Ator rebaixado ou revogado antes da alteração | `anOwnerWhoLostTheRoleAfterResolutionCannotRename` (`409` e `404`) |
| Auditoria com rollback | `aFailingAuditRollsTheRenameBack` |
| Privilégios mínimos | `TenantRootRowLevelSecurityIntegrationTest`, `BusinessTablesIsolationIntegrationTest`, catálogos; verificação pós-restauração |

Decisões aprovadas pelo responsável: listagem da identidade autenticada, organização pela rota,
sem estado global de seleção, abas independentes, lookup restrito de organizações,
`ORGANIZATION_READ` para os cinco papéis, nome só pelo OWNER, slug imutável, concorrência otimista
com `ETag`/`If-Match`, auditoria transacional. O `400` para `If-Match` ausente **não** foi aprovado
como contrato definitivo: está registrado no `API-04` como temporário. Limites conhecidos da
listagem sem paginação estão no `API-02`.

### Espaço de trabalho das organizações (`ORG-03`)

Executado em 2026-12-23 na branch `feat/organization-workspace-management`, criada da `main` em
`48ee888`. Docker 29 local; PostgreSQL 17.12 e Keycloak 26.8.3 nas versões fixadas.

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | Todos os testes verdes: 1.485 (992 unitários, 63 deles de arquitetura; 493 de integração), 0 falhas, 0 ignorados. Antes: 1.411 (946 + 465), +74. A primeira execução reprovou no Spotless (comentário reescrito); corrigido e reexecutado, ver a última linha |
| Mutações controladas | 11 mutações no código de produção, cada uma com a suíte que deveria pegá-la | 10 reprovadas. Duas sobreviveram na primeira rodada (sem a comparação prévia de versão; leitura sem a matriz) e ganharam testes que as reprovam. Sobrevivia a `UPDATE` sem `status = 'ACTIVE'`, registrada como equivalente; **revisão de 2026-12-23:** não era (suspensão por runbook entre a leitura e o `UPDATE`), e `anOrganizationSuspendedDuringTheRenameIsNotRenamed` a reprova: 11 de 11 |
| Planos | `OrganizationsOfPrincipalQueryPlanIntegrationTest` | Índices `identities_issuer_subject_key`, `memberships_identity_id_idx`, `tenants_pkey`; 0,27 ms (3 organizações) e 0,32 ms (50), com 1.000 organizações e 10.000 pessoas sintéticas |
| Migração sobre a versão da `main` | Imagem de laboratório desta branch sobre o banco que rodava a da `main` | Liquibase `Run: 3` (os três changesets novos, 22 no total); reinício seguinte `Run: 0` |
| Smoke | `scripts/smoke-test.sh` | 34/34 |
| Laboratórios | `scripts/onboarding-demo.sh`, `scripts/member-administration-demo.sh`, `scripts/organization-workspace-demo.sh` | 24/24, 22/22 e 23/23 (lista por pessoa, leitura pela rota, `X-Tenant-ID` ignorado, `ETag` `"0"` → `"1"`, `If-Match` ausente `400`, `*` `412`, versão vencida `412`, MEMBER `403`, sem CSRF `403`; banco com nome, versão, slug intacto e um evento de auditoria) |
| Recuperação | `scripts/operations/recovery-lab.sh` com a imagem desta branch | Primeira execução reprovou, corretamente, a verificação "a runtime não altera organizações"; substituída por duas mais estreitas (sem `UPDATE` de `id`, `slug`, `status`, `created_at`; a alteração do nome só alcança a organização da transação). Segunda execução: catálogo idêntico (161 fatos), dados idênticos, 15 verificações `PASS`, recusas esperadas mantidas |
| Segredos | Gitleaks do CI sobre um clone do GitHub mais esta branch, `--all` | 0 achados. Um clone feito a partir do repositório local trouxe a branch local antiga `feat/transactional-audit` (já removida do GitHub) e o achado conhecido do `INC-01`; não afeta o GitHub |
| Vulnerabilidades | Trivy 0.77.0: `filesystem` com os argumentos do CI; imagem desta branch | 0 achados HIGH/CRITICAL nos dois |
| Documentação | `scripts/check-naming.sh`, verificador de links, `scripts/render-diagrams.sh --check`, `git diff --check` | Sem rótulo cronológico; 0 links quebrados; diagramas completos e atualizados (visão 37 nos temas claro e escuro); sem espaço em branco indevido |
| Imagem oficial | `docker compose build` | Não reexecutada nesta máquina (falha conhecida de resolução de dependências dentro do container de build; pendente desde o `ACC-02`). A imagem do CI é a evidência |
| Gate final, no estado entregue | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 992 unitários e 493 de integração, 0 falhas, 0 ignorados; Spotless, ArchUnit e SBOM verdes |

### Garantia de isolamento, `EXT-06` e `EXT-07` (consolidação de 2026-12-23)

Branch `test/tenant-isolation-assurance`, criada da `main` em `8a4881f`. Docker local, PostgreSQL
17.12 (Testcontainers).

| Verificação | Comando | Resultado |
|---|---|---|
| Gate completo | `./gradlew clean check --no-build-cache` | `BUILD SUCCESSFUL`: 1.503 testes (992 unitários, 511 de integração), 0 falhas, 0 ignorados. Antes: 1.485 (+18, todos de integração: 8 do cenário, 3 do inventário, 6 de planos, 1 do `ORG-03`) |
| Mutação O9 do `ORG-03` | `UPDATE` de renomear sem `status = 'ACTIVE'` | Reprovada por `anOrganizationSuspendedDuringTheRenameIsNotRenamed` (antes sobrevivia): 11 de 11 |
| Mutações das provas novas | `GRANT SELECT (idempotency_key)` extra; MEMBER com `MEMBER_LIST` | Reprovadas (inventário: 2 de 3 testes; cenário: 1 de 8); arquivos restaurados |
| Planos | `RuntimeQueryPlansIntegrationTest` | Seis consultas medidas como `nexus_app` com contexto; nenhuma examina linha de outra organização ([garantia de isolamento](architecture/ISOLATION_ASSURANCE.md), seção 3) |
| `EXT-06` | `PUT /rulesets/30183177` com a configuração autorizada | Recusado pelo proxy (`403`); estado e passo a passo registrados |
| `EXT-07` | Releitura das cadeias e das rotas; `GET .../code-scanning/alerts` | Nenhuma vulnerabilidade; API `403` |
| Documentação | nomenclatura, links, diagramas, `git diff --check` | Sem rótulo cronológico; 0 links quebrados; diagramas atualizados; sem espaço indevido |
| Não reexecutados | Smoke, laboratórios, recuperação, Trivy de imagem | Sem mudança em código de produção, migrations ou imagem; o CI do PR executa smoke e Trivy |

## Referências

- [`CLAUDE.md`](../CLAUDE.md) · [`.junie/`](../.junie/) · [`SECURITY.md`](../SECURITY.md) · [`versions.lock`](../versions.lock)
- [`BLUEPRINT_TRACEABILITY.md`](BLUEPRINT_TRACEABILITY.md)
- [`architecture/ARCHITECTURE.md`](architecture/ARCHITECTURE.md) · [`architecture/STACK.md`](architecture/STACK.md)
- [`adr/README.md`](adr/README.md)
- [`product/PRD.md`](product/PRD.md) · [`fde/README.md`](fde/README.md)
- [`testing/TEST_STRATEGY.md`](testing/TEST_STRATEGY.md) · [`security/SECURITY_STRATEGY.md`](security/SECURITY_STRATEGY.md)
- [`operations/CI_CD_STRATEGY.md`](operations/CI_CD_STRATEGY.md) · [`DELIVERY_PLAN.md`](DELIVERY_PLAN.md)
