# Plano incremental de entrega

> **Summary (EN):** Capability-by-capability delivery plan with microtasks, dependencies and the
> proposed pull-request sequence. Dates are indicative targets, not commitments; quality gates
> take precedence.

Status e evidências de cada microtarefa ficam em [`PROJECT_CHECKLIST.md`](PROJECT_CHECKLIST.md).
Este documento define **ordem, dependências e recorte de PRs**.

## 1. Capacidades e códigos

| Código | Capacidade | Prioridade |
|---|---|---|
| `GOV` | Governance & Discovery | P0 |
| `FND` | Engineering Foundation | P0 |
| `API` | REST Standards & Contracts | P0 |
| `IAM` | Identity and Access Management | P0 |
| `ISO` | Tenant Isolation | P0 |
| `ORG` | Organizations & Tenant Provisioning | P0 |
| `ACC` | Memberships, Roles & Invitations | P0 |
| `ENT` | Plans, Subscriptions & Quotas | P0 |
| `PRJ` | Project Management | P0 |
| `TSK` | Task Management | P0 |
| `AUD` | Audit Trail | P0 |
| `WEB` | Web Frontend | P0 |
| `PAY` | Payment Processing | P0 |
| `OBS` | Observability & Operations | P0 (essencial) / P1 (ampliada) |
| `SEC` | Security & Threat Modeling | P0 |
| `VAL` | Homologation, Performance & Recovery | P0 |
| `CCH` | Read Optimization with Redis | P1 |
| `MSG` | Transactional Outbox & Messaging | P1 |
| `IMP` | CSV Import | P1 |
| `WHK` | Integration Webhooks | P1 |
| `FLG` | Feature Flags | P1 |
| `ENX` | Enterprise Evolutions | P2 |
| `DOC` | Product & Customer Delivery Documentation | P0 |
| `REL` | Release & Portfolio | P0 |

## 2. Grafo de dependências entre capacidades

```mermaid
flowchart TD
    GOV --> FND
    FND --> API
    FND --> IAM
    FND --> ISO
    API --> ORG
    IAM --> ISO
    ISO --> ORG
    ISO --> AUD
    ORG --> ACC
    AUD --> ORG
    ORG --> ENT
    ACC --> PRJ
    ENT --> PRJ
    PRJ --> TSK
    ENT --> PAY
    ACC --> PAY
    FND --> WEB
    IAM --> WEB
    TSK --> WEB
    PAY --> WEB
    FND --> OBS
    WEB --> VAL
    PAY --> VAL
    OBS --> VAL
    SEC --> VAL
    VAL --> REL
    VAL --> MSG
    MSG --> IMP
    MSG --> WHK
    VAL --> CCH
    VAL --> FLG
    REL --> ENX
```

`SEC` e `DOC` acompanham todas as capacidades; aparecem no grafo apenas onde são gate.

### 2.1 Identidade, isolamento e organizações no nível das microtarefas

Revisado em 2026-12-21. O grafo por capacidade não tinha ciclo, mas as microtarefas tinham:
`ORG-02` dependia de `ISO-06`, que depende da função de memberships do `ISO-03`, que dependia da
tabela `memberships`, prevista dentro do `ORG-02`. O ciclo vinha do agrupamento, não do problema:

- **`ORG-02` não precisa do `ISO-06`.** A primeira organização é criada pela identidade
  autenticada, sem membership prévia: não há tenant existente a resolver. O `OWNER` inicial é a
  identidade da sessão, e a transação define como contexto o tenant que está nascendo. Isso não dá
  acesso a nenhuma organização preexistente; o `ISO-06` continua obrigatório para toda operação
  posterior sobre uma organização (`ORG-03` em diante).
- **A tabela `memberships` e a função de produção saem do `ORG-02`** para uma microtarefa própria,
  `ORG-06`, que conclui o critério pendente do `ISO-03`.

