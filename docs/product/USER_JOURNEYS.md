# User Journeys — Nexus SaaS

> **Summary (EN):** Eight end-to-end journeys with their happy path, negative paths and the
> requirements they exercise: first access and organization onboarding, inviting and accepting,
> creating projects and tasks, switching organization, hitting the FREE limit, upgrading to PRO
> (Pix, debit with 3DS, credit), a revoked member, and an integrator calling the API. The journeys
> describe intended behaviour. Automated tests cover parts of them against the real environment; no
> real user has gone through any of them, and the organizations are fictitious.

Status: **proposta**. As jornadas descrevem o comportamento pretendido. Testes de navegador
automatizados percorrem partes delas contra o ambiente real (`frontend/tests/e2e/runtime/`; resultados
no [checklist](../PROJECT_CHECKLIST.md)). Nenhuma foi feita por um usuário real, e a
[homologação](../fde/HOMOLOGATION_PLAN.md) ainda não foi executada. As organizações Agência Lume
Digital (`lume-digital`) e Vértice Serviços Empresariais
(`vertice-servicos`) são **fictícias** e todos os dados são **sintéticos**.

Relacionados: [PRD](PRD.md) · [Personas](PERSONAS.md) · [Casos de uso](USE_CASES.md) ·
[Matriz de acesso](ACCESS_CONTROL_MATRIX.md) · [Regras de domínio](DOMAIN_RULES.md)

| # | Jornada | Persona principal | Requisitos exercitados |
|---|---|---|---|
| J1 | Primeiro acesso e onboarding da organização | OWNER | FR-IAM-01..03, FR-ORG-01..03, FR-ENT-02, FR-WEB-01..03 |
| J2 | Convidar e aceitar convite | OWNER / ADMIN, convidado | FR-ACC-03..07, FR-ACC-12, FR-WEB-05 |
| J3 | Criar projeto e tarefas | MANAGER, MEMBER | FR-PRJ-01..06, FR-TSK-01..06, FR-WEB-06 |
| J4 | Alternar entre organizações | Qualquer papel | FR-ORG-04, FR-ISO-01, FR-WEB-04 |
| J5 | Atingir o limite do FREE | MANAGER, OWNER | FR-ENT-03..05, FR-WEB-07 |
| J6 | Contratar o PRO (Pix, débito, crédito) | OWNER | FR-PAY-01..17, FR-ENT-06, FR-WEB-08 |
| J7 | Membro revogado | ADMIN, ex-membro | FR-ACC-09, FR-ISO-08 |
| J8 | Integrador chamando a API | Integrador | FR-IAM-07..09, FR-API-01..06 |

---

## J1 — Primeiro acesso e onboarding da organização

**Objetivo do usuário:** sair de "nunca usei" para "minha organização existe e estou no dashboard".

```mermaid
flowchart TD
    A[Landing page] --> B[Entrar]
    B --> C[Login no Keycloak]
    C -->|sucesso| D{Possui organização?}
    C -->|falha| C1[Mensagem do provedor de identidade]
    D -->|não| E[Onboarding: nome e slug]
    D -->|sim, uma| H[Dashboard]
    D -->|sim, várias| S[Seletor de organização]
    E --> F[POST /organizations com Idempotency-Key]
    F -->|201| G[Organização criada: OWNER + FREE + consumo zero + auditoria]
    F -->|409 slug em uso| E1[Sugerir outro slug]
    F -->|falha técnica| E2[Nada criado; repetir com a mesma chave]
    G --> H
    S --> H
    E1 --> E
    E2 --> F
```

| Passo | Ação | Resposta esperada do sistema |
|---|---|---|
| 1 | Visitante abre a landing page e escolhe entrar | Redirecionamento ao Keycloak (Authorization Code + PKCE) |
| 2 | Autentica | Sessão criada em cookie `HttpOnly`; nenhum token exposto ao JavaScript |
| 3 | Sem organização, é levado ao onboarding | Formulário com nome e slug |
| 4 | Envia o formulário | Provisionamento atômico; botão bloqueado durante o envio |
| 5 | Chega ao dashboard | Plano FREE, 0 de 5 projetos, papel Proprietário e os primeiros passos: criar um projeto, convidar pessoas e escrever as primeiras tarefas. Os números entram no lugar deles com a primeira tarefa |

