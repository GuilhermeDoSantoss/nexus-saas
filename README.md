<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/brand/nexus-saas-banner.dark.svg">
    <img src="docs/assets/brand/nexus-saas-banner.light.svg" width="880" alt="Nexus SaaS: plataforma B2B multi-tenant para organizações, equipes, projetos e tarefas. Java 21 e Spring Boot 4.1, PostgreSQL 17 com Row-Level Security, Keycloak 26 com OIDC, monólito modular.">
  </picture>
</p>

<p align="center">
  <a href="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/ci.yml"><img src="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/ci.yml/badge.svg?branch=main" alt="Resultado do workflow CI na branch main"></a>
  <a href="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/codeql.yml"><img src="https://github.com/GuilhermeDoSantoss/nexus-saas/actions/workflows/codeql.yml/badge.svg?branch=main" alt="Resultado do workflow CodeQL na branch main"></a>
</p>

Plataforma B2B multi-tenant para pequenas equipes organizarem empresas, equipes, projetos e
tarefas, com isolamento de dados entre organizações, controle de acesso por papel, auditoria e
contratação de planos.

> **English summary:** Nexus SaaS is a B2B multi-tenant platform for managing organizations,
> teams, projects and tasks, designed as a modular monolith: Java 21, Spring Boot, PostgreSQL with
> Row-Level Security, Keycloak, a framework-free HTML/CSS/JavaScript frontend and plan
> subscriptions paid through a payment provider sandbox. **What exists today:** the backend of the
> product (organizations, memberships and invitations, projects, participants and tasks, FREE and
> PRO plans with an atomic project quota, an append-only audit trail) behind deny-by-default HTTP
> security, PostgreSQL Row-Level Security proven against a real database, an RFC 9457 error
> contract and an OpenAPI 3.1 contract; the foundation of the web interface (build, design system,
> pages served by the application under a strict content security policy), the landing page and
> the first product screens (sign-in through Keycloak, creating and switching organizations, the
> dashboard of an organization, members and invitations, projects and tasks, plan and usage, audit
> trail and settings). **No real payment is possible:** the backend creates charges, confirms them
> and activates the PRO plan through a simulated provider that moves no money and that the
> application refuses to run at a public address. The adapter for the sandbox of the real provider
> (PagBank) exists and has only been proven against a local server: it has never called PagBank. The
> owner buys PRO on a page of its own, by Pix or credit card. Every diagram below marks what is
> implemented and what is only planned.