```mermaid
flowchart LR
  IAM04["IAM-04 identidade<br/>(concluída)"]
  ISO02["ISO-02 RLS<br/>(concluída)"]
  ISO03i["ISO-03 infraestrutura de lookup<br/>(em main)"]
  GOV24["GOV-24 decidida<br/>(ADR-014)"]
  ORG01["ORG-01 organização<br/>(tenants, em main)"]
  ORG06["ORG-06 memberships<br/>+ função de produção (em main)"]
  ISO06["ISO-06 Tenant Resolver<br/>(em main)"]
  AUD01["AUD-01 auditoria<br/>(em main)"]
  ENT01["ENT-01 planos, assinatura, consumo<br/>(em main)"]
  ORG02["ORG-02 provisionamento atômico<br/>(em main)"]
  ORG05["ORG-05 concorrência e rollback"]
  ISO05["ISO-05 suíte adversarial"]
  ACC02["ACC-02 gestão de membros"]
  ORG03["ORG-03 consultas e configurações"]
  ISO02 --> ORG01
  ORG01 --> ORG06
  IAM04 --> ORG06
  ISO03i --> ORG06
  ORG06 --> ISO06
  IAM04 --> ISO06
  ORG01 --> ORG02
  ORG06 --> ORG02
  AUD01 --> ORG02
  ENT01 --> ORG02
  GOV24 --> ORG02
  GOV24 --> ENT01
  ORG02 --> ORG05
  ORG02 --> ISO05
  ORG02 --> ACC02
  ISO06 --> ORG03
  ACC02 --> ORG03
```

O provisionamento (`ORG-02`) mantém a atomicidade contratada: idempotência, organização, `OWNER`,
assinatura `FREE`, consumo inicial e auditoria numa única transação com o contexto do tenant
novo; qualquer falha desfaz tudo ([sequência](architecture/sequence/tenant-provisioning.md),
[ADR-014](adr/ADR-014-runtime-access-to-planned-global-tables.md)).

## 3. Sequência proposta de pull requests

Cada linha é uma PR pequena, de escopo único, entregue no formato de
[`.junie/guidelines_code_review.md`](../.junie/guidelines_code_review.md). O título segue
Conventional Commits.

### 3.1 Governance & Discovery

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 1 | `docs: establish product discovery, governance and architecture baseline` | GOV-06 a GOV-10 | — |

`GOV-01` (conciliação com o Blueprint v3.1) foi concluída em 2026-12-20
([rastreabilidade](BLUEPRINT_TRACEABILITY.md)). Decisões que ainda condicionam as PRs seguintes:
`GOV-02` e `GOV-03` (o bootstrap adotou os valores recomendados, sujeitos a confirmação),
`GOV-04` e `GOV-05` (ver checklist). `GOV-15` (estado da organização e da assinatura), `GOV-16`
(escopo dos papéis), `GOV-19` (dados do pagador) e `GOV-20` (política de conteúdo do checkout)
foram decididas em 2026-12-20 e deixaram de condicionar as PRs; o registro está em
[rastreabilidade](BLUEPRINT_TRACEABILITY.md), seção 3.

### 3.2 Engineering Foundation

O Blueprint v3.1 define o primeiro PR de código como um **bootstrap auditável**: wrapper,
catálogo, lockfiles, Compose, teste de contexto e integração real mínima, com a matriz de
compatibilidade e o ADR-000 publicados e o build executando antes de existir domínio. Para
atendê-lo, as linhas 2 a 7 formam um único bloco de fundação, entregue em conjunto e sem código
de domínio entre elas; o recorte efetivo em PRs e a evidência de execução ficam registrados no
checklist. A PR 1 (documentação) permanece separada por instrução do responsável pelo projeto.