**Caminhos negativos**

| Situação | Comportamento esperado |
|---|---|
| Slug já usado | `409`; formulário preservado com mensagem clara |
| Clique duplo ou retry após timeout | Mesma `Idempotency-Key` → uma única organização |
| Falha no meio do provisionamento | Rollback total; nenhuma organização "pela metade" |
| Mesma chave com dados diferentes | `409` |
| Sessão expira durante o onboarding | `401`; novo login e retorno ao formulário |

**Momento de valor:** dashboard exibindo a organização recém-criada. **Métricas:** tempo de
onboarding, taxa de criação bem-sucedida de organização.

---

## J2 — Convidar e aceitar convite

**Objetivo:** trazer um colaborador para a organização com o papel correto.

```mermaid
sequenceDiagram
    actor O as OWNER ou ADMIN
    participant N as Nexus SaaS
    actor C as Convidado
    O->>N: Cria convite (destinatário, papel)
    N-->>O: Link com token exibido uma única vez
    O-->>C: Entrega o link por canal próprio
    C->>N: Abre o link
    N-->>C: Exige autenticação
    C->>N: Autentica e confirma o aceite
    N-->>C: Membership criada com o papel do convite
    N-->>O: Convite consta como aceito, com evento auditado
```

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | OWNER/ADMIN informa destinatário e papel | Convite `PENDING` com expiração; token mostrado uma vez |
| 2 | Entrega o link ao convidado | No P0 a entrega ocorre fora da plataforma (suposição A8 do PRD) |
| 3 | Convidado autentica, com o e-mail do convite já verificado no provedor de identidade, e aceita | Membership ativa no tenant do convite |
| 4 | Convidado entra na organização | Vê apenas o que o papel permite |

**Caminhos negativos**

| Situação | Comportamento esperado |
|---|---|
| ADMIN tenta convidar como OWNER | `403` (convidar como ADMIN, MANAGER, MEMBER ou VIEWER é permitido; `GOV-16`) |
| Convite expirado | Aceite recusado; orientação para pedir novo convite |
| Convite revogado | Aceite recusado |
| Convite já usado | Aceite recusado; nenhuma membership adicional |
| Identidade diferente do destinatário tenta aceitar | Aceite recusado |
| E-mail do convidado não verificado pelo provedor de identidade | `403`; a tela pede para confirmar o e-mail e abrir o link de novo (`GOV-30`) |
| Duas abas aceitam ao mesmo tempo | Exatamente um aceite tem sucesso |
| Destinatário já é membro ativo | O convite pode ser criado; o aceite é recusado sem alterar o papel existente |
| Token em logs ou auditoria | Nunca; apenas o hash é persistido |

**Métrica:** taxa de aceite de convites.

---

## J3 — Criar projeto e tarefas

**Objetivo:** estruturar o trabalho e distribuí-lo.

```mermaid
flowchart LR
    A[MANAGER cria projeto] --> B[Projeto ACTIVE; quota +1; MANAGER atribuído]
    B --> C[Atribui membros ao projeto]
    C --> D[Cria tarefas em TODO]
    D --> E[Define responsável]
    E --> F[MEMBER inicia: IN_PROGRESS]
    F --> G{Andamento}
    G -->|impedimento| H[BLOCKED]
    H --> F
    G -->|concluída| I[DONE]
    I -->|reabrir| F
```

| Passo | Ator | Ação | Resposta esperada |
|---|---|---|---|
| 1 | MANAGER | Cria o projeto | `201` com `ETag`; consumo incrementado; auditado |
| 2 | MANAGER | Atribui membros | Somente membros ativos da organização são aceitos |
| 3 | MANAGER | Cria tarefas e define responsáveis | Responsável precisa ser membro do projeto |
| 4 | MEMBER | Vê suas tarefas e atualiza o estado | Somente transições válidas; somente tarefas próprias |
| 5 | VIEWER | Consulta o projeto | Leitura sem nenhuma ação de escrita disponível |