**Nesta página:** [o problema](#o-problema-que-o-nexus-resolve) ·
[o que existe hoje](#o-que-existe-hoje) · [o sistema em imagens](#o-sistema-em-imagens) ·
[executar localmente](#executar-localmente) · [qualidade verificável](#qualidade-verificável) ·
[mapa da documentação](#mapa-da-documentação) · [stack](#stack) · [avisos](#avisos)

## O problema que o Nexus resolve

Uma empresa de serviços que atende vários clientes precisa de três garantias antes de colocar o
trabalho de todos eles no mesmo sistema:

1. **Os dados de uma organização nunca aparecem para outra**, mesmo que o código da aplicação
   tenha um defeito. A separação é imposta pelo banco de dados, não só por filtros no código.
2. **Cada pessoa faz apenas o que o seu papel permite** (OWNER, ADMIN, MANAGER, MEMBER, VIEWER), e
   o que foi feito fica registrado.
3. **O plano contratado define os limites**, e a contratação é confirmada pelo provedor de
   pagamento, nunca pelo navegador.

O projeto constrói essas garantias de baixo para cima: primeiro a fundação que as sustenta, depois
as funcionalidades de negócio. Esta página mostra, sem maquiagem, em que ponto do caminho o código
está.

## O que existe hoje

Os diagramas e a tabela abaixo usam a mesma linguagem visual. O estado é dado pelo **estilo da
borda**; a cor só reforça, para que a leitura funcione também em impressão e para quem não
distingue cores.

| Marca nos diagramas | Significado |
|---|---|
| Borda contínua azul | **Implementado**: está no código e é exercitado por testes automatizados |
| Borda tracejada | **Planejado (P0)**: decidido e documentado, ainda sem código |
| Borda pontilhada, fundo amarelo | **Em validação**: integração externa com contrato conferido apenas em documentação |
| Borda traço-ponto, cinza | **Futuro (P1/P2)**: fora do primeiro corte do produto |

| Capacidade | Situação | Onde ver |
|---|---|---|
| Build reprodutível: Gradle Wrapper, catálogo de versões, dependency locking estrito, formatação | Implementado | [`STACK.md`](docs/architecture/STACK.md), [`versions.lock`](versions.lock) |
| Regras de arquitetura verificadas no build (ArchUnit) | Implementado | [módulos](#3-os-módulos-do-monólito), [`ARCHITECTURE.md`](docs/architecture/ARCHITECTURE.md) |
| Segurança HTTP deny-by-default e validação de JWT emitido pelo Keycloak | Implementado | [cadeias de segurança](docs/architecture/diagrams/rendered/31-http-security-chains.light.svg) |
| Contrato de erros RFC 9457 com `code` estável e `correlationId` | Implementado | [catálogo de erros](docs/api/ERROR_CATALOG.md) |
| Contrato OpenAPI 3.1 de todas as rotas: sessão, CSRF, paginação, `ETag`/`If-Match`, erros por código e exemplos | Implementado (`API-03`, aceito): gerado do código e versionado, com verificação de deriva no CI; nunca servido em runtime | [contrato OpenAPI](docs/api/OPENAPI.md), [`openapi/nexus-api.yaml`](openapi/nexus-api.yaml) |
| Paginação por cursor compartilhada: limite de 1 a 100, cursor opaco vinculado à lista e ao filtro, autorização a cada página, sem `OFFSET` nem contagem | Implementado (`API-02`, aceito) em membros, colaboradores, convites, projetos, participantes, tarefas, auditoria, pagamentos e histórico do projeto | [paginação](docs/api/PAGINATION.md) |
| Concorrência otimista: `ETag` forte, `If-Match` obrigatório (`428` se ausente, `412` se desatualizado), versão comparada no próprio `UPDATE` | Implementado (`API-04`, aceito) na configuração da organização, em projetos e em tarefas | [precondições](docs/api/CONDITIONAL_REQUESTS.md) |
| Contexto de tenant por transação, com falha fechada | Implementado | [contexto de tenant](docs/architecture/TENANT_TRANSACTION_CONTEXT.md) |
| Roles separadas no PostgreSQL (migrations, aplicação, funções restritas e operadores da plataforma) e migration de base | Implementado | [roles e privilégios](docs/architecture/diagrams/rendered/32-database-roles-and-privileges.light.svg) |
| Imagem, Compose com limites de memória, healthchecks e smoke test HTTP | Implementado | [executar localmente](#executar-localmente) |
| Pipeline: nomenclatura, build e testes, segredos, dependências, imagem, CodeQL | Implementado | [pipeline](#6-o-pipeline-de-ci) |
| Runbooks das capacidades que já existem | Implementado | [`docs/operations/runbooks/`](docs/operations/runbooks/README.md) |
| Backup e recuperação do PostgreSQL com o isolamento preservado: restauração em uma transação, verificação de catálogo, dados e RLS | Implementado e exercitado em laboratório descartável; RTO e RPO de produção não definidos | [runbook de recuperação](docs/operations/runbooks/database-recovery.md) |
| Linha de base de Row-Level Security: forma obrigatória exigida no build e isolamento entre organizações provado com tabelas de teste | Implementado | [isolamento com RLS](docs/architecture/TENANT_ROW_LEVEL_SECURITY.md) |
| Organização como raiz do tenant: agregado, tabela `tenants` isolada pelo próprio `id`, slug único decidido pelo banco | Implementado: a criação pelo usuário (`ORG-02`), a leitura e o nome (`ORG-03`) e a suspensão (`ORG-04`) estão nas linhas próprias, abaixo | [organização](docs/architecture/ORGANIZATION.md) |
| Memberships: uma linha por organização e pessoa, papel independente em cada uma, isolada por Row-Level Security | Implementado: a administração de membros (`ACC-02`) e os convites (`ACC-03`, `ACC-04`) estão nas linhas próprias, abaixo | [memberships](docs/architecture/MEMBERSHIPS.md) |
| Tabelas de negócio por tenant (projetos, tarefas) sob essa linha de base | Implementado: `projects` e `project_members` (`PRJ-01` a `PRJ-05`) e `tasks` (`TSK-01` a `TSK-04`), concluídos | [ADR-002](docs/adr/ADR-002-shared-database-row-level-security.md) |
| Identidade global por emissor e sujeito, registro idempotente sob concorrência | Implementado: registrada no login do navegador, antes de a sessão existir | [identidade global](docs/architecture/GLOBAL_IDENTITY.md) |
| Lookup restrito de membership antes do contexto de tenant | Implementado: funções de identidade e de memberships em produção, verificadas no build | [lookup restrito](docs/architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md) |
| Resolução do tenant: a organização da rota só vira contexto com membership ativa em organização ativa; `404`, `403` e `503` sem revelar nada | Implementado e provado por HTTP; toda rota de uma organização passa por ele | [resolução do tenant](docs/architecture/TENANT_ACCESS_RESOLUTION.md) |
| Autorização por papel: matriz central papel × ação (25 ações, 5 papéis), negação por padrão, condições sobre o recurso; `403` sem revelar nada | Implementado; provado por HTTP em todas as rotas de organização, cada uma com 12 chamadores, mais escalada vertical e IDOR/BOLA (`ACC-05`); as decisões de produto do `GOV-25` estão aplicadas | [autorização por papel](docs/architecture/AUTHORIZATION.md), [evidência de autorização](docs/security/AUTHORIZATION_EVIDENCE.md) |
| Criação de organização pelo usuário: a pessoa vira OWNER, recebe o plano FREE e o consumo zerado, com auditoria e idempotência, tudo numa transação | Implementado e demonstrado em laboratório (Keycloak real, duas pessoas sintéticas); com tela desde o `WEB-04` | [provisionamento](docs/architecture/ORGANIZATION_PROVISIONING.md), [planos](docs/architecture/ENTITLEMENTS.md), [auditoria](docs/architecture/AUDIT.md) |
| Organizações da pessoa: listagem com o papel em cada uma, leitura pela rota e alteração do nome só pelo OWNER, com controle de versão e auditoria | Implementado (`ORG-03`): PostgreSQL real, concorrência forçada e HTTP | [espaço de trabalho](docs/architecture/ORGANIZATION_WORKSPACE.md), [visão 37](docs/architecture/diagrams/rendered/37-global-identity.light.svg) |
| Suspensão e reativação de organizações: só o operador da plataforma, por runbook, com motivo fechado, histórico e auditoria na mesma transação; toda operação de negócio de pessoas e integrações bloqueada; nada apagado; reativação devolve só o acesso que existia | Implementado (`ORG-04`, aceito) | [suspensão](docs/architecture/ORGANIZATION_SUSPENSION.md), [runbook](docs/operations/runbooks/organization-suspension.md) |
| Administração de membros: listagem administrativa e visão de colaboração, troca de papel, remoção com histórico; o último OWNER nunca sai, nem sob concorrência; tudo auditado | Implementado (`ACC-02`): PostgreSQL real com concorrência forçada e HTTP | [administração de membros](docs/architecture/MEMBER_ADMINISTRATION.md), [visão 40](docs/architecture/diagrams/rendered/40-member-administration.light.svg) |
| Convites de colaboradores: criar com token mostrado uma vez (só o SHA-256 gravado), listar com estado efetivo, revogar; 7 dias de validade; um pendente por endereço, também sob concorrência | Implementado e provado em PostgreSQL real e HTTP (`ACC-03`, aceito) | [convites](docs/architecture/INVITATIONS.md) |
| Aceite de convites: a destinatária, provada pelo e-mail verificado do provedor, entra com o papel do convite; um vencedor sob concorrência; quem convidou precisa ainda poder convidar | Implementado e integrado na `main` (`ACC-04`); provado em PostgreSQL real, HTTP e laboratório com Keycloak real. Quem perde a autoridade de convidar tem os convites pendentes revogados na hora, sem reativação ao recuperar o papel (`GOV-33`, aceito) | [convites](docs/architecture/INVITATIONS.md), [ADR-017](docs/adr/ADR-017-invitation-acceptance.md) |
| Criação de projetos dentro da quota do plano (FREE 5, PRO 50): OWNER, ADMIN e MANAGER criam; o limite nunca é ultrapassado, nem com 20 pedidos simultâneos; projeto, vaga, responsável e auditoria numa transação | Implementado e aceito (`PRJ-01`, `ENT-02`, `ENT-03`): PostgreSQL real com concorrência forçada, HTTP e laboratório com Keycloak real; plano vigente calculado com a hora do banco lida depois da trava, expiração do PRO sem apagar nada (`ENT-04`, aceito) | [criação de projetos](docs/architecture/PROJECTS.md), [plano vigente](docs/architecture/ENTITLEMENTS.md#33-plano-vigente-e-expiração-ent-04), [visão 45](docs/architecture/diagrams/rendered/45-project-creation-with-quota.light.svg) |
| Listar, ler e alterar projetos: cada pessoa vê só os projetos que a matriz permite (todos para OWNER e ADMIN, os atribuídos para os demais), paginação por cursor, alteração com `ETag`/`If-Match` sem perda de atualização | Concluído (`PRJ-02`, `PRJ-03`, aceitos): PostgreSQL real, concorrência forçada, HTTP e laboratório com Keycloak real | [consulta e alteração de projetos](docs/architecture/PROJECT_ACCESS.md), [visão 46](docs/architecture/diagrams/rendered/46-project-access-and-update.light.svg) |
| Arquivar projetos: `DELETE` arquiva sem apagar nada, devolve exatamente uma vaga da quota na mesma transação, o projeto arquivado continua legível e nunca volta a ativo | Concluído (`PRJ-04`, aceito): PostgreSQL real, disputas forçadas com criação no limite, alteração e arquivamentos simultâneos, HTTP e laboratório com Keycloak real | [arquivamento de projetos](docs/architecture/PROJECT_ARCHIVING.md), [visão 47](docs/architecture/diagrams/rendered/47-project-lifecycle-and-quota.light.svg) |
| Participantes de projetos: OWNER, ADMIN e MANAGER atribuído escolhem a equipe; só membro ativo da organização entra; quem sai da empresa perde todas as atribuições e, se voltar, não herda projeto antigo | Concluído (`PRJ-05`, aceito): PostgreSQL real, disputas forçadas com a saída do membro, arquivamento e rebaixamento, HTTP e laboratório com Keycloak real | [participantes de projetos](docs/architecture/PROJECT_PARTICIPANTS.md), [visão 48](docs/architecture/diagrams/rendered/48-project-participants.light.svg) |
| Histórico do projeto: criação, alterações, entrada e saída de participantes e arquivamento, em ordem, com autor e data; para OWNER, ADMIN e o MANAGER que participa; lê a trilha de auditoria imutável, sem uma segunda estrutura | Implementado (`PRJ-06`): PostgreSQL real, consulta medida em até 235 mil eventos, HTTP, autorização para os 12 chamadores e tela | [histórico do projeto](docs/architecture/PROJECT_HISTORY.md) |
| Tarefas: máquina de estados aprovada (`TODO`, `IN_PROGRESS`, `BLOCKED`, `DONE`, `CANCELED`), prazo opcional, responsável que precisa participar do projeto e nunca é VIEWER, desatribuição auditada quando alguém sai ou é rebaixado | Domínio, criar, listar, ler, alterar, atribuir, regressão e isolamento integrados (`TSK-01` a `TSK-04`) | [tarefas](docs/architecture/TASKS.md), [visão 49](docs/architecture/diagrams/rendered/49-task-lifecycle.light.svg), [visão 51](docs/architecture/diagrams/rendered/51-task-change-and-assignment.light.svg) |
| Consulta de consumo e de assinatura: plano vigente, limite, uso, vagas, "acima do limite" e validade do PRO, para todos os papéis | Concluído (`ENT-05`, aceito): as duas rotas do Blueprint, uma leitura consistente | [plano vigente](docs/architecture/ENTITLEMENTS.md#34-consulta-de-consumo-e-de-assinatura-ent-05) |
| Histórico de auditoria: quem fez o quê, em qual recurso e quando, para OWNER e ADMIN; filtros por ação, recurso e período; autor pelo nome atual, sem e-mail; trilha imutável | Concluído (`AUD-03`, aceito): PostgreSQL real, 200 mil eventos medidos com `EXPLAIN ANALYZE`, HTTP, autorização para os 12 chamadores e laboratório com Keycloak real | [auditoria](docs/architecture/AUDIT.md#5-consulta-da-trilha-aud-03) |
| Segurança da auditoria: catálogo fechado de 36 ações; identificadores só UUID, no código e no banco; nenhum nome, e-mail, token ou texto livre chega à trilha | Concluído (`AUD-04`, aceito): fluxo HTTP com dados pessoais em todos os campos livres, recusas do banco, varredura da trilha, documento conferido contra o código | [catálogo e segurança](docs/architecture/AUDIT.md#6-catálogo-de-ações-e-segurança-da-trilha-aud-04) |
| Preço do PRO no catálogo do backend e domínio da cobrança: valor em centavos inteiros, sete estados com transições fechadas e um único caminho para a confirmação, que exige o valor e a moeda exatos | Implementado (`PAY-01`): os 49 pares de estados conferidos por teste | [planos](docs/architecture/ENTITLEMENTS.md), [máquina de estados](docs/architecture/data/state-machines.md) |
| Pagamentos gravados sem risco de cobrança dupla: a mesma tentativa nunca cria duas cobranças, uma organização tem uma em aberto por vez, o desfecho não volta atrás e nenhum registro financeiro pode ser apagado | Implementado (`PAY-02`), provado com concorrência real em PostgreSQL | [pagamentos](docs/architecture/PAYMENTS.md) |
| Contratação do PRO pela API, só para o Proprietário: o preço é do servidor, o clique duplo não cobra duas vezes, nenhuma transação fica aberta enquanto o provedor responde e uma resposta perdida bloqueia outra cobrança | Implementado (`PAY-03`) **com um provedor simulado, que não move dinheiro** e não sobe em endereço público | [pagamentos](docs/architecture/PAYMENTS.md#2-contratar-pay-03), [sequência](docs/architecture/sequence/checkout.md) |
| Confirmação do pagamento e ativação do PRO numa única transação: o provedor é consultado antes, sem transação aberta; confirmações simultâneas ativam um período só; pagamento duplicado, tardio ou de outro valor não ativa nada e fica registrado como divergência | Implementado (`PAY-04`), provado com concorrência real em PostgreSQL | [pagamentos](docs/architecture/PAYMENTS.md#3-confirmar-e-ativar-o-pro-pay-04), [sequência](docs/architecture/sequence/payment-confirmation.md) |
| Reconciliação: uma rotina da própria aplicação pergunta ao provedor por todo pagamento sem desfecho, sem depender de notificação nem de alguém com a página aberta; Pix que ninguém pagou vence e libera a organização; dinheiro que chega depois é encontrado e não ativa nada; duas instâncias nunca pegam a mesma consulta; um alerta para o pagamento que ficou sem desfecho e outro para a rotina parada | Implementado (`PAY-06`, primeira parte), com o provedor simulado: concorrência real em PostgreSQL e disparo dos alertas medido em laboratório | [pagamentos](docs/architecture/PAYMENTS.md), seção 4; [runbook](docs/operations/runbooks/payment-without-outcome.md) |
| Tratamento operacional do dinheiro: um operador da plataforma, com o próprio login do PostgreSQL, registra o que foi feito de um valor que não conferiu, uma devolução, uma contestação ou a cobrança de um cartão cuja resposta se perdeu; cada ato fica auditado na mesma transação; devolução e contestação encerram o PRO na hora, sem apagar nada; nenhum comando move dinheiro, confirma pagamento ou inicia um plano | Implementado (`PAY-06`): recusas e concorrência provadas em PostgreSQL, blocos do runbook executados pelos testes e alertas medidos em laboratório. **Sem tela e sem rota**, de propósito | [pagamentos](docs/architecture/PAYMENTS.md), seção 4.6; [runbook](docs/operations/runbooks/payment-treatment.md) |
| Fim do PRO na auditoria: o plano volta ao FREE no instante exato, por cálculo, sem depender de rotina nenhuma; uma rotina registra o fim uma única vez, normalmente até um minuto depois, para o Proprietário e o Administrador verem quando o limite mudou | Implementado (`PAY-06`): oito rodadas simultâneas gravam um evento só, em PostgreSQL, e a rotina foi observada na imagem da aplicação | [planos](docs/architecture/ENTITLEMENTS.md), seção 3.3; [ADR-012](docs/adr/ADR-012-subscription-expiration-and-reversals.md) |
| Histórico de pagamentos, só para o Proprietário: tudo o que a organização contratou, com o dinheiro que chegou e não comprou nada e o que foi devolvido ou contestado, porque a situação sozinha engana; nenhum código que paga, nenhuma referência do provedor e nada de quem tratou o caso | Implementado (`PAY-10`): isolamento, privilégios por coluna, páginas e planos provados em PostgreSQL. A tela é a da linha "Contratação do PRO na interface" | [pagamentos](docs/architecture/PAYMENTS.md), seção 2.6; [paginação](docs/api/PAGINATION.md) |
| Notificações do provedor de pagamento: um endereço próprio aceita só o que traz a prova oficial de origem, e a mensagem nunca confirma nada, só faz a aplicação perguntar ao provedor na hora; uma cobrança cuja resposta se perdeu é encontrada por elas | Implementado (`PAY-05`), com mensagens no formato da documentação oficial e chaves geradas pelos testes. **Nenhuma notificação verdadeira chegou ainda** | [pagamentos](docs/architecture/PAYMENTS.md), seção 4.8; [segurança](docs/security/HTTP_SECURITY_CHAINS.md) |
| Pix pelo PagBank: a API pede a cobrança ao ambiente de testes do provedor e devolve o Copia e Cola e o prazo; uma resposta que não se reconhece nunca libera outra cobrança; o documento de quem paga não é guardado; a aplicação não sobe com o endereço de produção | Adaptador pronto (`PAY-07`), provado contra um servidor local que responde como a documentação oficial. **Nenhuma chamada chegou ao PagBank ainda** | [pagamentos](docs/architecture/PAYMENTS.md#27-o-pix-pelo-pagbank-pay-07); [conta de testes](docs/operations/PAGBANK_SANDBOX.md) |
| Cartão de crédito pelo PagBank: a API diz quais meios funcionam agora e recebe só o cartão já cifrado no navegador; um número em claro é recusado sem ser guardado, repetido ou registrado; a aprovação do banco só ativa o plano depois de conferida no provedor; o motivo de uma recusa não é devolvido | Adaptador pronto (`PAY-08`), provado contra o mesmo servidor local. **Nenhuma chamada chegou ao PagBank ainda** | [pagamentos](docs/architecture/PAYMENTS.md#28-o-cartão-de-crédito-pelo-pagbank-pay-08) |
| Cartão de débito pelo PagBank, com a autenticação do banco (3DS) | Implementado (`PAY-09`), do formulário à cobrança, e desligado por padrão. Provado contra o mesmo servidor local e uma biblioteca substituta. Falta o sandbox mostrar o que a confirmação do banco abre na página (`GOV-22`) | [pagamentos](docs/architecture/PAYMENTS.md#29-o-cartão-de-débito-pelo-pagbank-pay-09) |
| Boleto | Planejado | [ADR-007](docs/adr/ADR-007-payment-integration-strategy.md), [plano de entrega](docs/DELIVERY_PLAN.md) |
| PagBank (sandbox) | Em validação: nenhuma chamada ao provedor foi feita | [ADR-007](docs/adr/ADR-007-payment-integration-strategy.md) |
| Login pelo navegador (BFF, OIDC com PKCE), sessão no servidor, CSRF e logout | Implementado, provado contra o Keycloak real no smoke test | [sequência de autenticação](docs/architecture/sequence/authentication.md), [cadeias HTTP](docs/security/HTTP_SECURITY_CHAINS.md), [ADR-004](docs/adr/ADR-004-oidc-bff-and-resource-server.md) |
| Sessão com prazo: 30 min sem uso ou 8 h desde o login encerram a sessão (`401 auth.session_expired`), inclusive antes de uma mutação; papel e acesso relidos a cada requisição | Implementado (`IAM-06`), provado com relógio controlado e contra o Keycloak real | [sessão do navegador](docs/security/BROWSER_SESSION.md), [visão 41](docs/architecture/diagrams/rendered/41-browser-session-lifecycle.light.svg) |
| Integração entre sistemas: Client Credentials com scopes mínimos (`projects:read`, `tasks:read`), token sem papéis nem dados de rede, API negando por padrão; cada client vinculado a uma única organização, conferida a cada requisição ([ADR-016](docs/adr/ADR-016-service-principal-links.md)) | Implementado e provado contra o Keycloak real (`IAM-01`, `IAM-03`, `IAM-05`); **leitura de projetos e tarefas pela API de integração** (`API-07`, aceito): quatro rotas `GET`, um scope por rota, organização pelo vínculo, transação somente leitura, 27 verificações com tokens do Keycloak (`scripts/integration-api-demo.sh`) | [API de integração](docs/architecture/INTEGRATION_API.md), [ADR-016](docs/adr/ADR-016-service-principal-links.md) |
| Interface web: build com Vite, Design System próprio (tokens, fonte Inter servida pela aplicação, componentes com seus estados), página de entrada e página de início depois do login; páginas e arquivos entregues pela própria aplicação, na mesma origem da API, sob política de conteúdo sem script inline e sem origem de terceiros; nenhum token ao alcance do JavaScript | Implementado (`WEB-01`): testes de módulos, de navegador sobre o build com backend simulado, de navegador contra a aplicação real com Keycloak e 52 da entrega pelo backend | [interface web](docs/architecture/WEB_FRONTEND.md), [ADR-010](docs/adr/ADR-010-framework-free-frontend.md), [capturas](#capturas-de-tela) |
| Cliente HTTP da interface e componentes que trabalham com a API: uma única camada sobre Fetch (sessão por cookie, CSRF, erros por código com texto próprio em português, limite de tempo, cancelamento, `ETag`/`If-Match`, `Idempotency-Key`, paginação por cursor); nada é repetido sozinho e uma alteração sem confirmação é dita como tal; resposta atrasada de uma organização nunca é entregue depois da troca; sessão encerrada no meio do trabalho é retomada em outra aba sem perder a página, e os dados de quem saiu deixam a tela quando outra pessoa entra no mesmo navegador. Formulário, estado de erro, paginação e aviso de sessão prontos para as telas | Implementado (`WEB-02`): 587 testes de módulos e, na data da entrega, 135 de navegador sobre o build e 7 contra a aplicação real com Keycloak, três deles exercitando o cliente contra os contratos reais; 96 mutações, todas detectadas. Toda tela de produto entregue depois usa esta camada | [interface web](docs/architecture/WEB_FRONTEND.md), seção 5 |
| Landing page em `/`: para quem é o produto, como a equipe organiza projetos e tarefas, convites e os cinco papéis, separação dos dados por organização, FREE e PRO lado a lado e perguntas frequentes. Página estática, completa sem JavaScript. Só afirma o que o backend já impõe, com a fonte de cada afirmação registrada, e diz na própria página em que ambiente a pessoa está: um aviso no topo informa que é uma demonstração, em que nenhum pagamento é cobrado, o PRO aparece com o limite e o preço aprovados para a homologação, e as duas figuras do produto são ilustrações rotuladas, não capturas | Implementado (`WEB-03`, em revisão): 162 testes de navegador sobre o build e 7 contra a aplicação real; 44 alterações indevidas da página e dos estilos aplicadas uma a uma, todas detectadas; conferida em seis larguras, de 1440 a 360 px. A revisão desta entrega encontrou e corrigiu a falta do anel de foco do teclado nos botões primário e secundário, presente desde a fundação | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.1, [capturas](#capturas-de-tela) |
| Primeiras telas do produto: depois do login pelo Keycloak, quem não participa de nenhuma organização cria a sua (nome e identificador conferidos antes do envio; reenviar depois de uma resposta que não chegou não cria duas); lista de organizações e seletor no cabeçalho de toda página interna, com a organização suspensa visível e explicada; página da organização com o papel da pessoa; aceite de convite recebido por link, com o token na parte do endereço que o navegador não envia ao servidor. A organização da tela vem do endereço: duas abas trabalham em organizações diferentes sem interferência | Implementado e integrado na `main` (`WEB-04`): na data da entrega, 714 testes de módulos, 393 de navegador sobre o build e 15 contra a aplicação real com o Keycloak, incluindo a jornada de criar a organização, trocar de organização em duas abas e aceitar um convite com outra conta; cada página conferida em seis larguras, com axe e só com o teclado | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.2, [convites](docs/architecture/INVITATIONS.md), seção 13, [capturas](#capturas-de-tela) |
| Membros e convites na interface (`/members`): quem participa da organização e com que papel, com filtro de ativos e removidos; alteração de papel e remoção com a consequência dita antes de confirmar (tarefas que ficam sem responsável, convites emitidos que são revogados); o único proprietário não se rebaixa nem sai; criação de convite com o link mostrado uma única vez, num diálogo que não fecha enquanto o pedido está em curso; lista de convites com pendente, aceito, revogado e vencido, e revogação. O Nexus não envia e-mail: quem convida entrega o link. O que a página oferece segue o papel da pessoa, e quem decide cada pedido é a API. Nenhuma alteração é repetida sozinha: resultado desconhecido é dito como tal e as listas são relidas | Implementado e integrado na `main` (`WEB-06`): na data da entrega, 1.054 testes de módulos, 588 de navegador sobre o build e 22 contra a aplicação real com o Keycloak, incluindo convidar pela tela, aceitar com a outra conta, alterar papel, remover e revogar um convite cujo link deixa de valer; 60 alterações indevidas do código aplicadas uma a uma, todas detectadas; revisão independente com 18 achados, 16 corrigidos e 2 aceitos com o motivo registrado | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.3, [administração de membros](docs/architecture/MEMBER_ADMINISTRATION.md), [convites](docs/architecture/INVITATIONS.md), seção 14, [capturas](#capturas-de-tela) |
| Projetos na interface (`/projects` e `/project`): lista com a situação de cada um, uso do plano em texto e num medidor, criação, edição, arquivamento com a consequência dita antes, participantes e o histórico de cada projeto. No limite do FREE a recusa vem do backend e a tela explica como liberar uma vaga; sobre o PRO, só o proprietário lê. Quando outra pessoa alterou o projeto no intervalo, o que foi digitado fica, a versão atual aparece no mesmo diálogo e nada é reenviado sozinho | Implementado (`WEB-07`, primeira parte): 1.290 testes de módulos, 862 de navegador sobre o build e 29 contra a aplicação real com o Keycloak, incluindo o mesmo projeto editado em duas abas e o plano no limite; 79 alterações indevidas do código aplicadas uma a uma, todas detectadas; revisão independente sem bloqueador, com os 7 achados corrigidos | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.4, [projetos](docs/architecture/PROJECTS.md), [participantes](docs/architecture/PROJECT_PARTICIPANTS.md), [capturas](#capturas-de-tela) |
| Tarefas na interface, dentro da página do projeto: quadro com uma coluna por situação e lista equivalente, com os mesmos botões; filtros por responsável e situação guardados no endereço; criação, edição, responsável, prazo e marca de atrasada. A tela só oferece as mudanças que o ciclo de vida permite: um clique no cartão para o passo mais comum, o diálogo para as demais, e arrastar como extra para quem usa mouse. Um cartão desatualizado é conferido antes de qualquer alteração: "Iniciar" numa tarefa que alguém já concluiu não vira reabertura. Quem é Membro muda só a situação das tarefas atribuídas a ele; quem é Leitor só consulta | Implementado (`WEB-07`, segunda parte): 1.473 testes de módulos, 1.046 de navegador sobre o build e 35 contra a aplicação real com o Keycloak, incluindo a mesma tarefa editada em duas abas; 97 de 97 regras quebradas de propósito notadas pelos testes; revisão independente com 11 achados tratados, entre eles uma criação duplicada por segundo clique, que já existia na criação de projeto | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.5, [tarefas](docs/architecture/TASKS.md), [capturas](#capturas-de-tela) |
| Dashboard da organização (`/overview`): projetos ativos, tarefas pendentes, em andamento, bloqueadas, concluídas e atrasadas, membros, uso do plano e atividades recentes, conforme o papel. Quem lê só os próprios projetos recebe números só deles, e a tela diz isso. Uma organização nova encontra os primeiros passos no lugar de zeros. Todo número vem do backend: uma rota de resumo conta no banco, sem carregar listas, e uma leitura que falha é dita como falha, nunca como zero | Implementado e integrado na `main` (`WEB-05`, PR 105): 2.953 testes no gate do backend, 1.620 de módulos da interface, 1.097 de navegador sobre o build e 38 contra o ambiente real | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.6, [resumo da organização](docs/architecture/ORGANIZATION_SUMMARY.md), [capturas](#capturas-de-tela) |
| Plano e consumo na interface (`/plan`): o plano em vigor e até quando, o limite, o que está em uso e as vagas, para todos os papéis; o que acontece acima do limite; FREE e PRO lado a lado. A página diz quem contrata o PRO e, ao Proprietário, oferece a contratação e mostra o histórico dos pagamentos. Não há forma de ativar o PRO sem pagamento confirmado | Implementado e integrado na `main` (`WEB-08`, PR 106): 1.700 testes de módulos, 1.162 de navegador sobre o build e 42 contra a aplicação real, incluindo o limite que ela devolve e o consumo que acompanha os projetos; revisão independente sem bloqueador, com os achados corrigidos. Os estados do PRO foram conferidos com resposta simulada; desde o `PAY-04`, um teste contra a aplicação real também vê a página com o PRO, ativado pelo provedor simulado | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.7; [planos](docs/architecture/ENTITLEMENTS.md) |
| Auditoria e configurações na interface (`/audit` e `/settings`), para proprietário e administrador: quem fez o quê, em qual item e quando, em frases, com filtros por recurso, ação e período guardados no endereço, e o histórico de um item. Projetos, tarefas e convites aparecem pelo final do identificador, porque a trilha não guarda nomes, e a tela diz isso. O proprietário altera o nome da organização; quando outra pessoa o alterou no intervalo, o que foi digitado fica e só um segundo envio o substitui | Implementado e integrado na `main` (`WEB-10`, primeira parte, PR 107): 1.817 testes de módulos, 1.323 de navegador sobre o build e 49 contra a aplicação real; revisão independente com os achados tratados | [interface web](docs/architecture/WEB_FRONTEND.md), seções 3.8 e 3.9; [auditoria](docs/architecture/AUDIT.md) |
| Páginas de erro para quem navega: endereço que não existe, login que não terminou e aplicação que não pode atender, cada uma com o próximo passo e, nas duas últimas, um código de suporte. O status, os cabeçalhos e o log são os mesmos da resposta em JSON, que as APIs continuam usando; o motivo da recusa nunca é escrito na página | Implementado e integrado na `main` (`WEB-10`, segunda parte, PR 108): 3.101 testes de backend, 1.366 de navegador sobre o build e 51 contra a aplicação real; 54 de 54 mutações detectadas; revisão independente com os achados tratados | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.10; [catálogo de erros](docs/api/ERROR_CATALOG.md) |
| Contratação do PRO na interface (`/checkout`), só para o Proprietário: o resumo antes de qualquer cobrança, só os meios que o ambiente oferece, e o aviso de que nenhum dinheiro se move. O Pix tem QR Code desenhado na página, Copia e Cola, prazo pela hora do servidor e a explicação de por que trocar de meio leva cerca de 32 minutos. O cartão é cifrado no navegador pela biblioteca do provedor, e o número nunca chega ao Nexus. Recarregar ou voltar retoma a cobrança aberta; uma resposta perdida nunca é reenviada sozinha; quem diz que foi pago é o backend. O histórico mostra também o dinheiro que não comprou nada e o que voltou | Implementado (`WEB-09`, em revisão), provado com o provedor simulado e com um servidor local no lugar do PagBank: 2.237 testes de módulos, 1.665 de navegador sobre o build e 56 na aplicação em execução. A biblioteca oficial ainda não foi exercitada, e não há homologação | [interface web](docs/architecture/WEB_FRONTEND.md), seção 3.11; [pagamentos](docs/architecture/PAYMENTS.md) |
| Campanha adversarial do backend: 49 ataques reproduzíveis contra a pilha real (identidade, API de integração, sessão, isolamento, entrada, transporte); realm endurecido; imagens de PostgreSQL e Keycloak varridas no CI | Implementado (em revisão); a parte das páginas vem com o frontend | [campanha](docs/security/ADVERSARIAL_CAMPAIGN.md) |
| Performance de laboratório: 50 req/s por 10 min com p95 de leitura de 3,5 a 3,8 ms e 0 falhas (hipótese do Blueprint: 200 ms); memória simulada dentro de 4 GiB | Medido em laboratório (`VAL-02`, aceito); não é SLA de produção | [performance](docs/testing/PERFORMANCE.md) |
| Métricas, traces, logs, dashboards e alertas | Implementado no profile `observability` (OTel Collector, Prometheus, Tempo, Loki, Grafana), com cinco dashboards e dezessete alertas em código | [Observabilidade](docs/operations/OBSERVABILITY.md) |
| Redis, RabbitMQ, worker e integrações | Futuro (P1/P2) | [ADR-008](docs/adr/ADR-008-transactional-outbox-and-rabbitmq.md), [ADR-009](docs/adr/ADR-009-tenant-scoped-redis-cache.md) |
| Ambiente de produção | Não existe: projeto de laboratório | [`DELIVERY_PLAN.md`](docs/DELIVERY_PLAN.md) |

As decisões arquiteturais estão **propostas**, exceto as aprovadas pelo responsável e marcadas
como tal; o estado de cada uma está no [índice dos ADRs](docs/adr/README.md). Pendências, decisões abertas, comandos executados e seus
resultados reais ficam em [`docs/PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md).

## O sistema em imagens

Cada imagem é gerada a partir de um arquivo-fonte versionado, por
[`scripts/render-diagrams.sh`](scripts/render-diagrams.sh), em variante clara e escura; a página
mostra a que combina com o tema do leitor. Clique em uma imagem para abri-la no tamanho natural.
O índice com todas as visões, inclusive as que ainda serão produzidas, está em
[`docs/architecture/diagrams/`](docs/architecture/diagrams/README.md).

### 1. O produto e o que já está de pé

O produto completo tem cinco capacidades de negócio e duas garantias que valem para toda operação:
isolamento entre organizações e controle de acesso. Organizações, projetos e tarefas, planos e
auditoria já existem no backend e são usados pela API, sob as duas garantias. A interface web tem a
fundação, a camada que conversa com a API, a landing page e as telas de organizações, membros e
convites, projetos e tarefas, dashboard, plano e consumo, auditoria e configurações. O Proprietário
contrata o PRO por uma tela própria, com Pix ou cartão de crédito. A integração com o PagBank está em
validação: o adaptador existe e segue a documentação oficial, mas ainda não fez nenhuma chamada ao
provedor.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/01-product-overview.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/01-product-overview.dark.svg">
      <img src="docs/architecture/diagrams/rendered/01-product-overview.light.svg" width="800" alt="Visão geral do produto. Cinco papéis de pessoas e um integrador usam, pelas telas e pela API, as capacidades de organizações, projetos e tarefas, planos e quotas, auditoria e contratação do PRO por Pix, cartão de crédito e cartão de débito, marcadas como implementadas; o boleto aparece como planejado. Elas operam sempre sob duas garantias, isolamento entre organizações e controle de acesso, também implementadas, construídas sobre a fundação executável: build, segurança HTTP, erros RFC 9457, contexto de tenant por transação, roles do banco, CI e a interface web. O PagBank aparece como integração em validação.">
    </picture>
  </a>
</p>

Ampliar: [claro](docs/architecture/diagrams/rendered/01-product-overview.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/01-product-overview.dark.svg) ·
[fonte](docs/architecture/diagrams/source/01-product-overview.mmd) ·
aprofundar: [visão do produto](docs/product/PRODUCT_VISION.md), [PRD](docs/product/PRD.md)

### 2. Os containers

Uma aplicação Spring Boot, um PostgreSQL e um Keycloak. O banco tem roles separadas: a de
migrations é usada só pelo job de migrations, que aplica o changelog antes de a aplicação iniciar e
termina; a aplicação recebe apenas a de runtime, sem posse de objetos e sem `BYPASSRLS`
([ADR-018](docs/adr/ADR-018-separate-migration-job.md)).
A interface web é servida pela própria aplicação, na mesma origem do BFF (login pelo navegador e
sessão). A observabilidade é um profile opcional do Compose; a cobrança pelo PagBank está
em validação, com o adaptador pronto e nenhuma chamada feita; worker, fila e cache são futuros.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/03-c4-container.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/03-c4-container.dark.svg">
      <img src="docs/architecture/diagrams/rendered/03-c4-container.light.svg" width="700" alt="Diagrama C4 de containers. Implementados: a interface web, servida pela aplicação; a aplicação Spring Boot, com a API do navegador, a API de integração e as probes; o job de migração; o PostgreSQL acessado por roles separadas de migrations e de runtime, com Row-Level Security forçada; a validação de JWT contra o Keycloak; e a observabilidade, como profile opcional. Em validação: a cobrança pelo PagBank, com o adaptador pronto e nenhuma chamada ao sandbox. Futuros: worker, RabbitMQ e Redis.">
    </picture>
  </a>
</p>

Ampliar: [claro](docs/architecture/diagrams/rendered/03-c4-container.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/03-c4-container.dark.svg) ·
[fonte](docs/architecture/diagrams/source/03-c4-container.mmd) ·
aprofundar: [C4](docs/architecture/C4/README.md),
[ADR-001](docs/adr/ADR-001-modular-monolith.md)

### 3. Os módulos do monólito

Um módulo por capacidade de negócio. Módulos só conversam por `application.usecase` e
`application.dto` do módulo dono, ou pelo `shared`; nenhum lê tabelas de outro. Essas regras não
são convenção: o ArchUnit as verifica a cada build, e uma violação quebra o build. Hoje há código
em `bootstrap`, `shared`, `access`, `organizations`, `projects`, `entitlements` e `audit`;
`payments` cria, confirma, reconcilia e lista cobranças com um provedor simulado, ou por Pix e cartão de
crédito no sandbox do PagBank (adaptador pronto, ainda não homologado), e `integrations` tem apenas a declaração do pacote.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/05-modular-monolith-modules.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/05-modular-monolith-modules.dark.svg">
      <img src="docs/architecture/diagrams/rendered/05-modular-monolith-modules.light.svg" width="660" alt="Módulos do monólito modular. Implementados: bootstrap, que compõe a aplicação e contém segurança HTTP, erros HTTP, observabilidade e as páginas da interface web; shared, com contratos de use case, erros de domínio, contexto de tenant por transação e contrato de autorização; e os módulos access, organizations, projects, entitlements e audit, ligados por setas contínuas onde a dependência já existe no código. Em validação: payments, que cria, confirma, reconcilia e lista cobranças com um provedor simulado ou, por Pix e cartão, no sandbox do PagBank. Futuro: integrations. Um bloco lista as regras verificadas pelo ArchUnit.">
    </picture>
  </a>
</p>

Ampliar: [claro](docs/architecture/diagrams/rendered/05-modular-monolith-modules.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/05-modular-monolith-modules.dark.svg) ·
[fonte](docs/architecture/diagrams/source/05-modular-monolith-modules.mmd) ·
aprofundar: [camadas dentro de um módulo](docs/architecture/diagrams/rendered/06-clean-architecture-layers.light.svg),
[`ARCHITECTURE.md`](docs/architecture/ARCHITECTURE.md)

### 4. Isolamento entre organizações

Duas empresas usam a mesma plataforma e o mesmo banco sem compartilhar dados. Quem decide quais
linhas cada pedido alcança é o próprio PostgreSQL, por Row-Level Security: mesmo uma consulta
sem filtro devolve só as linhas da empresa de quem pede.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/35-shared-platform-separate-data.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/35-shared-platform-separate-data.dark.svg">
      <img src="docs/architecture/diagrams/rendered/35-shared-platform-separate-data.light.svg" width="560" alt="Duas empresas, uma plataforma, dados separados. A Empresa A e a Empresa B usam o Nexus SaaS e um único banco de dados. A regra no próprio banco, implementada, faz cada pedido alcançar só as linhas da própria empresa; vale para projetos, tarefas, membros, planos e pagamentos.">
    </picture>
  </a>
</p>

Provado com PostgreSQL real, a role da aplicação e tabelas de teste: cada organização vê e grava
só o que é seu; leitura, alteração e exclusão dirigidas à outra não alcançam nenhuma linha;
gravar para a outra falha; sem contexto nada é visível. Toda tabela com `tenant_id` precisa ter a
forma canônica, ou o build falha. Sobre as tabelas reais, um cenário com três organizações e quatro
pessoas prova pelos casos de uso que o dono de uma empresa é só membro na outra, que removidos e
organizações suspensas não abrem nada, e cada recusa tem um controle positivo; o build também fixa o
privilégio efetivo de cada role do banco e mede os planos de execução com a política de RLS
([garantia de isolamento](docs/architecture/ISOLATION_ASSURANCE.md)).

Ver de ponta a ponta: [isolamento de A e B com RLS](docs/architecture/diagrams/rendered/12-tenant-isolation-row-level-security.light.svg)
([escuro](docs/architecture/diagrams/rendered/12-tenant-isolation-row-level-security.dark.svg)) ·
aprofundar: [forma obrigatória, provas e trade-offs](docs/architecture/TENANT_ROW_LEVEL_SECURITY.md)

#### O contexto de tenant por transação

Toda transação que toca dados de uma organização passa por uma única porta,
`TenantTransactionRunner`. O adapter abre a transação, executa
`select set_config('app.tenant_id', ?, true)` na mesma conexão antes de qualquer consulta e só
então roda o trabalho. O valor é local à transação: o PostgreSQL o descarta no commit e no
rollback, então uma conexão devolvida ao pool não carrega o tenant anterior.

O que a implementação garante hoje, provado com PostgreSQL real:

- **Falha fechada:** sem contexto válido, nenhuma consulta é executada.
- **Sem troca silenciosa:** tentar mudar de tenant dentro de uma transação ativa condena a
  transação.
- **Sem vazamento pelo pool:** a sequência A → B → A em uma única conexão física e a execução
  concorrente entre tenants não deixam resíduo.

Quem cria o contexto é o resolvedor de tenant, depois de validar a membership (seção seguinte).
Ter o contexto não é prova de autorização para a ação; ele só delimita o que o banco deixa a
transação enxergar.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/34-tenant-transaction-context.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/34-tenant-transaction-context.dark.svg">
      <img src="docs/architecture/diagrams/rendered/34-tenant-transaction-context.light.svg" width="680" alt="Contexto de tenant por transação. Um use case chama a porta TenantTransactionRunner. Dentro do adapter JdbcTenantTransactionRunner, implementado, a sequência é: recusar contexto ausente ou troca de tenant, vincular o tenant com set_config local à transação, executar o trabalho e confirmar. Uma violação ou um commit recusado levam a rollback. As policies de RLS que leem o parâmetro têm forma canônica exigida por verificação de catálogo.">
    </picture>
  </a>
</p>

Ampliar: [claro](docs/architecture/diagrams/rendered/34-tenant-transaction-context.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/34-tenant-transaction-context.dark.svg) ·
[fonte](docs/architecture/diagrams/source/34-tenant-transaction-context.mmd) ·
aprofundar: [desenho, alternativas e trade-offs](docs/architecture/TENANT_TRANSACTION_CONTEXT.md),
[runbook de suspeita de vazamento](docs/operations/runbooks/tenant-context-leak-investigation.md)

#### Uma pessoa, várias empresas

Uma consultora pode atender uma agência digital e uma consultoria que usam o Nexus SaaS. Ela é
**uma** identidade global, chaveada pelo emissor e pelo sujeito do token do Keycloak, nunca pelo
e-mail, com uma membership em cada empresa e um papel diferente em cada uma. Ser registrada não
concede nada: quem concede é a membership, verificada a cada requisição.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/37-global-identity.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/37-global-identity.dark.svg">
      <img src="docs/architecture/diagrams/rendered/37-global-identity.light.svg" width="720" alt="Uma pessoa sintética, várias organizações. O login do BFF registra uma identidade global por emissor e sujeito. Ela é OWNER da Empresa A, MANAGER da B e MEMBER da C, foi removida da D e é membro da E, que está suspensa. A listagem das organizações da pessoa usa a função de lookup restrita numa única consulta e devolve A, B, C e E com nome, slug, status e papel; D não aparece. Cada requisição nomeia a organização na rota e o resolvedor de tenant a autoriza de novo: A, B e C entregam o papel, D responde 404, E responde 403. Duas abas em organizações diferentes são requisições independentes, sem escolha guardada no servidor.">
    </picture>
  </a>
</p>

Hoje existem a tabela de identidades, o registro idempotente (uma identidade por pessoa, mesmo com
logins simultâneos) e a recusa de emissores não configurados. A aplicação só pode **inserir**
identidades: não lista nem lê a tabela, e descobre o identificador de uma pessoa por uma função
estreita do banco. O login do BFF faz a chamada no primeiro acesso, antes de a sessão existir:
se o registro falhar, não há sessão.

As memberships também já existem como dado: uma linha por organização e pessoa, chave
`(tenant_id, identity_id)`, papel `OWNER`, `ADMIN`, `MANAGER`, `MEMBER` ou `VIEWER` e estado
`ACTIVE` ou `REVOKED`. O papel em uma organização não vale em outra, e membership revogada não
concede nada. A tabela é isolada por Row-Level Security como qualquer tabela de negócio: a
transação de uma organização vê só as memberships dela. A administração de membros (troca de
papel e remoção, com a proteção do último OWNER) é a seção [A equipe](#a-equipe-administrar-membros-sem-perder-o-dono).

A organização é o próprio tenant, identificada pelo mesmo `TenantId` que o isolamento usa, com
nome, slug único e estado. A pessoa lista as suas organizações com o papel em cada uma
(`GET /app/api/v1/organizations`, uma consulta por uma função restrita do banco; revogadas não
aparecem, suspensas aparecem com o estado) e abre uma delas pela rota, autorizada de novo a cada
requisição: não existe "organização atual" guardada no servidor, então duas abas em empresas
diferentes não interferem. Só o OWNER altera o nome, com `ETag`/`If-Match` para que duas pessoas
nunca sobrescrevam uma à outra; o slug não muda
([espaço de trabalho](docs/architecture/ORGANIZATION_WORKSPACE.md)).

<p align="center">
  <a href="docs/architecture/diagrams/rendered/38-organization-concepts.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/38-organization-concepts.dark.svg">
      <img src="docs/architecture/diagrams/rendered/38-organization-concepts.light.svg" width="900" alt="Cinco conceitos separados, todos implementados: a identidade global, na tabela identities; a membership, na tabela memberships, com papel e estado; a organização, que é o tenant, na tabela tenants, isolada por Row-Level Security sobre o próprio identificador; a permissão, matriz papel por ação; e o plano, catálogo FREE e PRO com o período base FREE. A criação de organização pelo usuário liga tudo isso.">
    </picture>
  </a>
</p>

### O primeiro fluxo de negócio: criar a organização

Uma pessoa entra pelo login do BFF e cria a sua empresa com um único pedido. Numa transação, com um
identificador gerado no servidor, o Nexus grava o registro de idempotência, a organização, a pessoa
como OWNER, o plano FREE com o consumo zerado e o evento de auditoria. Falhou qualquer passo, nada
fica. Clique duplo, timeout ou resposta perdida devolvem a mesma organização; a mesma chave com outro
conteúdo é `409`. A partir daí, cada pedido chega à empresa pelo resolvedor de tenant, como OWNER.
Demonstrado em laboratório com Keycloak real e duas pessoas sintéticas (`scripts/onboarding-demo.sh`).

### Projetos dentro do limite do plano

Dentro da organização, OWNER, ADMIN e MANAGER criam projetos. Cada organização tem o seu limite de
projetos ativos, lido do catálogo de planos (FREE 5, PRO 50), e o limite vale mesmo com várias
pessoas criando ao mesmo tempo: a transação trava a linha de consumo da organização, decide o plano
vigente, reconfere o papel de quem cria, grava o projeto com o responsável e o evento de auditoria.
No limite, a resposta é `409 entitlements.quota_exceeded`; qualquer falha desfaz tudo, inclusive a
vaga. Vinte criações simultâneas para cinco vagas criam exatamente cinco. Demonstrado com Keycloak
real (`scripts/project-quota-demo.sh`): Empresa A preenche as cinco vagas e tem a sexta recusada,
Empresa B mantém a sua quota e não alcança A ([criação de projetos](docs/architecture/PROJECTS.md)).

Depois de criados, cada pessoa encontra só os projetos que pode ler: a diretoria vê todos, o gestor e
a equipe veem aqueles em que estão atribuídos, e um projeto alheio responde como inexistente. Quem
edita parte da versão que leu (`ETag`); se alguém mudou antes, a edição recebe `412`, nada é
sobrescrito, e a pessoa relê e repete. Demonstrado com Keycloak real
(`scripts/project-workspace-demo.sh`, [consulta e alteração](docs/architecture/PROJECT_ACCESS.md)).

São dois caminhos diferentes, de propósito. **Criar** uma organização é o único fluxo que abre um
contexto de organização sem membership prévia: o módulo `access` gera o identificador no servidor e
abre uma única transação para ele, sem aceitar identificador do cliente, de modo que não serve para
entrar em organização existente. **Usar** uma organização existente passa sempre pelo resolvedor:
membership ativa, organização ativa, papel, matriz de permissões e Row-Level Security (visão 36,
acima).

<p align="center">
  <a href="docs/architecture/diagrams/rendered/39-organization-onboarding.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/39-organization-onboarding.dark.svg">
      <img src="docs/architecture/diagrams/rendered/39-organization-onboarding.light.svg" width="560" alt="Do login à organização criada: login no BFF, POST com CSRF e Idempotency-Key, caso de uso, transação de uma organização nova com identificador gerado no servidor e, dentro dela, registro de idempotência, organização, OWNER, plano FREE e consumo, e auditoria por último. Chave repetida devolve a mesma resposta, falha desfaz tudo, e depois o acesso passa pelo resolvedor de tenant.">
    </picture>
  </a>
</p>

Para aprofundar: [provisionamento: contrato, transação, idempotência e concorrência](docs/architecture/ORGANIZATION_PROVISIONING.md).

Antes de abrir uma transação, o sistema também precisa descobrir as memberships ativas da pessoa,
uma pergunta que atravessa empresas. A resposta vem de uma função estreita do banco,
`lookup.memberships_of_principal`, nunca de uma leitura aberta: devolve só organização, papel e
estado da organização das memberships ativas. Qualquer função nova, coluna a mais ou privilégio
fora do declarado reprova o build.
Aprofundar: [identidade global](docs/architecture/GLOBAL_IDENTITY.md)
· [memberships](docs/architecture/MEMBERSHIPS.md)
· [organização](docs/architecture/ORGANIZATION.md)
· [lookup restrito](docs/architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md)

#### Da requisição aos dados da organização

Uma requisição que nomeia uma organização (`/app/api/v1/organizations/{tenantId}/…`) traz só um
**pedido**. O resolvedor de tenant lê a pessoa da sessão do servidor, nunca de cabeçalho, query ou
corpo, e pergunta ao banco, numa única consulta, se ela tem membership ativa naquela organização
agora. Com membership ativa em organização ativa, entrega o contexto e o papel; o
`TenantTransactionRunner` liga a organização à transação e o RLS mostra só as linhas dela. Sem
vínculo, vínculo revogado, organização inexistente ou de outra empresa, a resposta é a mesma:
`404`. Membro de organização suspensa recebe `403` com código próprio; banco fora do ar, `503`,
nunca um acesso. Nada fica em cache: uma revogação vale na requisição seguinte.

Com o contexto em mãos, a **matriz de permissões** responde se o papel daquela pessoa, naquela
organização, permite a ação. É uma tabela única no código: 25 ações, cinco papéis, cada célula
escrita explicitamente, sem hierarquia de papéis. O OWNER contrata o plano e altera configurações;
o ADMIN administra membros que não são OWNER e lê a auditoria, sem nada financeiro; o MANAGER cuida
dos projetos a que está atribuído; o MEMBER atualiza só as tarefas pelas quais responde; o VIEWER
só lê. Quando a permissão depende do recurso, o caso de uso informa o que verificou no banco e a
matriz decide; sem esse fato, a resposta é negação. Recusa: `403`, com um texto que não cita papel
nem ação. [Matriz completa](docs/architecture/AUTHORIZATION.md#2-matriz-implementada).

<p align="center">
  <a href="docs/architecture/diagrams/rendered/36-restricted-membership-lookup.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/36-restricted-membership-lookup.dark.svg">
      <img src="docs/architecture/diagrams/rendered/36-restricted-membership-lookup.light.svg" width="760" alt="Da requisição aos dados isolados da organização. A pessoa faz login; a sessão do BFF guarda emissor, sujeito e identidade. A requisição nomeia uma organização na rota, que é só um pedido. A borda HTTP lê a pessoa só da sessão e a organização só da rota. O TenantAccessResolver consulta as funções de lookup em uma consulta; sem vínculo, suspensa ou falha viram 404, 403 ou 503; com membership ativa, sai o contexto com o papel, e o TenantTransactionRunner liga a organização à transação, cujas policies de RLS mostram só as linhas dela. A matriz de permissões decide se o papel permite a ação; sem permissão, 403. Os casos de uso de negócio verificam os fatos do recurso e as invariantes.">
    </picture>
  </a>
</p>

Ampliar: [claro](docs/architecture/diagrams/rendered/36-restricted-membership-lookup.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/36-restricted-membership-lookup.dark.svg) ·
[fonte](docs/architecture/diagrams/source/36-restricted-membership-lookup.mmd) ·
aprofundar: [resolução do tenant: fluxo, respostas, consistência e desempenho](docs/architecture/TENANT_ACCESS_RESOLUTION.md),
[autorização por papel: matriz, condições e alternativas](docs/architecture/AUTHORIZATION.md)

### A equipe: administrar membros sem perder o dono

Com a organização criada, quem a administra monta a equipe: lista os membros (OWNER, ADMIN e
MANAGER veem papel, status e datas; o MEMBER vê só quem são os colegas; o VIEWER não lista), troca
papéis e remove pessoas, sempre pela matriz de permissões. O ADMIN administra quem não é OWNER e
nunca concede OWNER. A organização nunca fica sem OWNER: cada alteração trava, numa instrução e em
ordem fixa, as linhas dos OWNERs, de quem age e de quem é alterado, relê tudo sob o lock e grava a
mudança e a auditoria juntas. Duas pessoas tentando sair ao mesmo tempo resultam numa saída e numa
recusa `409`, provado com duas transações concorrentes no PostgreSQL. Quem é removido perde o
acesso na próxima requisição e mantém a identidade e as outras organizações. Demonstrado em
laboratório com Keycloak real (`scripts/member-administration-demo.sh`).

<p align="center">
  <a href="docs/architecture/diagrams/rendered/40-member-administration.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/40-member-administration.dark.svg">
      <img src="docs/architecture/diagrams/rendered/40-member-administration.light.svg" width="560" alt="Administração de membros: PATCH ou DELETE com sessão e CSRF; resolvedor de tenant; papéis que nunca administram recebem 403 antes do banco; na transação, lock ordenado dos OWNERs, do ator e do alvo; ator relido sob lock; matriz com o papel do alvo; regra do último OWNER; escrita e auditoria por último; operação concorrente espera e é recusada se não restaria OWNER; leituras paginadas separadas.">
    </picture>
  </a>
</p>

Detalhes, alternativas e evidências: [administração de membros](docs/architecture/MEMBER_ADMINISTRATION.md).

### 5. Um erro, um formato

Qualquer falha, venha de um controller, de um filtro, do Spring Security ou do próprio container,
sai no mesmo documento `application/problem+json` (RFC 9457), com um `code` estável para quem
integra e um `correlationId` que também está no cabeçalho e nos logs. A resposta nunca traz stack
trace, SQL ou nome de classe.

Resposta real do ambiente local a uma chamada com token inválido (corpo formatado para leitura):

```bash
curl -i http://127.0.0.1:8080/api/v1/projects \
  -H 'Authorization: Bearer not-a-jwt' \
  -H 'X-Correlation-Id: demo-readme-0001'
```

```http
HTTP/1.1 401
X-Correlation-Id: demo-readme-0001
WWW-Authenticate: Bearer error="invalid_token"
Content-Type: application/problem+json

{
  "type": "/problems/unauthenticated",
  "title": "Authentication required",
  "status": 401,
  "detail": "The access token is malformed, expired or not valid for this API.",
  "instance": "/api/v1/projects",
  "code": "auth.invalid_token",
  "correlationId": "demo-readme-0001"
}
```

`/api/v1/projects` não é um endpoint (a leitura de projetos leva a organização na rota):
a requisição é recusada pela cadeia de segurança antes
de chegar a qualquer rota, que é exatamente o caso que o exemplo ilustra.

<p align="center">
  <a href="docs/architecture/diagrams/rendered/33-http-error-contract.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/33-http-error-contract.dark.svg">
      <img src="docs/architecture/diagrams/rendered/33-http-error-contract.light.svg" width="940" alt="Contrato de erros HTTP. Erros do Spring MVC, de filtros, da segurança e do container convergem: os três primeiros chegam ao GlobalProblemHandler, diretamente ou por pontes, e os do container ao ContainerErrorController. Ambos usam a ProblemDetailFactory e o ProblemLogger, que produzem o problema e a linha de log com o mesmo correlation id. As exceções de negócio dos use cases chegam ao mesmo handler. No fim, a ProblemRepresentation decide só o formato: application/problem+json para programas, ou uma página HTML para quem abriu o endereço no navegador.">
    </picture>
  </a>
</p>

Ampliar: [claro](docs/architecture/diagrams/rendered/33-http-error-contract.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/33-http-error-contract.dark.svg) ·
[fonte](docs/architecture/diagrams/source/33-http-error-contract.mmd) ·
aprofundar: [catálogo de erros](docs/api/ERROR_CATALOG.md)

### 6. O pipeline de CI

<details>
<summary>Ver o pipeline: oito jobs do workflow <code>CI</code> e as duas análises do <code>CodeQL</code></summary>

<p align="center">
  <a href="docs/architecture/diagrams/rendered/27-ci-cd-pipeline.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/27-ci-cd-pipeline.dark.svg">
      <img src="docs/architecture/diagrams/rendered/27-ci-cd-pipeline.light.svg" width="780" alt="Pipeline de CI. Gatilhos: pull request, push na main e disparo manual para os workflows CI e CodeQL; agendamento semanal adicional para o CodeQL. Jobs do CI: Naming gate, Backend build and tests, Frontend lint, tests and build, Secret scan com Gitleaks, Pre-push gate self-test, Dependency and configuration scan com Trivy, Infrastructure image scan de PostgreSQL e Keycloak, e Container image, vulnerability scan and smoke test, que depende dos jobs de backend e de frontend e roda também as jornadas de navegador com o Keycloak real. O CodeQL analisa Java e JavaScript. Não há deploy.">
    </picture>
  </a>
</p>

</details>

Ampliar: [claro](docs/architecture/diagrams/rendered/27-ci-cd-pipeline.light.svg) ·
[escuro](docs/architecture/diagrams/rendered/27-ci-cd-pipeline.dark.svg) ·
[fonte](docs/architecture/diagrams/source/27-ci-cd-pipeline.mmd) ·
aprofundar: [estratégia de CI/CD](docs/operations/CI_CD_STRATEGY.md)

### Outras visões disponíveis

| Visão | O que responde | Abrir |
|---|---|---|
| C4: contexto do sistema | Quem usa o Nexus e de quais sistemas externos ele depende | [claro](docs/architecture/diagrams/rendered/02-c4-system-context.light.svg) · [escuro](docs/architecture/diagrams/rendered/02-c4-system-context.dark.svg) |
| C4: componentes | O que há dentro da aplicação: `bootstrap`, os módulos de negócio e `shared` | [claro](docs/architecture/diagrams/rendered/04-c4-component.light.svg) · [escuro](docs/architecture/diagrams/rendered/04-c4-component.dark.svg) |
| Camadas dentro de um módulo | Para onde as dependências podem apontar | [claro](docs/architecture/diagrams/rendered/06-clean-architecture-layers.light.svg) · [escuro](docs/architecture/diagrams/rendered/06-clean-architecture-layers.dark.svg) |
| Topologia de execução | O que o Compose sobe e com quais limites de memória | [claro](docs/architecture/diagrams/rendered/28-deployment-topology.light.svg) · [escuro](docs/architecture/diagrams/rendered/28-deployment-topology.dark.svg) |
| Estratégia de testes | Quais níveis de teste rodam hoje e quais estão planejados | [claro](docs/architecture/diagrams/rendered/29-test-strategy.light.svg) · [escuro](docs/architecture/diagrams/rendered/29-test-strategy.dark.svg) |
| Integração entre sistemas (M2M) | Como um sistema parceiro obtém token com scopes mínimos, como fica preso a uma organização e quais dados pode ler | [claro](docs/architecture/diagrams/rendered/09-machine-to-machine-authentication.light.svg) · [escuro](docs/architecture/diagrams/rendered/09-machine-to-machine-authentication.dark.svg) |
| Login com Keycloak, PKCE e BFF | Como a pessoa entra e por que o token nunca chega ao navegador | [claro](docs/architecture/diagrams/rendered/08-browser-authentication-bff.light.svg) · [escuro](docs/architecture/diagrams/rendered/08-browser-authentication-bff.dark.svg) |
| Modelo de dados implementado | Catorze das vinte e duas tabelas migradas: globais, raiz da organização e tenant-scoped, com chaves e relações | [claro](docs/architecture/diagrams/rendered/17-entity-relationship.light.svg) · [escuro](docs/architecture/diagrams/rendered/17-entity-relationship.dark.svg) |
| Cadeias de segurança HTTP | Como cada tipo de requisição é respondido | [claro](docs/architecture/diagrams/rendered/31-http-security-chains.light.svg) · [escuro](docs/architecture/diagrams/rendered/31-http-security-chains.dark.svg) |
| Roles e privilégios do banco | Quem conecta com qual role e o que cada uma pode | [claro](docs/architecture/diagrams/rendered/32-database-roles-and-privileges.light.svg) · [escuro](docs/architecture/diagrams/rendered/32-database-roles-and-privileges.dark.svg) |

## Executar localmente

Pré-requisitos: Docker com Compose v2 e um shell POSIX (no Windows, Git Bash ou WSL) para os
scripts; JDK 21 apenas para rodar o Gradle fora do container. O Gradle é baixado pelo wrapper.

```bash
scripts/generate-local-env.sh
```

```bash
docker compose up --detach --build --wait
```

```bash
scripts/smoke-test.sh
```

O primeiro comando cria um `.env` local com credenciais aleatórias (nunca versionado). O segundo
sobe PostgreSQL 17 e Keycloak 26, roda o job de migrations e só então inicia a aplicação, com
limites de memória pensados para uma máquina de 4 GB. O terceiro confere as probes de saúde, a negação por padrão, o contrato de erros, as
páginas da interface com sua política de conteúdo, o fluxo
de token contra o Keycloak e o login pelo navegador com a pessoa sintética do realm local (`ana.synthetic`,
senha gerada no `.env`): sessão, CSRF e logout. Para encerrar e apagar os dados locais:

```bash
docker compose down --volumes
```

Com o ambiente no ar, abra `http://localhost:8080/`: a página de entrada leva ao login no Keycloak
(pessoa sintética `ana.synthetic`, senha gerada no `.env`) e, depois dele, ao formulário que cria a
primeira organização. A partir daí a interface alterna entre organizações, convida pessoas,
administra os membros (`/members`), aceita um convite recebido por link, conduz projetos
(`/projects`) com as suas tarefas, mostra o plano e o consumo (`/plan`) e, para quem administra, o
histórico de auditoria (`/audit`) e as configurações (`/settings`).
`GET /actuator/health` responde, a API do navegador (`/app/api/v1`) exige a sessão do login, e a
API de integração (`/api/v1`) exige um token do Keycloak com o scope da rota e um client vinculado
à organização. Os laboratórios em `scripts/` exercitam os mesmos fluxos de ponta a ponta, pela API.
Se algo não subir, comece pelo runbook de
[inicialização do ambiente](docs/operations/runbooks/environment-startup.md).

## Qualidade verificável

| Verificação | Comando | Precisa de Docker |
|---|---|---|
| Gate completo, o mesmo do CI, sem reaproveitar resultado em cache: formatação, unitários, arquitetura, integração, SBOM | `./gradlew clean check --no-build-cache` | Sim |
| Ciclo rápido: unitários e regras de arquitetura | `./gradlew :backend:test` | Não |
| Integração com PostgreSQL real (Testcontainers) | `./gradlew :backend:integrationTest` | Sim |
| Interface: lint (JavaScript, CSS, HTML), testes de módulos e build, em `frontend/` (Node.js 22) | `npm ci && npm run lint && npm test && npm run build` | Não |
| Interface em navegador (Chromium), com o backend simulado, em `frontend/` | `npm run e2e` | Não |
| Nomenclatura | `scripts/check-naming.sh` | Não |
| Gate pré-push: instalar uma vez por clone ([como funciona](docs/operations/PRE_PUSH_GATE.md)) | `scripts/install-git-hooks.sh` | Sim |
| Diagramas em dia com as fontes (precisa de Node 22 e de um Chrome ou Chromium) | `scripts/render-diagrams.sh --check` | Não |

Princípios que valem para qualquer entrega:

- **Isolamento, concorrência e constraints são provados em PostgreSQL real.** Banco em memória não
  é evidência.
- **Nenhuma suíte normal chama provedor externo.** Homologação em sandbox é separada e explícita.
- **Resultado só é afirmado depois de executado.** Os comandos e as saídas reais ficam registrados
  no [checklist](docs/PROJECT_CHECKLIST.md); o que não foi executado aparece lá como pendente.

Os workflows `CI` e `CodeQL` rodam em todo pull request e em push na `main`. A `main` é
protegida: só recebe mudança por pull request, com os oito checks verdes
([regras](docs/operations/CI_CD_STRATEGY.md)). O check do frontend e a análise de JavaScript do
CodeQL rodam em todo pull request e ainda não fazem parte dos obrigatórios.

## Mapa da documentação

| Quero entender | Leia |
|---|---|
| O produto e para quem ele é | [`PRODUCT_VISION.md`](docs/product/PRODUCT_VISION.md), [`PRD.md`](docs/product/PRD.md), [personas](docs/product/PERSONAS.md), [jornadas](docs/product/USER_JOURNEYS.md) |
| Quem pode fazer o quê | [matriz de controle de acesso](docs/product/ACCESS_CONTROL_MATRIX.md), [regras de domínio](docs/product/DOMAIN_RULES.md) |
| Como dois clientes fictícios seriam atendidos | [`docs/fde/`](docs/fde/README.md) |
| A arquitetura | [`ARCHITECTURE.md`](docs/architecture/ARCHITECTURE.md), [diagramas](docs/architecture/diagrams/README.md), [C4](docs/architecture/C4/README.md), [fluxos de sequência](docs/architecture/sequence/README.md) |
| A interface web: arquitetura, Design System, entrega pela aplicação e testes | [interface web](docs/architecture/WEB_FRONTEND.md), [ADR-010](docs/adr/ADR-010-framework-free-frontend.md) |
| As decisões e seus trade-offs | [índice dos ADRs](docs/adr/README.md) |
| Como o isolamento entre organizações funciona | [garantia de isolamento: inventário, cenários e planos](docs/architecture/ISOLATION_ASSURANCE.md), [isolamento com RLS](docs/architecture/TENANT_ROW_LEVEL_SECURITY.md), [contexto de tenant por transação](docs/architecture/TENANT_TRANSACTION_CONTEXT.md), [lookup restrito de memberships](docs/architecture/RESTRICTED_MEMBERSHIP_LOOKUP.md), [identidade global](docs/architecture/GLOBAL_IDENTITY.md), [organização](docs/architecture/ORGANIZATION.md), [ADR-002](docs/adr/ADR-002-shared-database-row-level-security.md), [ADR-013](docs/adr/ADR-013-lookup-function-ownership.md), [fluxo de isolamento](docs/architecture/sequence/tenant-isolation-flow.md), [resolução do tenant](docs/architecture/TENANT_ACCESS_RESOLUTION.md), [autorização por papel](docs/architecture/AUTHORIZATION.md) |
| O contrato de erros da API | [catálogo de erros](docs/api/ERROR_CATALOG.md) |
| Segurança | [`SECURITY.md`](SECURITY.md), [estratégia](docs/security/SECURITY_STRATEGY.md), [cadeias HTTP e CSRF](docs/security/HTTP_SECURITY_CHAINS.md), [modelo de ameaças](docs/security/threat-model/README.md), [campanha adversarial](docs/security/ADVERSARIAL_CAMPAIGN.md), [endurecimento do provedor de identidade](docs/security/IDENTITY_PROVIDER_HARDENING.md), [investigação das funções de lookup](docs/security/investigations/lookup-function-ownership/README.md) |
| Como a qualidade é comprovada | [`TEST_STRATEGY.md`](docs/testing/TEST_STRATEGY.md), [`CI_CD_STRATEGY.md`](docs/operations/CI_CD_STRATEGY.md) |
| O que fazer quando algo falha | [runbooks](docs/operations/runbooks/README.md) |
| Como preparar a conta de testes do PagBank | [passo a passo do sandbox](docs/operations/PAGBANK_SANDBOX.md) |
| Versões, compatibilidade e evidências de build | [`STACK.md`](docs/architecture/STACK.md), [`versions.lock`](versions.lock) |
| O que o blueprint exige e onde está coberto | [`BLUEPRINT_TRACEABILITY.md`](docs/BLUEPRINT_TRACEABILITY.md) |
| Quanto do backend está pronto, o que diverge do blueprint e o que falta antes do frontend | [`BACKEND_AUDIT.md`](docs/BACKEND_AUDIT.md) |
| A ordem de construção e o estado de cada item | [`DELIVERY_PLAN.md`](docs/DELIVERY_PLAN.md), [`PROJECT_CHECKLIST.md`](docs/PROJECT_CHECKLIST.md) |
| As regras de engenharia do projeto | [`CLAUDE.md`](CLAUDE.md), [`.junie/`](.junie/) |

## Stack

| Camada | Escolha | Por quê |
|---|---|---|
| Linguagem e framework | Java 21, Spring Boot 4.1 (MVC, Tomcat, Security) | LTS, ecossistema maduro para segurança e transações |
| Persistência | PostgreSQL 17, Spring JDBC com `JdbcClient`, Liquibase, HikariCP | SQL explícito e controle da conexão, de que o isolamento por tenant depende ([ADR-003](docs/adr/ADR-003-spring-jdbc-over-jpa.md)) |
| Identidade | Keycloak 26 (OIDC, OAuth2) | Autenticação fora da aplicação; autorização continua no backend ([ADR-004](docs/adr/ADR-004-oidc-bff-and-resource-server.md)) |
| Build | Gradle Wrapper com Kotlin DSL, catálogo de versões, dependency locking, Spotless | Build igual na máquina e no CI |
| Testes | JUnit, Testcontainers, ArchUnit; Vitest e Playwright na interface | Banco real nos testes de integração; arquitetura como teste; telas exercitadas em navegador |
| Entrega | Docker, Compose, GitHub Actions, CodeQL, Gitleaks, Trivy | Imagens fixadas por digest; segredos e vulnerabilidades como gate |
| Frontend | HTML, CSS e JavaScript (ES Modules) com Vite 7 e Bootstrap 5.3 | Uma página HTML por tela, sem framework de SPA, servida pela aplicação na mesma origem da API ([ADR-010](docs/adr/ADR-010-framework-free-frontend.md)) |

As versões exatas, os digests das imagens e as evidências de compatibilidade estão em
[`STACK.md`](docs/architecture/STACK.md).

## Capturas de tela

Capturas reais do sistema em execução, com dados sintéticos; este repositório não usa imagem
ilustrativa no lugar de evidência. A origem de cada uma (commit, como foi produzida, data) está na
[política de capturas](docs/assets/screenshots/README.md). Hoje existem a landing page, as primeiras
telas do produto (criação de organização, dashboard, seletor, membros e convites, aceite de convite,
organização suspensa, projetos e tarefas, plano e consumo), a referência do Design System e os estados dos
componentes que conversam com a API; as demais telas entram conforme forem entregues.

As capturas da landing page são da página real, servida pela aplicação. As duas figuras do produto
que aparecem dentro dela (um projeto com suas tarefas e a lista de membros) são ilustrações
desenhadas em HTML e CSS, rotuladas como tal na própria página. As telas de membros, de projetos e
de tarefas existem (capturas abaixo), e as figuras da landing continuam sendo desenhos, que
acompanham a largura da página.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-entry-page.light.png"><img src="docs/assets/screenshots/web-entry-page.light.png" alt="Primeira tela da landing page do Nexus em 1440 px, servida pela aplicação: cabeçalho com a marca, os links Recursos, Colaboração, Segurança, Planos e Perguntas e o botão Entrar; logo abaixo, a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro real é cobrado nesta versão, que a contratação do PRO usa um provedor de pagamento de testes e que os dados devem ser fictícios; título 'Projetos e tarefas da sua empresa em um só lugar', botões Entrar e Conhecer os recursos e a nota de que toda organização começa no plano FREE, com até 5 projetos ativos. Ao lado, a figura de um projeto com quatro tarefas em situações diferentes e o uso de 3 de 5 projetos ativos, com a legenda 'Ilustração com dados de exemplo.'. Abaixo começa a seção Recursos."></a>
      <br><sub>Landing page (1440 px), no ambiente do Compose: o que o visitante vê ao abrir. A faixa no topo avisa que o pagamento é de testes; a figura do projeto é uma ilustração rotulada na página. <a href="docs/assets/screenshots/web-landing-page-full.light.png">Página inteira</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-organization-creation.light.png"><img src="docs/assets/screenshots/web-organization-creation.light.png" alt="Formulário de primeiro acesso em 1440 px, depois do login pelo Keycloak: cabeçalho com a marca, o seletor 'Organizações' e o menu da conta com o nome da pessoa sintética; título 'Crie sua organização' com as boas-vindas; campo 'Nome da organização' preenchido com Agência Lume Digital; campo 'Identificador' com agencia-lume-digital, derivado do nome, e a ajuda de que ele é único na plataforma e não pode ser alterado depois; botão 'Criar organização'; quadro 'O que acontece ao criar': a pessoa passa a ser a proprietária, a organização começa no plano FREE com até 5 projetos ativos, e a criação fica na trilha de auditoria; por fim, a orientação de que quem recebeu um convite não precisa criar outra organização e deve voltar à aba do convite."></a>
      <br><sub>Primeiro acesso, depois do login pelo Keycloak com a pessoa sintética: quem não participa de nenhuma organização chega direto ao formulário de criação.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-dashboard.light.png"><img src="docs/assets/screenshots/web-dashboard.light.png" alt="Dashboard da Agência Lume Digital em 1440 px, visto pela proprietária: navegação da organização com 'Visão geral', marcada, 'Projetos', 'Membros', 'Plano', 'Auditoria' e 'Configurações', o nome da organização e os botões 'Convidar pessoa' e 'Novo projeto'. Quatro números em um cartão: 5 projetos ativos, mais 1 arquivado; 7 tarefas pendentes, a fazer, em andamento ou bloqueadas; 1 tarefa atrasada, com um sinal de atenção; 3 membros ativos. Em 'Andamento das tarefas', '2 de 9 tarefas concluídas', uma barra dividida em quatro partes e a lista com os números: 2 concluídas, 1 bloqueada, 2 em andamento e 4 a fazer; a nota diz que 1 tarefa cancelada fica fora da conta. Em 'Atividades recentes', os oito últimos eventos, como 'Você concluiu uma tarefa' e 'Carla Synthetic editou uma tarefa', com data e hora, e o link 'Ver o histórico completo'. Ao lado, o uso do plano FREE, 5 de 5 projetos ativos, com o que libera uma vaga e o link 'Ver plano e consumo'; o papel Proprietário; e os dados da organização, com a situação Ativa."></a>
      <br><sub>Dashboard da organização, como a proprietária vê: todo número vem do backend. <a href="docs/assets/screenshots/web-organization-overview-mobile.light.png">Em 390 px</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-dashboard-member-view.light.png"><img src="docs/assets/screenshots/web-dashboard-member-view.light.png" alt="O mesmo dashboard visto por Bruno Synthetic, que é Membro, em 1440 px: o texto sob o nome diz 'O andamento dos projetos de que você participa nesta organização.', a navegação tem 'Visão geral', 'Projetos' e 'Plano', sem 'Membros', e o único botão é 'Ver seus projetos'. Os números cobrem só os projetos dele: 2 projetos ativos, com a nota 'De que você participa', 5 tarefas pendentes, nenhuma atrasada, e 3 membros ativos na organização. O andamento mostra 1 de 6 tarefas concluídas. Não há cartão de atividades recentes. O uso do plano, 5 de 5 projetos ativos, é o da organização inteira."></a>
      <br><sub>O mesmo dashboard para quem é Membro: os números cobrem só os projetos de que participa, e a tela diz isso.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-organization-switcher.light.png"><img src="docs/assets/screenshots/web-organization-switcher.light.png" alt="Página de uma organização em 1440 px com o seletor do cabeçalho aberto: sob 'Suas organizações', Agência Lume Digital com o papel Proprietário e a marca de atual, e Vértice Serviços Empresariais com o papel Gestor; abaixo, 'Ver todas as organizações' e 'Nova organização'. Atrás do menu, o dashboard da organização: os números, o andamento das tarefas, o começo das atividades recentes, o uso do plano e o papel da pessoa."></a>
      <br><sub>Seletor de organização. Trocar é seguir um link: a organização da tela vem sempre do endereço, e duas abas trabalham em organizações diferentes sem interferência.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-organization-suspended.light.png"><img src="docs/assets/screenshots/web-organization-suspended.light.png" alt="Página de uma organização suspensa em 1440 px: o seletor do cabeçalho mostra Vértice Serviços Empresariais; no lugar dos dados, um aviso com o título 'Vértice Serviços Empresariais está suspensa', a explicação de que os dados estão preservados mas nada pode ser consultado ou alterado até a reativação, e de que só a equipe que opera o Nexus suspende e reativa; abaixo, o botão 'Ver suas organizações'."></a>
      <br><sub>Organização suspensa por um operador da plataforma: continua visível no seletor e na lista, com explicação e sem acesso aos dados.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-members-and-invitations.light.png"><img src="docs/assets/screenshots/web-members-and-invitations.light.png" alt="Página de membros da Agência Lume Digital em 1440 px, vista pela proprietária: cabeçalho com o seletor da organização e o menu da conta; navegação da organização com 'Visão geral', 'Projetos', 'Membros', esta marcada, 'Plano', 'Auditoria' e 'Configurações'; título 'Membros', o texto 'Quem participa desta organização, com qual papel, e quem foi convidado.' e o botão 'Convidar pessoa'. No cartão 'Pessoas da organização', o filtro com Ativos e Removidos e três pessoas, cada uma com a data em que entrou, o papel e os botões 'Alterar papel' e 'Remover': Bruno Synthetic, Administrador; Carla Synthetic, Gestor; e Ana Synthetic, com a marca 'Você', Proprietário, e 'Sair da organização' no lugar de 'Remover'. No cartão 'Convites', a nota de que o Nexus não envia e-mail, de que o link aparece uma única vez e vale por 7 dias, e quatro convites para endereços sintéticos, cada um com a data de criação e quem criou: um pendente para Membro, com a data e a hora em que vence e o botão 'Revogar'; um revogado para Leitor; e dois aceitos, para Gestor e para Administrador."></a>
      <br><sub>Membros e convites, como a proprietária vê. O que a página oferece segue o papel da pessoa; quem decide cada pedido é a API. <a href="docs/assets/screenshots/web-members-mobile.light.png">Em 390 px</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-invitation-creation.light.png"><img src="docs/assets/screenshots/web-invitation-creation.light.png" alt="Diálogo 'Convidar pessoa' sobre a página de membros de Vértice Serviços Empresariais, em 1440 px: campo 'E-mail da pessoa' preenchido com um endereço sintético e a ajuda de que, para aceitar, a pessoa precisa entrar no Nexus com esse e-mail, já verificado; grupo 'Papel na organização' com os cinco papéis e a descrição de cada um, Gestor escolhido e com o anel de foco; a nota de que o Nexus não envia e-mail e de que no próximo passo o link do convite aparece uma única vez; botões 'Criar convite' e 'Cancelar'."></a>
      <br><sub>Criação de convite: e-mail e papel. O link aparece no passo seguinte, uma única vez; esse passo não é capturado, porque o link carrega o token do convite.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-member-role-change.light.png"><img src="docs/assets/screenshots/web-member-role-change.light.png" alt="Diálogo 'Alterar o papel de Carla Synthetic' sobre a página de membros, em 1440 px: grupo 'Novo papel' com os cinco papéis e a descrição de cada um, Leitor escolhido; quadro 'O que mais muda', que avisa que as tarefas abertas atribuídas a essa pessoa em projetos ativos ficam sem responsável e que voltar a outro papel depois não as devolve; botões 'Salvar papel' e 'Cancelar'."></a>
      <br><sub>Alteração de papel: o que mais muda é dito antes de salvar. Passar alguém a Leitor tira essa pessoa das tarefas abertas em projetos ativos.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-members-manager-view.light.png"><img src="docs/assets/screenshots/web-members-manager-view.light.png" alt="A página de membros da Agência Lume Digital vista por quem é Gestor, em 1440 px: o texto sob o título é 'Quem participa desta organização e com qual papel.' e não há botão 'Convidar pessoa'; o cartão 'Pessoas da organização' lista Carla Synthetic, com a marca 'Você', Gestor, Bruno Synthetic, Administrador, e Ana Synthetic, Proprietário, sem nenhum botão de alteração; o cartão 'Convites' diz que quem é proprietário ou administrador convida novas pessoas e altera papéis e que, com o papel dela, a pessoa consulta a lista de membros."></a>
      <br><sub>A mesma página para quem é Gestor: consulta a lista, sem botões de alteração e sem a lista de convites.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-invitation-acceptance-mobile.light.png"><img src="docs/assets/screenshots/web-invitation-acceptance-mobile.light.png" width="260" alt="Aceite de convite em 390 px, para quem já tem sessão: título 'Aceitar convite'; o texto diz com que conta a pessoa entrou e que, ao aceitar, ela passa a participar da organização que enviou o convite, com o papel definido por quem convidou; a nota diz que o convite vale para o e-mail que o recebeu e só pode ser usado uma vez; botões 'Aceitar convite' e 'Agora não'."></a>
      <br><sub>Convite aberto pelo link, em 390 px. Abrir não aceita nada, e o token fica na parte do endereço que o navegador não envia ao servidor.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-invitation-accepted-mobile.light.png"><img src="docs/assets/screenshots/web-invitation-accepted-mobile.light.png" width="260" alt="Depois do aceite, em 390 px: página de Vértice Serviços Empresariais com a navegação da organização (Visão geral, Projetos, Membros e Plano), o botão 'Novo projeto' e o cartão 'Primeiros passos', '0 de 2 feitos': criar um projeto, com a orientação de pedir para participar se ele já existe, e escrever as primeiras tarefas. Sobre o fim da página, o aviso 'Convite aceito', que diz que a pessoa agora participa de Vértice Serviços Empresariais como Gestor."></a>
      <br><sub>Depois do aceite: a pessoa chega à organização que convidou, com o papel recebido.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-projects-and-plan-usage.light.png"><img src="docs/assets/screenshots/web-projects-and-plan-usage.light.png" alt="Página 'Projetos' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', esta marcada, 'Membros', 'Plano', 'Auditoria' e 'Configurações'; o texto 'Todos os projetos desta organização, dos mais recentes aos mais antigos.' e o botão 'Novo projeto'. No cartão 'Projetos da organização', quatro projetos com nome, descrição, data de criação e situação: Portal do cliente, Campanha de lançamento e Integração com o ERP, ativos, e Site institucional 2026, arquivado. Ao lado, o cartão 'Uso do plano', com o selo 'Plano FREE', a frase '3 de 5 projetos ativos', um medidor preenchido até três quintos e a nota de que restam 2 vagas e de que projetos arquivados não contam no limite, e o link 'Ver plano e consumo'."></a>
      <br><sub>Projetos de uma organização e o uso do plano. O medidor informa; quem decide se cabe mais um projeto é a API. <a href="docs/assets/screenshots/web-projects-mobile.light.png">Em 390 px, no limite do plano</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-project-version-conflict.light.png"><img src="docs/assets/screenshots/web-project-version-conflict.light.png" alt="Diálogo 'Editar projeto' sobre a página do projeto, em 1440 px, depois de um salvamento recusado porque outra pessoa alterou o projeto. No topo, o aviso 'O projeto mudou enquanto você editava', que diz que as alterações ainda não foram salvas. Abaixo, um quadro diz que outra pessoa alterou o mesmo campo, mostra o nome atual, 'Portal de autoatendimento', avisa que salvar de novo substitui a versão atual e oferece o botão 'Usar a versão atual'. O campo 'Nome' continua com o que a pessoa tinha digitado, 'Portal do cliente e de parceiros'. No fim, os botões 'Salvar alterações' e 'Cancelar'."></a>
      <br><sub>Duas pessoas editaram o mesmo projeto. O que foi digitado fica, a versão atual aparece no mesmo diálogo, e só um segundo envio, feito pela pessoa, a substitui.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-project-details.light.png"><img src="docs/assets/screenshots/web-project-details.light.png" alt="Página do projeto Portal do cliente em 1440 px, vista pela proprietária: o caminho de volta para os projetos da organização, o nome, a situação 'Ativo', a data de criação e os botões 'Editar' e 'Arquivar'; o cartão 'Descrição'; a seção 'Tarefas', com o botão 'Nova tarefa', o filtro por responsável, a escolha entre quadro e lista e as cinco colunas do quadro, ainda sem nenhuma tarefa; e o começo do cartão 'Participantes', com o botão 'Adicionar participantes' e as pessoas com a data desde que participam."></a>
      <br><sub>Página de um projeto. <a href="docs/assets/screenshots/web-project-archived-mobile.light.png">Um projeto arquivado, em 390 px</a>: só consulta, sem nenhum botão de alteração.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-project-creation-plan-limit.light.png"><img src="docs/assets/screenshots/web-project-creation-plan-limit.light.png" alt="Diálogo 'Novo projeto' sobre a página de projetos, em 1440 px, depois de uma criação recusada: o aviso 'O plano não tem vaga para outro projeto ativo' diz que nada foi criado, que arquivar um projeto que não esteja mais em uso libera uma vaga, e que o plano PRO permite até 50 projetos ativos, e manda ver em Plano e consumo o que está em vigor e como contratar. O campo 'Nome' continua com 'Central de relatórios'. Atrás do diálogo, a lista de projetos e o cartão de uso do plano com o medidor cheio, em cor de atenção."></a>
      <br><sub>O sexto projeto no plano FREE: a API recusa, e a tela diz o que libera uma vaga. Sobre o PRO, só o proprietário lê.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-project-creation.light.png"><img src="docs/assets/screenshots/web-project-creation.light.png" alt="Diálogo 'Novo projeto' sobre a página de projetos, em 1440 px: campo 'Nome' preenchido com Portal do cliente e com o anel de foco, campo 'Descrição (opcional)' preenchido, a ajuda de cada campo com o limite de caracteres e os botões 'Criar projeto' e 'Cancelar'. No canto, três avisos 'Projeto criado', um de cada projeto criado logo antes."></a>
      <br><sub>Criação de projeto.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-project-participants-addition.light.png"><img src="docs/assets/screenshots/web-project-participants-addition.light.png" alt="Diálogo 'Adicionar participantes a Portal do cliente' sobre a página do projeto, em 1440 px: a explicação de que quem participa passa a ver o projeto e, se não tiver o papel de leitor, pode receber tarefas dele; a confirmação 'Bruno Synthetic agora participa de Portal do cliente.'; a lista de pessoas ativas da organização, com o botão 'Adicionar' para Carla Synthetic e o selo 'Já participa' para Bruno Synthetic e para Ana Synthetic, com a marca 'Você'; e o botão 'Concluir'."></a>
      <br><sub>Participantes: o diálogo continua aberto para adicionar várias pessoas, e cada adição é confirmada nele.</sub>
    </td>
  </tr>
  <tr>
    <td valign="top" colspan="2">
      <a href="docs/assets/screenshots/web-project-history.light.png"><img src="docs/assets/screenshots/web-project-history.light.png" alt="Fim da página do projeto em 1440 px, vista pela proprietária: o cartão 'Participantes' com três pessoas e, abaixo dele, o cartão 'Histórico', com a explicação de que vai do mais antigo ao mais recente e de que as mudanças nas tarefas não aparecem ali. Quatro registros, cada um com ícone, data e hora: 'Você criou o projeto', 'Você adicionou Bruno Synthetic ao projeto', 'Você adicionou Carla Synthetic ao projeto' e 'Carla Synthetic editou o nome ou a descrição'."></a>
      <br><sub>Histórico do projeto: quando foi criado, quem mudou o quê, quem entrou e quem saiu. Só proprietário, administrador e gestor o veem. <a href="docs/assets/screenshots/web-project-history-mobile.light.png">O mesmo histórico, em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td colspan="2" valign="top" align="center">
      <a href="docs/assets/screenshots/web-plan-and-usage.light.png"><img src="docs/assets/screenshots/web-plan-and-usage.light.png" width="720" alt="Página 'Plano e consumo' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', 'Membros', 'Plano', esta marcada, 'Auditoria' e 'Configurações'. No cartão 'Consumo', três números: limite do plano, 5; em uso, 5, na organização inteira; vagas disponíveis, 0, com um sinal de atenção e 'Nenhum projeto novo pode ser criado'; abaixo, o medidor cheio e o aviso de que arquivar um projeto que não esteja mais em uso libera a vaga. Ao lado, 'Plano em vigor': FREE, validade 'Sem prazo'. O cartão 'FREE e PRO' compara os dois numa tabela, com a coluna do FREE marcada 'Em vigor': até 5 e até 50 projetos ativos; sem custo e R$ 49,90; pagamento único, sem renovação automática, no PRO; sem prazo e 30 dias a partir da confirmação do pagamento; e, no fim do período, a volta ao FREE com projetos, dados e histórico preservados. Em seguida, 'Contratação do PRO' diz que o pagamento é único, de R$ 49,90, e que os 30 dias começam na confirmação, com o botão 'Contratar o PRO' e a nota de que nenhum dinheiro real é cobrado nesta versão. Por fim, o cartão 'Pagamentos', visível apenas para o Proprietário, ainda sem nenhum."></a>
      <br><sub>Plano e consumo, com o FREE no limite. O Proprietário contrata o PRO a partir daqui. <a href="docs/assets/screenshots/web-plan-mobile.light.png">Para quem é Membro, em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-checkout-purchase.light.png"><img src="docs/assets/screenshots/web-checkout-purchase.light.png" alt="Página 'Contratar o PRO' da Agência Lume Digital em 1440 px, vista pela proprietária: o caminho de volta para Plano e consumo, o título e a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro se move e pede que não se informem dados verdadeiros. No cartão 'Pagamento', os meios que o provedor simulado oferece, Pix, este marcado, cartão de débito e cartão de crédito, cada um com uma frase; o campo 'CPF ou CNPJ de quem paga', vazio, com a explicação de que o Nexus não guarda o dado e um exemplo fictício para usar; o botão 'Gerar Pix de R$ 49,90'; e o aviso de que sair da página não cancela a cobrança. Ao lado, o 'Resumo': organização, plano, período de 30 dias a partir da confirmação, cobrança única e o total de R$ 49,90."></a>
      <br><sub>Contratação do PRO no ambiente de demonstração: o que se compra, quanto custa e com que meio. Nenhum dinheiro se move.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-checkout-credit-card.light.png"><img src="docs/assets/screenshots/web-checkout-credit-card.light.png" alt="A mesma página com o cartão de crédito escolhido, em 1440 px, na aplicação configurada para o PagBank: a faixa 'Ambiente de testes do PagBank' pede que não se use um cartão verdadeiro. Os meios são Pix e cartão de crédito. Abaixo, 'Dados do cartão', com os campos vazios: número, validade, código de segurança e nome impresso; a frase de que o cartão é cifrado neste navegador e de que o Nexus não recebe nem guarda o número; o campo 'CPF ou CNPJ de quem paga'; e o botão 'Pagar R$ 49,90 com cartão de crédito'."></a>
      <br><sub>Cartão de crédito, com um servidor local no lugar do PagBank. O cartão é cifrado no navegador. Não é homologação: nada chegou ao PagBank.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-checkout-pix.light.png"><img src="docs/assets/screenshots/web-checkout-pix.light.png" alt="A mesma página depois de gerar o Pix, em 1440 px: o cartão 'Aguardando o pagamento' diz que, neste ambiente, o resultado é definido pelo provedor de testes e que a página se atualiza sozinha. O QR Code tem a legenda 'Demonstração: não pode ser pago.'; ao lado, 'Pix Copia e Cola' com um código que começa por 'PIX SIMULADO - SEM VALOR', o botão 'Copiar código' e o prazo, com a hora e a contagem de 30 minutos. Abaixo, plano, valor, meio, data e código da cobrança, os botões 'Verificar agora' e 'Voltar a Plano e consumo', e o quadro 'Quer pagar de outra forma?', que explica por que outro meio só é liberado depois de cerca de 32 minutos."></a>
      <br><sub>Pix simulado à espera do pagamento: QR Code, copia e cola e prazo. Recarregar a página volta a esta cobrança. <a href="docs/assets/screenshots/web-checkout-pix-mobile.light.png">Em 390 px</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-checkout-confirmed.light.png"><img src="docs/assets/screenshots/web-checkout-confirmed.light.png" alt="A mesma página depois da confirmação, em 1440 px: o cartão 'Pagamento confirmado', com um sinal verde, diz até quando o PRO está em vigor, e o QR Code não está mais na tela. Abaixo, plano, valor de R$ 49,90, meio, data e código da cobrança, e os botões 'Ver plano e consumo' e 'Ir para projetos'."></a>
      <br><sub>"Pagamento confirmado" só aparece quando a API diz que foi confirmado.</sub>
    </td>
  </tr>
  <tr>
    <td colspan="2" valign="top" align="center">
      <a href="docs/assets/screenshots/web-plan-pro-and-payments.light.png"><img src="docs/assets/screenshots/web-plan-pro-and-payments.light.png" width="720" alt="Página 'Plano e consumo' depois da contratação, em 1440 px: limite de 50 projetos ativos, 5 em uso e 45 vagas; 'Plano em vigor' com PRO, as datas de início e de fim e a nota de que não há renovação automática; a tabela com a coluna do PRO marcada 'Em vigor'; o texto de que uma nova contratação só é possível depois do fim do período; e, no cartão 'Pagamentos', uma linha: PRO por 30 dias, R$ 49,90, Pix, com as datas da contratação e da confirmação e o selo 'Pago'."></a>
      <br><sub>O PRO em vigor e o histórico de pagamentos, depois da contratação acima.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-audit-trail.light.png"><img src="docs/assets/screenshots/web-audit-trail.light.png" alt="Página 'Auditoria' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', 'Membros', 'Plano', 'Auditoria', esta marcada, e 'Configurações'; o texto 'O que foi feito nesta organização, por quem e quando. A aplicação não altera nem apaga nenhum registro.'. No cartão 'Histórico', a nota de que só proprietários e administradores veem, de que os nomes das pessoas são os atuais e de que projetos, tarefas e convites aparecem pelo final do identificador; os filtros 'Recurso', 'Ação', 'De' e 'Até', com os botões 'Filtrar' e 'Limpar filtros'; e os cinco primeiros eventos: 'Você concluiu uma tarefa', 'Você mudou a situação de uma tarefa' e três vezes 'Você criou uma tarefa', cada um com data, hora, o final do identificador e o link 'Histórico desta tarefa'."></a>
      <br><sub>Auditoria: quem fez o quê e quando, com filtros por recurso, ação e período. <a href="docs/assets/screenshots/web-audit-project-history-mobile.light.png">O histórico de um só projeto, em 390 px</a>.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-organization-settings.light.png"><img src="docs/assets/screenshots/web-organization-settings.light.png" alt="Página 'Configurações' da Agência Lume Digital em 1440 px, vista pela proprietária: na navegação da organização, 'Configurações' marcada. No cartão 'Dados da organização', o botão 'Alterar nome' e os dados: nome, identificador agencia-lume-digital, situação Ativa, papel Proprietário e o código para integrações. Ao lado, a nota 'O que pode mudar': só quem é proprietário altera o nome, e a mudança fica registrada na auditoria; o identificador não muda; e só a equipe que opera o Nexus suspende ou reativa uma organização."></a>
      <br><sub>Configurações: os dados da organização. Só quem é Proprietário altera o nome.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-tasks-board.light.png"><img src="docs/assets/screenshots/web-tasks-board.light.png" alt="Seção 'Tarefas' da página de um projeto em 1440 px, vista pela proprietária, no quadro: o botão 'Nova tarefa', o filtro 'Responsável' em 'Todos os responsáveis' e a escolha entre 'Quadro', marcado, e 'Lista'. Cinco colunas, cada uma com o número de tarefas: A fazer, 2; Em andamento, 2; Bloqueadas, 1; Concluídas, 1; Canceladas, 1. Cada cartão traz o título, o prazo, quando há, o responsável ou 'Sem responsável' e um botão com o passo mais comum: Iniciar, Concluir, Retomar ou Reabrir; a tarefa cancelada não tem botão. 'Aprovar o orçamento de mídia', em andamento e com prazo em 27 de dezembro de 2026, tem a marca 'Atrasada'. Abaixo começa o cartão 'Participantes'."></a>
      <br><sub>Tarefas de um projeto em quadro. O cartão oferece o passo mais comum; as outras mudanças ficam no diálogo da tarefa, e arrastar é um extra para o mouse.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-tasks-list.light.png"><img src="docs/assets/screenshots/web-tasks-list.light.png" alt="A mesma seção em 1440 px, na lista: os filtros 'Responsável' e 'Situação' e a escolha entre 'Quadro' e 'Lista', esta marcada. As mesmas sete tarefas, uma por linha, com o título, o prazo, quando há, o responsável ou 'Sem responsável', a situação em um selo e o mesmo botão que o cartão do quadro oferece; a cancelada não tem botão. 'Aprovar o orçamento de mídia' tem a marca 'Atrasada' ao lado do prazo."></a>
      <br><sub>As mesmas tarefas em lista, com os mesmos botões. A vista e os filtros ficam no endereço: recarregar ou compartilhar o link mantém a escolha.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-task-details.light.png"><img src="docs/assets/screenshots/web-task-details.light.png" alt="Diálogo de uma tarefa, 'Aprovar o orçamento de mídia', sobre o quadro, em 1440 px: situação 'Em andamento' com a marca 'Atrasada', responsável Carla Synthetic, prazo em 27 de dezembro de 2026, quando e por quem foi criada, quando foi atualizada e a frase 'Esta tarefa não tem descrição.'. Sob 'Mudar a situação', os botões 'Concluir', 'Bloquear', 'Voltar para A fazer' e 'Cancelar tarefa'; separado deles, o botão 'Editar tarefa'."></a>
      <br><sub>Uma tarefa: só aparecem as mudanças que o ciclo de vida permite a partir da situação atual.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-task-creation.light.png"><img src="docs/assets/screenshots/web-task-creation.light.png" alt="Diálogo 'Nova tarefa' sobre a página do projeto, em 1440 px: campo 'Título' preenchido com Produzir as peças para redes sociais e com o anel de foco, campo 'Descrição (opcional)' preenchido, campo 'Responsável' com Bruno Synthetic e a ajuda de que podem receber tarefas os participantes do projeto, menos quem tem o papel de leitor, e campo 'Prazo (opcional)' com 05/01/2027 e a ajuda de que é o último dia para concluir e de que não há lembrete automático; botões 'Criar tarefa' e 'Cancelar'."></a>
      <br><sub>Criação de tarefa: responsável e prazo são opcionais.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-task-version-conflict.light.png"><img src="docs/assets/screenshots/web-task-version-conflict.light.png" alt="Diálogo 'Editar tarefa' sobre o quadro, em 1440 px, depois de um salvamento recusado porque outra pessoa alterou a tarefa. No topo, o aviso 'A tarefa mudou enquanto você editava', que diz que as alterações ainda não foram salvas. Abaixo, um quadro diz que outra pessoa alterou o mesmo e que o que foi escrito continua nos campos, mostra o prazo atual, 1 de janeiro de 2027, avisa que salvar de novo substitui a versão atual e oferece o botão 'Usar a versão atual'. Seguem os campos 'Título', 'Descrição' e 'Responsável'; o campo 'Prazo' começa no fim da área visível."></a>
      <br><sub>Duas pessoas mudaram o prazo da mesma tarefa: o mesmo tratamento do projeto, com a versão atual no próprio diálogo.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-tasks-mobile.light.png"><img src="docs/assets/screenshots/web-tasks-mobile.light.png" width="260" alt="Tarefas de um projeto em 390 px, vistas por Bruno Synthetic, que é Membro: o filtro 'Responsável' em 'Minhas tarefas', o filtro 'Situação', a lista marcada e a nota de que, com o papel de membro, a pessoa muda a situação das tarefas atribuídas a ela e as demais alterações ficam com quem administra o projeto. Três tarefas atribuídas a ele, uma abaixo da outra, com prazo, situação e o botão do próximo passo: Iniciar, Concluir e Reabrir. Não há botão 'Nova tarefa'."></a>
      <br><sub>Quem é Membro, no telefone: as próprias tarefas, e só a situação delas para mudar.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-error-page-unavailable.light.png"><img src="docs/assets/screenshots/web-error-page-unavailable.light.png" alt="Página 'O Nexus não conseguiu atender agora' em 1440 px: cabeçalho só com a marca; no centro, um ícone de nuvem cortada, o título, a explicação de que o serviço está indisponível ou recebeu pedidos demais em pouco tempo e que é preciso aguardar alguns instantes e atualizar a página, o pedido de informar o código de suporte a quem administra o serviço se o problema continuar, o botão 'Ir para o início' e, abaixo, o código de suporte."></a>
      <br><sub>Quando a aplicação não pode atender, quem navega recebe uma página, e não JSON, com o mesmo status e um código que localiza a ocorrência no log. <a href="docs/assets/screenshots/web-error-page-not-found.light.png">Um endereço que não existe</a>.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-error-page-sign-in-failed-mobile.light.png"><img src="docs/assets/screenshots/web-error-page-sign-in-failed-mobile.light.png" width="260" alt="Página 'Não foi possível concluir a entrada' em 390 px: cabeçalho só com a marca; o ícone de entrada, o título, as situações em que isso acontece (pedido de entrada expirado, cancelado ou já usado, sessão anterior terminada, serviço de entrada indisponível), o pedido de informar o código de suporte se o problema continuar, os botões 'Entrar novamente' e 'Ir para o início' e o código de suporte em duas linhas."></a>
      <br><sub>Um login que não terminou, em 390 px: as causas comuns, sem dizer qual foi, e um login novo.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-design-system-components.light.png"><img src="docs/assets/screenshots/web-design-system-components.light.png" alt="Referência do Design System do Nexus: botões em todas as variações e estados, campos de formulário com validação de erro e de sucesso, badges de situação de tarefa, avatares, os quatro tipos de alerta e uma tabela de tarefas com trilha de navegação e paginação."></a>
      <br><sub>Referência do Design System (ferramenta de desenvolvimento; os dados mostrados são fictícios).</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-entry-page-mobile.light.png"><img src="docs/assets/screenshots/web-entry-page-mobile.light.png" width="260" alt="Primeira tela da landing page em 390 px de largura: o cabeçalho fica só com a marca e o botão Entrar, a faixa 'Ambiente de demonstração' ocupa três linhas acima do título, o título e o texto passam a uma coluna sem rolagem horizontal, os botões Entrar e Conhecer os recursos ocupam a largura da tela e, abaixo deles, começa a figura do projeto."></a>
      <br><sub>A landing page em 390 px, ao abrir.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-session-ended.light.png"><img src="docs/assets/screenshots/web-session-ended.light.png" alt="Aviso de sessão encerrada sobre a página de referência, em 1440 px: título 'Sua sessão terminou', a explicação de que entrar em uma nova aba preserva o que foi feito na página, e os botões 'Ir para a página de entrada' e 'Entrar em nova aba'."></a>
      <br><sub>Sessão encerrada no meio do trabalho: entrar em outra aba preserva a página (resposta simulada, na referência do Design System).</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="docs/assets/screenshots/web-session-ended-inside-dialog-mobile.light.png"><img src="docs/assets/screenshots/web-session-ended-inside-dialog-mobile.light.png" width="260" alt="O aviso de sessão encerrada em 390 px, desenhado dentro de um diálogo 'Novo projeto' que já estava aberto: o campo 'Nome do projeto' continua preenchido logo abaixo do aviso."></a>
      <br><sub>O mesmo aviso dentro de um diálogo já aberto, em 390 px: o que foi digitado continua à vista.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-landing-collaboration.light.png"><img src="docs/assets/screenshots/web-landing-collaboration.light.png" alt="Seção Colaboração da landing page em 1440 px: três passos numerados (criação da organização; convite por link, que aparece uma única vez e vale por 7 dias; aceite pela pessoa convidada), a figura da lista de membros com os cinco papéis e um convite pendente, com a legenda 'Ilustração com dados de exemplo.', e a tabela do que cada papel pode fazer: Proprietário, Administrador, Gestor, Membro e Leitor."></a>
      <br><sub>Landing page, seção Colaboração: convite por link e os cinco papéis, como o backend os aplica. A figura é uma ilustração rotulada; a tela real de membros está nas capturas acima.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="docs/assets/screenshots/web-landing-plans.light.png"><img src="docs/assets/screenshots/web-landing-plans.light.png" alt="Seção Planos da landing page em 1440 px: dois cartões lado a lado. FREE, sem custo, até 5 projetos ativos, sem prazo de validade. PRO, R$ 49,90 por 30 dias em pagamento único, até 50 projetos ativos, sem renovação automática, com o selo 'Contratação em ambiente de testes'. Abaixo dos cartões, a nota de que o valor do PRO é o definido para a homologação do produto e de que nenhum dinheiro real é cobrado nesta versão."></a>
      <br><sub>Landing page, seção Planos: o PRO aparece com o limite e o preço aprovados para a homologação, e com o aviso de que a contratação é em ambiente de testes.</sub>
    </td>
  </tr>
</table>

## Avisos

- As empresas citadas na documentação (Agência Lume Digital e Vértice Serviços Empresariais) são
  **fictícias** e todos os dados são sintéticos.
- Metas de performance, métricas de produto e projeções financeiras presentes na documentação são
  **hipóteses**, não resultados.
- Nenhuma cobrança real é realizada: o provedor padrão do ambiente local é simulado, e a integração
  com o PagBank só aceita o ambiente de testes dele.
- O projeto não declara conformidade com PCI DSS, LGPD ou qualquer outra norma.