Layout do build: raiz do Gradle na raiz do repositório (`settings.gradle.kts`, `gradlew`,
`gradle/libs.versions.toml`), com um único projeto `backend`. As fronteiras entre módulos são
pacotes verificados por ArchUnit (ADR-001). O BOM do Spring Boot é consumido com `platform(...)`
nativo do Gradle, sem o plugin `io.spring.dependency-management`.

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 2 | `build: bootstrap gradle wrapper, version catalog and dependency locking` | FND-01, FND-07 | 1, GOV-02, GOV-03 |
| 3 | `feat(bootstrap): add minimal spring boot application with health endpoints` | FND-02, OBS-01 | 2 |
| 4 | `test(architecture): enforce module and layer boundaries with archunit` | FND-03 | 3 |
| 5 | `feat(database): provision postgres roles and liquibase baseline` | FND-04 | 3 |
| 6 | `build(docker): add multi-stage image and core compose services` | FND-06 | 5 |
| 7 | `ci: add pull request pipeline with build, tests and security scanners` | FND-08, FND-09 | 4, 5 |

**Estado em 2026-12-20.** As linhas 2 a 7 foram implementadas como um bloco único, em commits
separáveis por assunto (build, aplicação e testes, containers, CI), sem código de domínio. Para
cumprir a exigência de demonstrar Keycloak e Spring Security em execução, o bloco adiantou o
mínimo de duas linhas da seção 3.3: o realm de desenvolvimento com dois clients (parte de
`IAM-01`, linha 9) e a validação de assinatura, expiração, emissor e audiência em `/api/v1/**`
(parte de `IAM-03`, linha 11). Scopes, usuários sintéticos, sessão de navegador e vínculo com
tenant continuam nas linhas originais. O pipeline (linha 7) foi conferido em execuções reais,
inclusive pelo gatilho de Pull Request contra `main`, criada a partir do commit documental
(`GOV-18`). Os gates são obrigatórios desde 2026-12-26: o ruleset da `main` exige PR e os
oito checks (`EXT-06`).

### 3.3 REST Standards, Identity e Tenant Isolation

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 8 | `feat(api): standardize problem details and correlation id` | API-01 | 3 |
| 9 | `feat(security): add reproducible keycloak development realm` | IAM-01 | 6 |
| 10 | `feat(security): authenticate browser sessions through the bff` | IAM-02 | 8, 9 |
| 11 | `feat(security): validate bearer tokens for the integration api` | IAM-03 | 8, 9 |
| 12 | `test(security): cover session, csrf and jwt negative scenarios` | IAM-06 | 10, 11 |
| 13 | `feat(security): bind tenant context to database transactions` | ISO-01 | 5 |
| 14 | `feat(security): enforce tenant isolation with postgresql rls` | ISO-02, ISO-03, ISO-04 | 13 |
| 15 | `feat(security): register identities and resolve authorized tenants` | IAM-04 (entregue); ISO-06 depois do `ORG-06` (seção 2.1) | 10, 14 |

### 3.4 Organizations, Access, Audit e Entitlements

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 16 | `feat(audit): add append-only audit trail` | AUD-01 | 14 |
| 17 | `feat(entitlements): add plan catalog, subscriptions and usage` | ENT-01 | 14 |
| 18 | `feat(organizations): introduce organization aggregate and tenant persistence` | ORG-01 | 14 |
| 18a | `feat(organizations): persist memberships and resolve them before the tenant context` | ORG-06, conclui o ISO-03 | 18 |
| 18b | `feat(security): resolve the authorized tenant of every request` | ISO-06 | 18a |
| 18c | `feat(organizations): implement atomic tenant provisioning` | ORG-02, ORG-05 | 16, 17, 18a |
| 19 | `test(security): add adversarial tenant isolation suite` | ISO-05 | 18 |
| 20 | `feat(access): centralize permission matrix` | ACC-01 | 15 |
| 21 | `feat(organizations): manage memberships and protect the last owner` | ACC-02 | 18, 20 |
| 22 | `feat(organizations): issue and revoke invitations` | ACC-03 | 21 |
| 23 | `feat(organizations): accept invitations with single-use tokens` | ACC-04 | 22 |
| 24 | `test(security): cover privilege escalation and object-level authorization` | ACC-05 | 23 |
| 25 | `feat(organizations): expose organization queries, settings and suspension` | ORG-03, ORG-04 | 21 |