**Caminhos negativos**

| Situação | Comportamento esperado |
|---|---|
| Duas pessoas editam a mesma tarefa | A segunda recebe `412`; a interface oferece recarregar |
| MEMBER tenta alterar tarefa de outra pessoa | `403` |
| MEMBER tenta reatribuir a tarefa | `403` |
| Transição inválida (`TODO` → `DONE`) | A interface só oferece as transições possíveis; um pedido direto recebe `409` e nada muda |
| Responsável não é membro do projeto | Recusado |
| Projeto arquivado recebe nova tarefa | `409` |
| Usuário abre URL de projeto em que não está atribuído | `404` |
| Quota esgotada | Segue para a jornada J5 |

**Métricas:** tempo até o primeiro projeto, adoção de tarefas.

---

## J4 — Alternar entre organizações

**Objetivo:** trabalhar em mais de uma organização com a mesma identidade, sem misturar dados.

Exemplo sintético: uma consultora é MANAGER na Agência Lume Digital e VIEWER na Vértice Serviços
Empresariais.

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | Abre o seletor de organização | Lista somente organizações com membership ativa, com o papel em cada uma |
| 2 | Escolhe outra organização | Todas as telas passam a usar o novo tenant; o nome fica visível no cabeçalho |
| 3 | Navega | Ações disponíveis refletem o papel naquela organização |

**Caminhos negativos**

| Situação | Comportamento esperado |
|---|---|
| Altera manualmente o identificador da organização na URL para uma em que não é membro | `404`; nenhum dado exibido |
| Envia header ou parâmetro com outro tenant | Ignorado; vale a rota validada contra a membership |
| Mantém aba aberta de A e age após trocar para B em outra aba | Cada requisição carrega o tenant da própria rota; não há mistura |
| Organização suspensa | Continua no seletor, com o estado `SUSPENDED`. Qualquer operação de negócio nela, leitura ou mutação, recebe `403` com código específico; os dados ficam preservados (`GOV-15`) |
| Membership revogada em uma das organizações | Ela desaparece do seletor na próxima carga |

---

## J5 — Atingir o limite do FREE

**Objetivo:** entender por que não consegue criar o sexto projeto e o que fazer.

```mermaid
flowchart TD
    A[Organização FREE com 5 projetos ativos] --> B[MANAGER tenta criar o sexto]
    B --> C[Backend rejeita por quota]
    C --> D[Mensagem: limite atingido, 5 de 5]
    D --> E{Quem é o usuário?}
    E -->|OWNER| F[Atalho para Planos]
    E -->|outro papel| G[Orientação: peça ao OWNER ou arquive um projeto]
    F --> H[Segue para J6]
    G --> I[Arquivar projeto libera 1 vaga]
```

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | Usuário acompanha o consumo | Indicador de quota sempre visível (ex.: 4 de 5) |
| 2 | Tenta criar além do limite | Rejeição com código de erro específico; nada é criado |
| 3 | Decide | Arquivar um projeto ou contratar o PRO |

**Caminhos negativos e de concorrência**

| Situação | Comportamento esperado |
|---|---|
| Várias criações simultâneas disputando as últimas vagas | Sucessos nunca excedem as vagas restantes |
| Interface desatualizada mostra vaga disponível | O backend decide; a interface atualiza o consumo após a rejeição |
| Não-OWNER procura o botão de contratar | Não é exibido; chamada direta recebe `403` |
| O PRO venceu e a organização tem mais projetos ativos do que o limite FREE (ex.: 12 de 5) | Nada é excluído nem arquivado; projetos e tarefas existentes continuam legíveis e editáveis; novas criações ficam bloqueadas até a organização arquivar projetos abaixo do limite ou renovar o PRO (`GOV-15`) |

**Métricas:** utilização de quota, quota rejeitada, conversão FREE → PRO.

---

## J6 — Contratar o PRO

**Objetivo:** ampliar a capacidade sem sair da plataforma e sem risco de cobrança duplicada.