Os códigos `ACC-NN` identificam a capacidade, não o módulo. Pelo Blueprint v3.1, identidades,
memberships e convites pertencem ao módulo `organizations` (PRs 15, 21 a 23); a matriz de
permissões e o tenant resolver pertencem ao módulo `access` (PRs 15 e 20). A PR 15 toca os dois
módulos porque o registro de identidade e a resolução de tenant só fazem sentido juntos.

### 3.5 Projects, Tasks e Quotas

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 26 | `feat(api): add cursor pagination and conditional request support` | API-02, API-04 | 8 |
| 27 | `feat(projects): enforce project quota atomically` | ENT-02, PRJ-01, ENT-03 | 17, 21, 26 |
| 28 | `feat(projects): list, read and update projects with optimistic concurrency` | PRJ-02, PRJ-03 | 27 |
| 29 | `feat(projects): archive projects and release quota` | PRJ-04 | 28 |
| 30 | `feat(projects): assign members and scope project access` | PRJ-05 | 28 |
| 30-A | `feat(projects): show the history of a project`. Lacuna do P0 achada na auditoria de aderência de 2026-12-30. **Implementado:** rota sobre a trilha de auditoria e seção na página do projeto, sem migration | PRJ-06 | 30, 50-B |
| 31 | `feat(projects): add tasks with a validated state machine` | TSK-01, TSK-02 | 30 |
| 32 | `feat(projects): update and assign tasks with optimistic concurrency` | TSK-03, TSK-04 | 31 |
| 33 | `feat(entitlements): resolve effective plan and handle expiration` | ENT-04, ENT-05 | 27 |
| 34 | `feat(audit): expose paginated audit queries` | AUD-03, AUD-04 | 26, 16 |
| 35 | `docs(api): publish openapi contract and add drift check` | API-03 | 32, 34 |

### 3.6 Web Frontend

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 36 | `build(frontend): bootstrap vite project with lint and test tooling`. **Integrado em 2026-12-27** (PR 97, merge `6915497`) como `feat(frontend): serve the web interface foundation from the application`: além do projeto, a aplicação já serve as páginas com CSP, e o pipeline ganhou o job do frontend e a análise CodeQL de JavaScript (`GOV-37`) | WEB-01 | 2 |
| 37 | `feat(frontend): add shared api client and component library`. **Integrado em 2026-12-27** (PR 98, merge `9bbfc1a`): cliente HTTP completo e componentes que trabalham com a API. Só frontend e documentação; nenhuma mudança no backend | WEB-02 | 36, 10 |
| 38 | `feat(frontend): add landing and product pages`. **Integrado em 2026-12-27** (PR 99, merge `1c53173`) como `feat(frontend): present the product on the landing page`: página estática em `/`, completa sem JavaScript, que só afirma o que o backend já impõe, diz no topo que as telas descritas ainda estão em construção e rotula as duas figuras do produto como ilustrações. O mesmo PR traz `fix(frontend): restore the keyboard focus ring of primary and secondary buttons`, defeito do `WEB-01` achado na revisão. Só frontend e documentação; nenhuma mudança no backend | WEB-03 | 36 |
| 39 | `feat(frontend): add sign-in, onboarding and organization switcher`. **Integrado em 2026-12-27** (PR 100, merge `54a1647`): página de início que encaminha, lista e criação de organização, página da organização com o seletor no cabeçalho e aceite de convite. Muda duas coisas no backend, sem regra de negócio: o contrato de sessão publica o nome de exibição e o catálogo de páginas ganha quatro endereços. A emissão do convite pela interface fica no item 40 | WEB-04 | 37, 25 |
| 40 | `feat(frontend): add members and invitations management`. **Integrado em 2026-12-28** (PR 102, merge `db21dc7`) como `feat(web): add the members and invitations screen`: página `/members` com a lista de membros (ativos e removidos), alteração de papel e remoção com as consequências ditas antes da confirmação, criação de convite com o link mostrado uma única vez e guardado em lugar nenhum, lista de convites e revogação. No backend, só uma entrada no catálogo de páginas; nenhuma regra de negócio, rota ou migration | WEB-06 | 39, 23 |
| 41 | `feat(frontend): add projects and tasks management`. **Em duas entregas, um PR por vez.** A primeira **integrada em 2026-12-28** (PR 103, merge `cfa8ef4`): páginas `/projects` (lista, uso do plano e criação) e `/project` (dados, edição, arquivamento e participantes), com o tratamento do `412` que mantém o que a pessoa digitou e mostra a versão atual. No backend, só duas entradas no catálogo de páginas. A segunda **integrada em 2026-12-28** (PR 104, merge `00a584e`): as tarefas na página do projeto (quadro, lista equivalente, filtros no endereço, criação, edição com o mesmo tratamento do `412`, mudança de situação e responsável), sem nenhuma mudança no backend | WEB-07 | 39, 32 |
| 42 | `feat(frontend): add dashboard with live organization data`. **Integrado na `main` em 2026-12-28 (PR 105, `44292ab`).** Endpoint de resumo autorizado pelo `GOV-41` e, sobre ele, a página da organização como dashboard: números, andamento das tarefas, uso do plano, atividades recentes, primeiro acesso e atalhos, conforme o papel. Sem migration | WEB-05 | 41, 33 |
| 43 | `feat(frontend): add plans, usage, audit and settings pages`. **Em duas entregas, um PR por vez.** A primeira (`WEB-08`), **integrada na `main` em 2026-12-29** (PR 106, merge `4180841`) como `feat(web): add the plan and usage screen`: página `/plan` com o plano em vigor e o período, o consumo, FREE e PRO lado a lado e quem contrata o PRO, sem botão enquanto a contratação não existe. No backend, uma entrada no catálogo de páginas e um teste que compara os limites apresentados com os gravados. A segunda (`WEB-10`) sai em dois PRs. O primeiro, **integrado na `main` em 2026-12-29** (PR 107, merge `bfebc70`) como `feat(web): add the audit trail and the organization settings`: páginas `/audit` (histórico com filtros por recurso, ação e período, e o histórico de um item) e `/settings` (dados da organização e alteração do nome com controle de versão), sobre rotas que o backend já tinha; no backend, duas entradas no catálogo de páginas. O segundo, **integrado na `main` em 2026-12-29** (PR 108, merge `e61637e`) como `feat(web): answer a browser with pages instead of JSON errors`: páginas próprias para a falha no retorno do login, o endereço que não existe e a indisponibilidade, que respondiam JSON também ao navegador; o status não muda e as APIs continuam em JSON. No backend, a escolha do formato e a correção de duas recusas que saíam sem os cabeçalhos de segurança | WEB-08, WEB-10 | 39, 33, 34 |
| 44 | `feat(security): apply content security policy and security headers`. A CSP das páginas foi antecipada para o item 36, e a do checkout, para o item 55; ficam aqui `Permissions-Policy`, `Cross-Origin-Opener-Policy` e a revisão de acessibilidade | WEB-11, SEC-02 | 43 |