Preço fictício: R$ 49,90 por 30 dias, pagamento único (aprovado para desenvolvimento e homologação,
`GOV-38`). O comportamento específico do provedor (estados, 3DS) foi conferido na documentação oficial
do PagBank ([ADR-007](../adr/ADR-007-payment-integration-strategy.md)) e ainda precisa ser provado em
sandbox.

### Tronco comum

```mermaid
flowchart TD
    A[Área de planos] --> B[Compara FREE e PRO]
    B --> C[Contratar PRO]
    C --> D[Resumo: plano, limite, período, total]
    D --> E{Meio de pagamento}
    E --> P[Pix]
    E --> Db[Débito com 3DS]
    E --> Cr[Crédito à vista]
    P & Db & Cr --> F[Cobrança criada com Idempotency-Key]
    F --> G[Acompanhamento do pagamento]
    G -->|confirmado por consulta ao provedor| H[PRO ativo: 50 projetos, validade exibida]
    G -->|recusado, expirado ou cancelado| I[Plano inalterado; escolher outro meio]
    G -->|resultado desconhecido| J[Em processamento; reconciliação antes de nova tentativa]
    J --> G
    I --> E
```

Dados do pagador (`GOV-19`): o checkout pede somente o que o contrato do provedor exige para o
meio escolhido — CPF ou CNPJ do pagador em todos os meios; nome do portador nos cartões; nome,
e-mail, telefone celular e endereço de cobrança apenas no débito, para a autenticação 3DS. Esses
dados são repassados ao provedor e não ficam guardados no Nexus
([ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 10).

### Variante Pix

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | Escolhe Pix e confirma | Tela com QR Code, copia e cola, botão de copiar, valor, validade e status |
| 2 | Paga no aplicativo do banco | Status muda após a confirmação verificada junto ao provedor |
| 3 | Fecha ou recarrega a página antes de pagar | A mesma cobrança é recuperada; não é gerada outra |
| 4 | Não paga até a validade | Cobrança expira; plano permanece FREE; pode gerar nova cobrança |

### Variante débito (3DS)

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | Informa os dados do cartão | Dados protegidos pelo mecanismo oficial do provedor no browser; o backend não recebe cartão em claro |
| 2 | Autenticação 3DS | Desafio apresentado quando exigido |
| 3 | Conclui o desafio | Pagamento segue para processamento e confirmação |
| 4 | Falha ou abandono do desafio | Pagamento não é confirmado; plano inalterado; pode escolher outro meio |

### Variante crédito

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | Vê o total à vista e informa os dados | Captura protegida conforme o provedor |
| 2 | Confirma | Aprovação → confirmação verificada → PRO ativo |
| 3 | Recusa | Mensagem compreensível; plano inalterado |
| 4 | Timeout | Status "em processamento"; o sistema consulta o provedor antes de permitir nova tentativa |

**Caminhos negativos comuns**

| Situação | Comportamento esperado |
|---|---|
| Usuário sem papel OWNER | `403`; nenhuma cobrança |
| Organização suspensa | `403` com código específico, antes de qualquer cobrança (`GOV-15`) |
| Clique duplo em confirmar | Uma única cobrança |
| Valor adulterado na requisição | Ignorado; vale o catálogo |
| Página de retorno indica sucesso, mas o provedor não confirma | PRO **não** é ativado |
| Notificação financeira inválida | Rejeitada; nenhum estado alterado |
| Notificação duplicada ou fora de ordem | Uma única ativação; estado terminal não regride |
| Valor ou moeda divergente na verificação | PRO não é ativado; divergência registrada |
| Falha ao registrar a assinatura | Pagamento não fica confirmado sem a ativação correspondente |
| Já existe pagamento confirmado para o período vigente | Nenhuma nova cobrança; situação atual informada |
| Notificação não alcança o ambiente | A atualização controlada de status dispara a consulta autenticada ao provedor |

**Momento de valor:** plano PRO visível com o novo limite e a data de validade. **Métricas:**
conversão de checkout, taxa de aprovação de pagamentos, abandono de checkout.

---

## J7 — Membro revogado

**Objetivo (ADMIN/OWNER):** cortar o acesso de alguém imediatamente.

```mermaid
sequenceDiagram
    actor A as ADMIN
    participant N as Nexus SaaS
    actor M as Membro removido
    A->>N: Remove o membro
    N-->>A: Membership encerrada, com evento auditado
    M->>N: Próxima requisição com sessão ainda válida
    N-->>M: 404 para recursos daquela organização
    M->>N: Lista suas organizações
    N-->>M: A organização não aparece mais
```

| Situação | Comportamento esperado |
|---|---|
| Membro removido tem aba aberta | A próxima ação falha com `404`; a interface leva ao seletor de organização |
| Membro removido pertence a outra organização | Continua acessando a outra normalmente |
| Tentativa de remover o último OWNER | Recusada com `409` |
| ADMIN tenta remover OWNER | `403` (ADMIN remove membros não-owner, inclusive outro ADMIN; `GOV-16`) |
| Tarefas do membro removido | Ficam sem responsável na mesma transação, e o fato é auditado (`GOV-05`, Q6 da [matriz](ACCESS_CONTROL_MATRIX.md)) |
| Remoções simultâneas dos dois últimos OWNERs | No máximo uma tem sucesso |

---

## J8 — Integrador chamando a API

**Objetivo:** consultar projetos e tarefas a partir de um sistema externo, com segurança.

Exemplo sintético: o sistema de contratos da Vértice Serviços Empresariais acompanha o andamento
dos projetos e das tarefas abertos para cada contrato.

No P0 a API de integração é **somente leitura** (decisão `GOV-34`, entregue no `API-07`): quatro
rotas `GET` de projetos e tarefas, com os scopes `projects:read` e `tasks:read`. Criar ou alterar
dados pela integração, com `Idempotency-Key`, `If-Match` e quota, está fora do P0 e exige nova
decisão.

```mermaid
sequenceDiagram
    participant S as Sistema do cliente
    participant K as Keycloak
    participant N as Nexus SaaS /api/v1
    S->>K: Client Credentials
    K-->>S: Access token com scopes
    S->>N: GET projetos com Bearer (cursor)
    N->>N: Valida assinatura, exp, iss, aud, scope da rota e vínculo ativo com a organização
    N-->>S: 200 + próxima página
    S->>N: GET tarefas do projeto com Bearer
    N-->>S: 200 + próxima página
```

| Passo | Ação | Resposta esperada |
|---|---|---|
| 1 | Obtém token por Client Credentials | Token de curta duração com os scopes concedidos |
| 2 | Chama `GET /api/v1/organizations/{tenantId}/projects` com Bearer e `projects:read` | Página de projetos da organização vinculada, lida numa transação somente leitura; mesmos corpos e cursores da API do navegador |
| 3 | Lê um projeto e suas tarefas (`tasks:read` para as tarefas) | O projeto; página de tarefas com filtros `status` e `assigneeId`; sem `ETag`, porque nada se altera por aqui |
| 4 | Pagina resultados | Cursor opaco, ordenação determinística |

**Caminhos negativos**

| Situação | Comportamento esperado |
|---|---|
| Token ausente, expirado, assinatura inválida, issuer ou audience incorretos | `401` |
| Scope insuficiente para a rota, ou qualquer método que não seja `GET` sob `/api/v1` | `403 auth.access_denied` |
| Service principal chama organização à qual não está vinculado (ou vínculo revogado) | `404 tenant.not_found` |
| Organização vinculada suspensa | `403 tenant.suspended` |
| Cursor adulterado | `400` |
| Qualquer erro | Problem Details (RFC 9457) com `correlationId`; sem stack trace nem SQL |

## Lacunas conhecidas nas jornadas

- Não há envio de e-mail: a entrega do convite depende de quem convida (J2).
- O fluxo real de 3DS e os estados do provedor precisam ser confirmados antes de detalhar as
  telas de J6.
- O cadastro do service principal (J8) não tem tela: um operador cria o vínculo pelo
  [runbook](../operations/runbooks/service-principal-link.md).
- Nenhuma jornada foi testada com usuários; tempos e pontos de atrito são desconhecidos.