### 3.7 Payment Processing

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 45 | `docs(payments): record verified provider contract and sandbox constraints`. **Integrado em 2026-12-29** como commit próprio no PR do item 46, antes do código: é documentação que o domínio usa, e um PR só de documentos ficaria sem função. As provas em sandbox do `PAY-00` continuam pendentes | PAY-00 | acesso à documentação; a conta de sandbox só para as provas |
| 46 | `feat(payments): model payment aggregate and state machine`. **Integrado em 2026-12-29** (PR 109, merge `99c8b14`): preço, moeda e período do PRO no catálogo `plans`, `Money` no `shared` e o domínio da cobrança com a máquina de estados; sem tabela de pagamentos, provedor ou rota | PAY-01 | 17 |
| 47 | `feat(payments): persist payments with idempotency and tenant isolation`. **Integrado em 2026-12-29** (PR 110, merge `a87438c`): três tabelas com RLS (pagamentos, histórico de estados e divergências financeiras), idempotência, uma cobrança em aberto por organização, versão, desfecho definitivo e o Copia e Cola só enquanto o Pix pode ser pago ([pagamentos](architecture/PAYMENTS.md)). A chave enviada ao provedor deriva do identificador do pagamento e não precisou de coluna. Sem caso de uso, rota ou provedor | PAY-02 | 46, 14 |
| 48 | `feat(payments): create charges through a simulated gateway`. **Integrado em 2026-12-29** (PR 111, merge `a0a4372`): criar e consultar uma cobrança, só para o OWNER, em três passos sem transação aberta durante a chamada; porta `PaymentGateway` com o provedor simulado, que não sobe em endereço público; o período vigente é lido **depois** de gravar o pagamento, na mesma transação; os primeiros eventos de auditoria de pagamento, que a consulta geral da trilha não mostra ([pagamentos](architecture/PAYMENTS.md), seção 2) | PAY-03 | 47 |
| 49 | `feat(payments): confirm payments and activate pro atomically`. **Integrado em 2026-12-29** (PR 112, merge `b59798d`): o provedor é consultado fora de transação; confirmação, período PRO e auditoria numa transação só, na ordem de locks do ADR-006; pagamento duplicado, tardio ou divergente fica registrado e não ativa nada; `subscriptions.payment_id`, que a migration do `ENT-01` anunciava para o `PAY-02`; o autor `SYSTEM` na trilha. Nada dispara a confirmação ainda (item 50) | PAY-04 | 48, 33 |
| 50 | Quatro PRs, nesta ordem. **(a)** `feat(payments): reconcile payments that have no outcome` (`PAY-06`, primeira parte), **integrado em 2026-12-29** (PR 113, merge `6f5acb0`): a rotina que consulta o provedor, o contexto de organização sem pessoa, o Pix que vence, a consulta antecipada por quem está esperando, as métricas, dois alertas e o runbook de pagamento sem desfecho. Não depende do sandbox, e por isso vem antes da notificação. **(b)** `feat(payments): record the operational treatment of payments`: divergência, devolução, chargeback e a cobrança de cartão cuja resposta se perdeu, com os alertas de divergência e de falha ao aplicar a resposta do provedor e o runbook, **integrado em 2026-12-30** (UTC; PR 115, merge `6e93829`). **(b2)** `feat(entitlements): audit the end of the paid period`: a auditoria do vencimento do PRO (decisão D2), em PR próprio porque é outra rotina, de outro módulo, e conclui o `PAY-06`, **integrado em 2026-12-30** (UTC; PR 116, merge `fb1aaa1`). **(c)** `feat(payments): receive the notifications of the payment provider` (`PAY-05`), **integrado em 2026-12-30** (PR 118, merge `fe5b28b`): o endereço, a prova de origem, a cobrança anotada e a consulta antecipada ([pagamentos](architecture/PAYMENTS.md), seção 4.8). Receber uma notificação de verdade precisa da conta e de uma URL pública (`EXT-03`, `EXT-04`), e fica para o `PAY-07` e o `PAY-11`. O `R-20` (perguntar ao provedor antes de trocar de meio) foi aprovado com garantias em 2026-12-30 (`GOV-43`) e vem no PR seguinte, antes do provedor real | PAY-05, PAY-06 | 49, 45 |
| 50-A | `fix(payments): ask the provider before another payment method` (`R-20`, `GOV-43`): com uma cobrança aberta, pedir outro meio consulta o provedor e só cobra de novo se ela terminou sem dinheiro. Vem antes do provedor real, porque lá a cobrança dupla envolve dinheiro | R-20 | 50 |
| 50-B | `docs(blueprint): trace every requirement to code and evidence`: a matriz dos 128 requisitos contra o código, as divergências corrigidas e as jornadas com o Keycloak real no pipeline | GOV-01, WEB-12 (parte) | 50-A |
| 51 | `feat(payments): integrate pix checkout with pagbank`: o adaptador da API de Pedidos para o Pix, o documento de quem paga e a segunda cobrança que não se perde. Só aceita o sandbox; a homologação depende do `EXT-03` ([pagamentos](architecture/PAYMENTS.md), seção 2.7) | PAY-07 | 50, 50-A, 45 |
| 52 | `feat(payments): integrate credit card checkout with pagbank`: o cartão já cifrado na página, a chave que o cifra e a rota que diz por quais meios se pode comprar. A cifragem com o SDK vem com a tela (item 55), e a homologação depende do `EXT-03` ([pagamentos](architecture/PAYMENTS.md), seção 2.8) | PAY-08 | 51 |
| 53 | `feat(payments): integrate debit card checkout with 3ds`. O backend primeiro, desligado por padrão: a sessão do 3DS e a compra que só aceita um cartão autenticado ([pagamentos](architecture/PAYMENTS.md), seção 2.9). Depois, a página que conduz o desafio, com a política de conteúdo em modo somente-relatório enquanto o débito estiver ligado. A definitiva sai do que o sandbox mostrar (`GOV-22`) | PAY-09 | 52 |
| 53-A | `feat(payments): integrate boleto checkout with pagbank`. Extensão de escopo aprovada em 2026-12-30 (`GOV-44`); a documentação oficial é conferida antes do código | PAY-12 | 51 |
| 54 | `feat(payments): expose authorized payment history`, **integrado em 2026-12-30** (UTC; PR 117, merge `b6a46f5`): a lista das contratações, só para o Proprietário, com o dinheiro que divergiu e o que voltou, sem código que paga ([pagamentos](architecture/PAYMENTS.md), seção 2.6). Veio antes dos itens 50 (c) a 53 porque não depende do provedor real | PAY-10 | 49 |
| 55 | `feat(frontend): add checkout, payment tracking and payment history`: a página que contrata o PRO por Pix ou cartão de crédito, acompanha a cobrança até o desfecho e a retoma depois de uma recarga, e o histórico na página do plano. Traz a política de conteúdo própria da página e o ambiente na rota dos meios de pagamento ([interface](architecture/WEB_FRONTEND.md), seção 3.11). O débito entra com o item 53, e o boleto com o 53-A | WEB-09 | 43, 52, 54 |
| 55-A | `feat(frontend): refine the visual identity of every screen`: marca, paleta, tipografia, landing, telas internas, animações e a tela de login do Keycloak ([interface](architecture/WEB_FRONTEND.md), seções 3, 3.12 e 3.13). Vem depois da contratação, para não misturar aparência com regra de pagamento no mesmo PR | `GOV-47` | 55 |
| 56 | `test(e2e): cover core journeys on desktop and mobile`. As jornadas das telas que já existem entraram no pipeline no item 50-B | WEB-12 | 55 |

### 3.8 Observability, Security, Homologation e Release

| # | Título proposto | Microtarefas | Depende de |
|---|---|---|---|
| 57 | `feat(observability): expose technical and business metrics` | OBS-02 | 49 |
| 58 | `feat(observability): add telemetry pipeline and dashboards` | OBS-03, OBS-04 | 57 |
| 59 | `docs(operations): complete the operational runbooks` | OBS-05, OBS-06 | 58 |
| 60 | `test(security): run adversarial campaign and triage scanner findings` | SEC-03, SEC-04 | 56 |
| 61 | `test(e2e): homologate two independent organizations end to end` | VAL-01, VAL-04 | 56, 60 |
| 62 | `test(performance): measure read and write scenarios with k6` | VAL-02 | 61 |
| 63 | `test(operations): rehearse backup and restore` | VAL-03 | 61 |
| 64 | `docs: consolidate product, customer delivery and portfolio documentation` | DOC-01, DOC-02, REL-01 a REL-03, REL-05 | 61 |
| 65 | `chore(release): prepare core release` | REL-04 | 62, 63, 64 |

A homologação em sandbox dos meios de pagamento (`PAY-11`) é uma atividade manual,
autorizada, que precede a PR 61.

Os runbooks das capacidades que já existem foram antecipados em uma PR própria
(`docs(operations): add runtime-validated runbooks for the existing capabilities`); a PR 59 fecha
a lista quando as capacidades restantes existirem (`OBS-06`). A validação desses runbooks gerou
duas microtarefas: `SEC-06` (limites na busca de chaves do provedor de identidade), recomendada
antes da PR 14 por ser um risco de disponibilidade alcançável sem autenticação (`R-14`) e entregue
para revisão em `fix(security): bound identity provider key retrieval`, e
`OBS-07` (sinais de operação que faltam), que acompanha a PR 57.

### 3.9 Evoluções P1 e P2

Iniciam somente após a aprovação do P0 e, no caso de P2, após ADR específico. Recorte de PRs
definido quando cada capacidade iniciar: `MSG` → `WHK` e `IMP`; `CCH` com medição antes e depois;
`FLG`; `ENX` como experimentos isolados.

## 4. Caminho crítico e riscos de prazo

Janelas do Blueprint v3.1 (janela proposta de 21/12/2026 a 10/01/2027). O próprio blueprint as
define como "metas condicionadas a gates", com P0 completo antes de P1 e sem sacrificar segurança
ou testes para cumprir prazo:

| Janela | Escopo pretendido | Gate |
|---|---|---|
| 21–24 dez 2026 | Discovery, PRD, ADRs, bootstrap, schema e Keycloak | CI verde e provisionamento de duas organizações |
| 25–29 dez 2026 | Tenant resolver, RLS, RBAC, convites, testes adversariais | Isolamento comprovado |
| 30 dez 2026 – 4 jan 2027 | Projetos e tarefas, quotas, auditoria, interface e checkout PRO | Fluxos, concorrência e pagamentos validados em sandbox |
| 5–8 jan 2027 | E2E, k6, restore, piloto, runbooks | P1 só começa com o P0 verde |
| 9–10 jan 2027 | Release, estudo de caso, vídeo, publicação no LinkedIn | — |

Avaliação honesta:

1. **O volume não cabe nas janelas com a qualidade exigida.** São cerca de 65 PRs até o release
   do P0; as janelas somam aproximadamente 20 dias. A regra do projeto é qualidade acima de
   velocidade, portanto as datas devem ceder, não os gates.
2. **Pagamentos são o caminho crítico e dependem de terceiros**: conta e token de sandbox,
   acesso à documentação oficial, URL pública para notificações e comportamento do sandbox para
   débito com 3DS. `PAY-00` deve começar imediatamente, em paralelo à fundação.
3. **A base de testes usa majors recentes** (JUnit 6, Testcontainers 2). Um problema de
   compatibilidade no bootstrap atrasa tudo o que vem depois.
4. **Recorte recomendado** caso o prazo seja fixo: declarar como "núcleo homologável" as PRs 1 a
   35 mais um frontend mínimo e o checkout com o gateway simulado; tratar a integração real com
   o provedor como marco seguinte. Essa alternativa **não atende** ao critério de conclusão do P0
   e precisa de decisão explícita.

## 5. Regras de execução

- Uma microtarefa só começa com suas dependências concluídas e com critérios de aceite definidos.
- Nenhuma PR mistura capacidades.
- Migration aplicada não é editada; correção é uma nova migration.
- Cada PR atualiza o checklist na mesma entrega.
- Commit, push, abertura de PR e merge seguem as autorizações dadas na conversa.
