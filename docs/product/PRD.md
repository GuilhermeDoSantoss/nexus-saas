# Product Requirements Document — Nexus SaaS

> **Summary (EN):** This PRD defines the scope of Nexus SaaS by priority (P0/P1/P2), the
> functional requirements (`FR-<CAP>-NN`) and non-functional requirements (`NFR-<AREA>-NN`), each
> with priority, persona and Given/When/Then acceptance criteria, plus assumptions, out-of-scope
> items and dependencies. Requirements were derived from the project's initiating brief and
> reconciled with the Nexus SaaS Blueprint v3.1 on 2026-12-20 (see `docs/BLUEPRINT_TRACEABILITY.md`).

## 1. Status e origem

| Item | Situação |
|---|---|
| Status do documento | **Proposta inicial, pendente de aprovação** |
| Origem dos requisitos | Briefing de iniciação do projeto |
| Blueprint v3.1 | Recebido e lido integralmente em 2026-12-20. A conciliação requisito a requisito está em [`BLUEPRINT_TRACEABILITY.md`](../BLUEPRINT_TRACEABILITY.md). Requisitos que o blueprint não define e este PRD acrescenta são **extensões propostas, pendentes de aprovação**. As divergências `GOV-15` (estado da organização e da assinatura) e `GOV-16` (escopo dos papéis) foram **decididas em 2026-12-20** e estão refletidas neste PRD |
| Implementação | Em andamento. O que está implementado, testado e aceito é registrado por microtarefa no [checklist](../PROJECT_CHECKLIST.md) |
| Validação com clientes | Nenhuma. Personas e dores são suposições ([Personas](PERSONAS.md)) |

Documentos relacionados: [Visão](PRODUCT_VISION.md) · [Jornadas](USER_JOURNEYS.md) ·
[Casos de uso](USE_CASES.md) · [Matriz de acesso](ACCESS_CONTROL_MATRIX.md) ·
[Regras de domínio](DOMAIN_RULES.md) · [Backlog](PRODUCT_BACKLOG.md) ·
[Hipóteses e métricas](HYPOTHESES_AND_METRICS.md) · [Riscos](PRODUCT_RISKS.md) ·
[Arquitetura](../architecture/ARCHITECTURE.md) · [ADRs](../adr/README.md)

## 2. Problema e objetivo

Pequenas equipes B2B gerenciam projetos em planilhas e ferramentas dispersas, sem controle de
permissões, sem rastreabilidade e sem visão de capacidade. O Nexus SaaS oferece uma plataforma
única na qual cada empresa opera isolada das demais, com papéis, projetos, tarefas, auditoria e
contratação self-service de plano.

**Critério de conclusão do P0:** duas organizações operando de maneira independente, sem acesso
cruzado, com jornadas completas e pagamentos homologados nos três meios (Pix, débito, crédito) em
sandbox.

## 3. Convenções

- **IDs estáveis.** `FR-<CAP>-NN` e `NFR-<AREA>-NN` não são renumerados. Requisito removido fica
  marcado como retirado, sem reutilização do ID.
- **Prioridade.** `P0`, `P1` e `P2` significam apenas prioridade de produto.
- **Personas.** OWNER, ADMIN, MANAGER, MEMBER, VIEWER, Integrador (integrador empresarial),
  Operação (quem opera a plataforma). "Todas" = os cinco papéis de organização.
- **Critério de aceite.** Formato Dado / Quando / Então. Cada critério deve virar ao menos um
  teste automatizado ou uma evidência de homologação.
- **Tenant.** Sinônimo técnico de organização.

| Código | Capacidade | Prioridade |
|---|---|---|
| IAM | Identity and Access Management | P0 |
| ORG | Organizations & Tenant Provisioning | P0 |
| ISO | Tenant Isolation | P0 |
| ACC | Memberships, Roles & Invitations | P0 |
| PRJ | Project Management | P0 |
| TSK | Task Management | P0 |
| ENT | Plans, Subscriptions & Quotas | P0 |
| AUD | Audit Trail | P0 |
| WEB | Web Frontend | P0 |
| PAY | Payment Processing | P0 |
| API | REST Standards & Contracts | P0 |
| OBS | Observability & Operations | P0 (básico) / P1 (ampliado) |
| CCH | Redis Cache | P1 |
| MSG | Transactional Outbox & Messaging | P1 |
| IMP | CSV Import | P1 |
| WHK | Integration Webhooks | P1 |
| FLG | Feature Flags | P1 |
| ENX | Enterprise Evolutions | P2 |

## 4. Requisitos funcionais — P0

### 4.1 IAM — Identity and Access Management

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-IAM-01 | Autenticação pelo Keycloak com Authorization Code + PKCE, conduzida pelo BFF | Todas | **Dado** um usuário não autenticado, **quando** acessa uma área protegida, **então** é redirecionado ao Keycloak e, após login válido, retorna autenticado à aplicação |
| FR-IAM-02 | Sessão de browser em cookie `HttpOnly`, `SameSite=Lax`, `Secure` em HTTPS; nenhum token acessível ao JavaScript | Todas | **Dado** um usuário autenticado, **quando** o JavaScript inspeciona `document.cookie`, `localStorage` e `sessionStorage`, **então** não encontra JWT nem o identificador de sessão |
| FR-IAM-03 | Renovação do identificador de sessão no login (proteção contra session fixation) | Todas | **Dado** um identificador de sessão anterior ao login, **quando** a autenticação é concluída, **então** o identificador é trocado e o anterior deixa de ser aceito |
| FR-IAM-04 | Logout encerra a sessão local e a sessão no provedor de identidade | Todas | **Dado** um usuário autenticado, **quando** faz logout, **então** o cookie antigo recebe `401` em qualquer chamada posterior e um novo acesso exige login |
| FR-IAM-05 | Proteção CSRF em todas as mutações do BFF | Todas | **Dado** uma sessão válida, **quando** uma requisição `POST`, `PATCH` ou `DELETE` chega sem token CSRF válido, **então** é rejeitada com `403` e nada é alterado |
| FR-IAM-06 | Requisição sem autenticação ou com sessão expirada é recusada | Todas | **Dado** uma sessão expirada ou ausente, **quando** uma rota protegida de `/app/api/v1` é chamada, **então** a resposta é `401` em Problem Details, sem dados de negócio |
| FR-IAM-07 | API de integração `/api/v1` aceita somente JWT Bearer válido (assinatura, expiração, issuer, audience) | Integrador | **Dado** um token com assinatura inválida, expirado, de outro issuer ou com audience incorreta, **quando** chama `/api/v1`, **então** recebe `401` |
| FR-IAM-08 | Autorização M2M por scopes | Integrador | **Dado** um token válido sem o scope exigido pela operação, **quando** chama o endpoint, **então** recebe `403` |
| FR-IAM-09 | Service principal atua somente em tenants aos quais foi vinculado | Integrador | **Dado** um service principal vinculado à organização A, **quando** chama um recurso da organização B, **então** recebe `404` e nenhum dado de B |
| FR-IAM-10 | Realm de desenvolvimento reproduzível, com usuários sintéticos e sem segredos versionados | Operação | **Dado** um ambiente limpo, **quando** o conjunto core do Compose é iniciado, **então** o realm, os clients e os usuários sintéticos existem sem passo manual e nenhuma credencial real está no repositório |

### 4.2 ORG — Organizations & Tenant Provisioning

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-ORG-01 | Provisionamento atômico: organização, identidade (se nova), membership OWNER, plano FREE, registro inicial de consumo e auditoria | OWNER | **Dado** um usuário autenticado, **quando** envia `POST /organizations` válido, **então** todos os registros existem após a resposta `201`; **e dado** uma falha em qualquer passo, **então** nenhum registro parcial permanece |
| FR-ORG-02 | Idempotência do provisionamento por `Idempotency-Key` | OWNER | **Dado** a mesma chave e o mesmo payload, **quando** a requisição é repetida (inclusive concorrentemente), **então** uma única organização existe e a resposta equivale à original; **dado** a mesma chave com payload diferente, **então** a resposta é `409` |
| FR-ORG-03 | Slug único em toda a plataforma | OWNER | **Dado** um slug já utilizado, **quando** outra organização é criada com ele, **então** a resposta é `409` e nada é criado |
| FR-ORG-04 | Uma identidade participa de várias organizações e lista apenas as suas | Todas | **Dado** uma identidade com memberships ativas em A e B, **quando** lista suas organizações, **então** vê exatamente A e B com o respectivo papel |
| FR-ORG-05 | Ciclo de vida `ACTIVE` / `SUSPENDED`. Organização suspensa tem as operações de negócio bloqueadas, com dados preservados; o estado da organização é independente do estado da assinatura (`GOV-15`) | Operação | **Dado** uma organização `SUSPENDED`, **quando** um membro tenta qualquer operação de negócio nela (leitura ou mutação de projetos, tarefas, membros, convites, plano, pagamentos ou auditoria), **então** recebe `403` com código de erro específico, os dados permanecem intactos e a assinatura não é alterada; **e quando** lista as suas organizações, **então** a organização aparece com o estado `SUSPENDED` |
| FR-ORG-06 | Atualização das configurações permitidas da organização (nome de exibição) | OWNER | **Dado** um OWNER, **quando** altera o nome, **então** a mudança é persistida e auditada; **dado** qualquer outro papel, **então** `403` |
| FR-ORG-07 | Identidade global identificada por issuer + subject | Todas | **Dado** dois logins do mesmo usuário, **quando** acessa a plataforma, **então** é reconhecido como a mesma identidade e não há registro duplicado |

### 4.3 ISO — Tenant Isolation

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-ISO-01 | Contexto de tenant derivado da rota e validado contra a membership ativa do principal | Todas | **Dado** um usuário sem membership ativa na organização da rota, **quando** chama qualquer recurso dela, **então** recebe `404`, independentemente de headers, claims, slug ou parâmetros enviados |
| FR-ISO-02 | Row-Level Security habilitada e forçada em todas as tabelas tenant-scoped, com políticas de leitura e de escrita | Todas | **Dado** uma transação com contexto da organização A, **quando** tenta ler, atualizar, inserir ou excluir linhas de B, **então** nenhuma linha é retornada ou modificada e inserções são rejeitadas |
| FR-ISO-03 | Fail-closed quando o contexto está ausente ou é inválido | Todas | **Dado** uma transação sem contexto de tenant ou com valor malformado, **quando** consulta tabelas tenant-scoped, **então** nenhuma linha é visível ou a operação falha; nunca há acesso amplo |
| FR-ISO-04 | O contexto é estritamente transacional e não vaza pelo pool de conexões | Todas | **Dado** a mesma conexão reutilizada em sequência por A e depois por B, **quando** B consulta, **então** não vê dados de A, inclusive após rollback por erro |
| FR-ISO-05 | Role de runtime sem `BYPASSRLS` e sem propriedade das tabelas; role de migrations separada | Operação | **Dado** o banco provisionado, **quando** os atributos das roles são inspecionados, **então** a role de runtime não possui `BYPASSRLS`, não é dona das tabelas protegidas e não pode alterar políticas |
| FR-ISO-06 | Integridade referencial por tenant (chaves estrangeiras compostas) | Todas | **Dado** um projeto de A, **quando** se tenta vincular a ele uma tarefa ou membro registrado em B, **então** o banco rejeita a operação |
| FR-ISO-07 | Lookups anteriores ao contexto (memberships da identidade, convite por token, cobrança por referência do provedor) são restritos e não genéricos | Todas | **Dado** a role de runtime, **quando** tenta consultar memberships de outra identidade ou varrer tenants fora das funções autorizadas, **então** não obtém dados |
| FR-ISO-08 | Revogação de membership tem efeito na requisição seguinte | OWNER, ADMIN | **Dado** um membro removido, **quando** faz a próxima chamada com a sessão ainda válida, **então** recebe `404` para os recursos daquela organização |

### 4.4 ACC — Memberships, Roles & Invitations

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-ACC-01 | Matriz de permissões centralizada, deny-by-default ([matriz](ACCESS_CONTROL_MATRIX.md)) | Todas | **Dado** qualquer combinação papel × ação, **quando** a ação não está explicitamente permitida, **então** a resposta é `403` e nada é alterado |
| FR-ACC-02 | Listagem de membros da organização, com papel e status; para o MEMBER, só a lista de colaboradores, com identificador público e nome de exibição (`GOV-25` A) | OWNER, ADMIN, MANAGER; MEMBER (só colaboradores) | **Dado** OWNER, ADMIN ou MANAGER, **quando** lista membros, **então** vê apenas membros da própria organização; **dado** um MEMBER, **então** a lista de membros responde `403` e a de colaboradores não traz papel, status nem e-mail; **dado** um VIEWER, **então** `403` nas duas |
| FR-ACC-03 | Criação de convite com token criptograficamente seguro, armazenado apenas como hash, com expiração e destinatário pretendido | OWNER, ADMIN | **Dado** um OWNER ou ADMIN, **quando** cria um convite, **então** o token em claro é devolvido uma única vez, o banco guarda somente o hash e o convite tem data de expiração |
| FR-ACC-04 | ADMIN convida para qualquer papel, exceto OWNER (`GOV-16`) | ADMIN | **Dado** um ADMIN, **quando** tenta convidar como OWNER, **então** recebe `403`; **quando** convida como ADMIN, MANAGER, MEMBER ou VIEWER, **então** o convite é criado |
| FR-ACC-05 | Aceite de convite: uso único, dentro da validade, pela identidade destinatária com e-mail verificado pelo provedor de identidade (`GOV-30`), no tenant correto | Convidado | **Dado** um convite válido, **quando** o destinatário autenticado aceita, **então** recebe a membership com o papel do convite; **dado** convite expirado, revogado, já usado ou aceito por outra identidade, ou uma identidade sem e-mail verificado, **então** o aceite é recusado sem criar membership |
| FR-ACC-06 | Aceite concorrente cria no máximo uma membership | Convidado | **Dado** duas requisições simultâneas de aceite do mesmo token, **quando** ambas são processadas, **então** exatamente uma tem sucesso |
| FR-ACC-07 | Revogação de convite pendente | OWNER, ADMIN | **Dado** um convite pendente, **quando** é revogado, **então** não pode mais ser aceito |
| FR-ACC-08 | Alteração de papel conforme a matriz | OWNER, ADMIN | **Dado** um ADMIN, **quando** tenta alterar o papel de um OWNER ou promover alguém a OWNER, **então** recebe `403`; **quando** altera o papel de um membro não-owner (inclusive outro ADMIN) para ADMIN, MANAGER, MEMBER ou VIEWER, **então** a alteração é aplicada (`GOV-16`) |
| FR-ACC-09 | Remoção de membro conforme a matriz | OWNER, ADMIN | **Dado** um membro removido, **quando** a operação conclui, **então** a membership deixa de ser ativa e o acesso cessa (FR-ISO-08) |
| FR-ACC-10 | A organização nunca fica sem OWNER | OWNER | **Dado** uma organização com um único OWNER, **quando** se tenta removê-lo ou rebaixá-lo (inclusive em requisições concorrentes), **então** a operação é recusada com `409` |
| FR-ACC-11 | Nenhuma escalada de privilégios | Todas | **Dado** qualquer papel, **quando** tenta conceder a si ou a terceiros um papel acima do que a matriz lhe permite conceder, **então** recebe `403` |
| FR-ACC-12 | Tokens de convite nunca aparecem em logs nem em auditoria | Operação | **Dado** o fluxo completo de convite, **quando** logs e auditoria são inspecionados, **então** nenhum token em claro é encontrado |

### 4.5 PRJ — Project Management

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-PRJ-01 | Criação de projeto dentro da quota do plano | OWNER, ADMIN, MANAGER | **Dado** quota disponível, **quando** um papel autorizado cria um projeto, **então** recebe `201` com `ETag`, o consumo é incrementado e o evento é auditado na mesma transação |
| FR-PRJ-02 | Quem cria um projeto é atribuído automaticamente a ele, qualquer que seja o papel | OWNER, ADMIN, MANAGER | **Dado** um MANAGER que cria um projeto, **quando** lista seus projetos, **então** o novo projeto aparece |
| FR-PRJ-03 | Listagem de projetos com paginação por cursor, limitada à visibilidade do papel | Todas | **Dado** OWNER ou ADMIN, **quando** lista, **então** vê todos os projetos da organização; **dado** MANAGER, MEMBER ou VIEWER, **então** vê apenas projetos em que está atribuído |
| FR-PRJ-04 | Consulta de projeto | Todas | **Dado** um projeto não visível ao usuário ou de outro tenant, **quando** é consultado, **então** a resposta é `404` |
| FR-PRJ-05 | Atualização de projeto com `ETag` / `If-Match` | OWNER, ADMIN, MANAGER (atribuído) | **Dado** um `If-Match` desatualizado, **quando** o projeto é atualizado, **então** a resposta é `412` e nenhuma alteração é perdida ou sobrescrita |
| FR-PRJ-06 | Atribuição e remoção de membros do projeto | OWNER, ADMIN, MANAGER (atribuído) | **Dado** uma identidade sem membership ativa na organização, **quando** se tenta atribuí-la ao projeto, **então** a operação é recusada |
| FR-PRJ-07 | Arquivamento (`DELETE` = arquivar), preservando histórico e liberando quota | OWNER, ADMIN, MANAGER (atribuído) | **Dado** um projeto ativo, **quando** é arquivado, **então** continua consultável, deixa de contar na quota e o evento é auditado |
| FR-PRJ-08 | Projeto arquivado recusa operações incompatíveis | Todas | **Dado** um projeto arquivado, **quando** se tenta atualizá-lo, atribuir membros ou criar tarefas, **então** a resposta é `409` |
| FR-PRJ-09 | Histórico básico do projeto (criação, alterações relevantes, arquivamento). **Ainda não implementado:** registrado como microtarefa `PRJ-06` no [checklist](../PROJECT_CHECKLIST.md) | OWNER, ADMIN, MANAGER (atribuído) | **Dado** um projeto com alterações, **quando** o histórico é consultado, **então** as ações aparecem em ordem cronológica com autor e data |

### 4.6 TSK — Task Management

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-TSK-01 | Criação de tarefa em projeto ativo | OWNER, ADMIN, MANAGER (atribuído) | **Dado** um projeto ativo, **quando** um papel autorizado cria uma tarefa, **então** ela nasce em `TODO` e pertence ao projeto e ao tenant da rota |
| FR-TSK-02 | Listagem e consulta de tarefas do projeto | Todas (com acesso ao projeto) | **Dado** uma tarefa de outro projeto ou tenant, **quando** é consultada pela rota do projeto atual, **então** a resposta é `404` |
| FR-TSK-03 | Atribuição de responsável restrita a membros autorizados do projeto; VIEWER nunca é responsável (`TSK-03`, [regra 7](DOMAIN_RULES.md)) | OWNER, ADMIN, MANAGER (atribuído) | **Dado** uma identidade que não é membro do projeto, **quando** é indicada como responsável, **então** a operação é recusada |
| FR-TSK-04 | Atualização de tarefa com `ETag` / `If-Match` | OWNER, ADMIN, MANAGER (atribuído), MEMBER (responsável) | **Dado** duas atualizações concorrentes com o mesmo `If-Match`, **quando** processadas, **então** uma tem sucesso e a outra recebe `412` |
| FR-TSK-05 | Transições de estado conforme a máquina de estados ([regras](DOMAIN_RULES.md)) | Idem FR-TSK-04 | **Dado** uma tarefa em `TODO`, **quando** se tenta levá-la diretamente a `DONE`, **então** a transição é recusada |
| FR-TSK-06 | MEMBER altera apenas tarefas atribuídas a si, e apenas o estado (o progresso é o próprio estado; `GOV-05`, 2026-12-25) | MEMBER | **Dado** um MEMBER, **quando** tenta alterar tarefa de outra pessoa ou reatribuir uma tarefa, **então** recebe `403` |
| FR-TSK-07 | Tarefas de projeto arquivado são somente leitura | Todas | **Dado** um projeto arquivado, **quando** se tenta alterar uma tarefa, **então** a resposta é `409` |

### 4.7 ENT — Plans, Subscriptions & Quotas

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-ENT-01 | Catálogo de planos controlado pelo backend: FREE (até 5 projetos ativos, sem cobrança) e PRO (até 50 projetos ativos) | Todas | **Dado** qualquer requisição, **quando** envia preço, limite ou período próprios, **então** esses valores são ignorados ou rejeitados; valem os do catálogo |
| FR-ENT-02 | Organização nova recebe FREE no provisionamento | OWNER | **Dado** uma organização recém-criada, **quando** o plano é consultado, **então** é FREE com consumo zero |
| FR-ENT-03 | Quota aplicada de forma atômica na criação de projeto | OWNER, ADMIN, MANAGER | **Dado** 5 vagas restantes e 20 requisições simultâneas de criação, **quando** todas são processadas, **então** exatamente 5 têm sucesso, 15 são rejeitadas por quota e o consumo final é consistente |
| FR-ENT-04 | Rejeição por quota é explícita e orientada | OWNER, ADMIN, MANAGER | **Dado** a quota esgotada, **quando** se tenta criar um projeto, **então** a resposta tem código de erro específico de quota, sem criar o projeto |
| FR-ENT-05 | Consulta de plano vigente, limite, consumo e validade: `GET /organizations/{tenantId}/usage` (quota e consumo) e `GET /organizations/{tenantId}/subscription` (plano atual e validade) | Todas | **Dado** qualquer membro, **quando** consulta o plano, **então** vê plano, limite, consumo e data de fim do período (se PRO), com valores reais do backend |
| FR-ENT-06 | PRO é ativado exclusivamente por pagamento confirmado | OWNER | **Dado** uma organização FREE, **quando** não existe pagamento confirmado, **então** nenhum caminho da API eleva o plano a PRO |
| FR-ENT-07 | Expiração do PRO preserva dados e retorna às restrições do FREE; a expiração é derivada do período, não é um estado armazenado (`GOV-15`) | OWNER | **Dado** um PRO expirado com 12 projetos ativos, **quando** se tenta criar outro, **então** a criação é bloqueada; nenhum projeto, tarefa ou histórico é excluído ou arquivado automaticamente; os projetos e tarefas existentes continuam legíveis e editáveis; e a criação volta a ser permitida quando o consumo fica abaixo do limite FREE (arquivando projetos) ou quando o PRO é renovado |
| FR-ENT-08 | Mudanças de assinatura são auditadas | OWNER, ADMIN | **Dado** uma ativação ou expiração, **quando** a auditoria é consultada, **então** o evento aparece com data e ator (usuário ou sistema) |

### 4.8 AUD — Audit Trail

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-AUD-01 | Registro append-only de ações de negócio: provisionamento, convites, aceite, papéis, revogações, projetos, arquivamento, alterações relevantes de tarefas, contratação, confirmação de pagamento, mudanças de assinatura | OWNER, ADMIN | **Dado** uma ação auditável concluída, **quando** a transação confirma, **então** existe um evento com tenant, ator, ação, recurso, data e correlation ID; **dado** rollback da ação, **então** o evento não existe |
| FR-AUD-02 | Consulta paginada e autorizada: `GET /organizations/{tenantId}/audit` | OWNER, ADMIN | **Dado** OWNER ou ADMIN, **quando** consulta, **então** recebe apenas eventos da própria organização, paginados, e nenhum de pagamento (`GOV-25`); **dado** outro papel, **então** `403` |
| FR-AUD-03 | Eventos não contêm dados sensíveis | Operação | **Dado** qualquer evento, **quando** é inspecionado, **então** não há senha, token, cookie, secret, CVV, número completo de cartão nem payload sensível |
| FR-AUD-04 | Registros de auditoria são imutáveis para a aplicação | Operação | **Dado** a role de runtime, **quando** tenta `UPDATE` ou `DELETE` em eventos de auditoria, **então** o banco rejeita |

### 4.9 WEB — Web Frontend

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-WEB-01 | Landing page e página de apresentação do produto | Visitante | **Dado** um visitante não autenticado, **quando** acessa a raiz, **então** vê a apresentação e um caminho claro para entrar |
| FR-WEB-02 | Login integrado ao Keycloak e onboarding da organização | OWNER | **Dado** um usuário autenticado sem organização, **quando** entra, **então** é conduzido à criação da organização e, ao concluir, ao dashboard |
| FR-WEB-03 | Dashboard com dados reais, conforme o que o papel pode ler: projetos ativos, tarefas (pendentes, em andamento, bloqueadas, concluídas e atrasadas), membros, uso de quota, plano vigente, atividades recentes para OWNER e ADMIN e primeiros passos de uma organização nova | Todas | **Dado** uma organização sem dados, **quando** o dashboard carrega, **então** exibe o que fazer primeiro ou estados vazios, nunca números fictícios; **dado** um papel que lê só os próprios projetos, **então** os números cobrem só esses projetos, e a tela diz isso |
| FR-WEB-04 | Seletor de organização e identificação permanente do tenant atual | Todas | **Dado** um usuário com duas organizações, **quando** troca de organização, **então** todos os dados exibidos passam a ser da nova e o nome dela fica visível em todas as telas |
| FR-WEB-05 | Gestão de membros e convites | OWNER, ADMIN | **Dado** um papel sem permissão, **quando** acessa a tela, **então** as ações ficam ocultas e uma chamada direta recebe `403` do backend |
| FR-WEB-06 | Gestão de projetos, detalhes do projeto e tarefas | Todas (conforme papel) | **Dado** uma resposta `412`, **quando** o usuário salva, **então** a interface informa o conflito e oferece recarregar, sem perder silenciosamente a edição |
| FR-WEB-07 | Área de planos, consumo e limites | Todas | **Dado** qualquer membro, **quando** abre planos, **então** vê FREE e PRO comparados, consumo e limite; somente o OWNER vê a ação de contratar |
| FR-WEB-08 | Checkout, acompanhamento e histórico de pagamentos | OWNER | **Dado** uma cobrança Pix pendente, **quando** o OWNER recarrega ou reabre a página, **então** a mesma cobrança é recuperada com QR Code, copia e cola, valor, validade e status |
| FR-WEB-09 | Auditoria e configurações permitidas da organização | OWNER, ADMIN | **Dado** OWNER ou ADMIN, **quando** abre a auditoria, **então** navega pelos eventos com paginação |
| FR-WEB-10 | Estados de carregamento, sucesso, erro, vazio e acesso negado; prevenção de envio duplicado | Todas | **Dado** um formulário em envio, **quando** o usuário clica novamente, **então** nenhuma segunda requisição é emitida |
| FR-WEB-11 | Conteúdo não confiável é sempre escapado; Content Security Policy ativa | Todas | **Dado** um nome de projeto contendo marcação HTML ou script, **quando** é exibido, **então** aparece como texto e nenhum script executa |

### 4.10 PAY — Payment Processing

O mapeamento entre os estados internos e os estados oficiais do PagBank foi **validado na
documentação oficial** em 2026-12-20 e reconferido em 2026-12-29
([ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 4 e "Validação documental do
contrato PagBank"). **Não foi provado em sandbox**: a integração só é considerada homologada
depois das provas listadas no ADR (`PAY-00`).

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-PAY-01 | Somente OWNER inicia a contratação do PRO | OWNER | **Dado** um ADMIN, MANAGER, MEMBER ou VIEWER, **quando** chama `POST /app/api/v1/organizations/{tenantId}/payments`, **então** recebe `403` e nenhuma cobrança é criada |
| FR-PAY-02 | Valor, moeda (BRL), plano e período vêm do catálogo do backend | OWNER | **Dado** uma requisição com valor adulterado, **quando** a cobrança é criada, **então** o valor cobrado é o do catálogo |
| FR-PAY-03 | Resumo da contratação antes da confirmação | OWNER | **Dado** o OWNER na área de planos, **quando** escolhe contratar, **então** vê organização, plano, limite, período de acesso, total em reais e as três opções de pagamento antes de escolher o meio; **e dado** que desiste, **quando** volta ao painel, **então** nenhuma configuração da organização é perdida e nenhuma cobrança foi criada |
| FR-PAY-04 | Pagamento via Pix: QR Code, copia e cola, botão de copiar, valor, validade e status | OWNER | **Dado** uma cobrança Pix criada, **quando** a tela é exibida, **então** todos os elementos estão presentes e o status é atualizado de forma controlada |
| FR-PAY-05 | Pagamento via cartão de débito com autenticação 3DS | OWNER | **Dado** um cartão de teste que exige desafio, **quando** o OWNER conclui a autenticação, **então** o pagamento segue para processamento; **dado** recusa, **então** o plano permanece inalterado e outro meio pode ser escolhido |
| FR-PAY-06 | Pagamento via cartão de crédito à vista | OWNER | **Dado** um cartão de teste aprovado, **quando** o pagamento é confirmado pelo provedor, **então** o PRO é ativado; **dado** recusa, **então** o plano permanece inalterado |
| FR-PAY-07 | Dados de cartão protegidos pelo mecanismo oficial do provedor; nunca persistidos nem registrados | OWNER | **Dado** um pagamento com cartão, **quando** banco, logs e auditoria são inspecionados, **então** não há número completo de cartão nem CVV |
| FR-PAY-08 | Idempotência persistida na criação de cobrança | OWNER | **Dado** clique duplo, retry ou reenvio com a mesma `Idempotency-Key` e mesmo payload, **quando** processados (inclusive concorrentemente), **então** existe uma única cobrança; **dado** payload diferente, **então** `409` |
| FR-PAY-09 | Nova cobrança respeita o estado da anterior | OWNER | **Dado** uma cobrança já confirmada para o período vigente, **quando** o OWNER tenta contratar novamente, **então** nenhuma cobrança nova é gerada e a situação atual é informada; **dado** uma cobrança em aberto por um meio, **quando** o OWNER escolhe outro, **então** o provedor é consultado antes e a nova só é gerada se a anterior terminou sem dinheiro (`R-20`) |
| FR-PAY-10 | Consulta e retomada da cobrança: `GET /app/api/v1/organizations/{tenantId}/payments/{paymentId}` | OWNER | **Dado** uma cobrança de outro tenant, **quando** é consultada, **então** a resposta é `404` |
| FR-PAY-11 | Histórico de pagamentos da organização | OWNER | **Dado** o OWNER, **quando** abre o histórico, **então** vê as cobranças da organização com método, valor, status e datas; outros papéis recebem `403` |
| FR-PAY-12 | Endpoint isolado para notificações financeiras, com autenticidade validada pelo mecanismo oficial do provedor | Sistema | **Dado** uma notificação que não passa na validação de autenticidade, **quando** é recebida, **então** é rejeitada sem alterar nenhum estado |
| FR-PAY-13 | Confirmação por consulta autenticada ao provedor antes de ativar o PRO, conferindo referência, identificador, valor, moeda e status | Sistema | **Dado** uma notificação de pagamento com valor ou moeda divergente da cobrança original, **quando** é verificada, **então** o PRO não é ativado e a divergência é registrada |
| FR-PAY-14 | O tenant da cobrança vem da associação interna criada na contratação, nunca do conteúdo da notificação | Sistema | **Dado** uma notificação que indica outro tenant, **quando** é processada, **então** somente o tenant associado internamente à cobrança é considerado |
| FR-PAY-15 | Ativação única e transacional do PRO: confirmar pagamento, registrar assinatura e período, atualizar entitlements e auditar em uma única transação | Sistema | **Dado** notificações duplicadas, fora de ordem ou confirmações concorrentes, **quando** processadas, **então** o PRO é ativado exatamente uma vez; **dado** falha ao atualizar a assinatura, **então** o pagamento não fica marcado como confirmado sem a ativação correspondente |
| FR-PAY-16 | Resultado desconhecido (timeout, resposta perdida) é reconciliado por consulta antes de nova tentativa | Sistema | **Dado** um timeout na criação junto ao provedor, **quando** o OWNER tenta novamente, **então** o sistema consulta/reconcilia a cobrança original e não gera uma segunda cobrança enquanto o resultado for desconhecido |
| FR-PAY-17 | Pix pendente ou expirado não ativa o PRO | OWNER | **Dado** uma cobrança Pix não paga até a validade, **quando** expira, **então** o status reflete a expiração e o plano permanece FREE |
| FR-PAY-18 | Suítes automatizadas normais nunca chamam o provedor | Operação | **Dado** a execução padrão dos testes, **quando** conclui, **então** nenhuma requisição saiu para o PagBank; a homologação em sandbox é uma execução separada e explícita |
| FR-PAY-19 | Minimização dos dados do pagador (`GOV-19`): o checkout coleta somente os campos que o contrato oficial do provedor exige para o meio de pagamento escolhido, repassa-os ao provedor e não os persiste nem registra ([ADR-007, seção 10](../adr/ADR-007-payment-integration-strategy.md)) | OWNER | **Dado** um pagamento concluído por qualquer meio, **quando** as tabelas de pagamento, os logs e a auditoria são inspecionados, **então** não contêm documento, telefone, endereço nem outro dado do pagador informado no checkout; **dado** um pagamento por Pix ou cartão de crédito, **quando** o checkout é exibido, **então** não pede telefone nem endereço |

### 4.11 API — REST Standards & Contracts

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-API-01 | Superfícies versionadas: `/app/api/v1` (BFF) e `/api/v1` (integração), delegando aos mesmos casos de uso. No P0, `/api/v1` só lê projetos e tarefas (`GOV-34`), por casos de uso próprios sobre as mesmas consultas ([API de integração](../architecture/INTEGRATION_API.md)) | Integrador, Todas | **Dado** a mesma operação nas duas superfícies, **quando** executada com autorização equivalente, **então** o efeito de negócio é o mesmo |
| FR-API-02 | Erros em Problem Details (RFC 9457) com `type`, `title`, `status`, `detail`, `instance` e extensões `code`, `correlationId`, `details` | Integrador | **Dado** qualquer erro, **quando** a resposta é inspecionada, **então** tem `application/problem+json`, sem stack trace, SQL, segredos ou dados de outro tenant |
| FR-API-03 | Uso consistente de códigos HTTP (200, 201, 202, 204, 400, 401, 403, 404, 405, 406, 409, 412, 413, 415, 422, 428, 429, 500, 503) | Integrador | **Dado** cada classe de situação documentada, **quando** ocorre, **então** o código retornado é o documentado no OpenAPI ou, para `405`, `406`, `415` e `500`, no [catálogo de erros](../api/ERROR_CATALOG.md) |
| FR-API-04 | Paginação por cursor nas listagens de projetos: ordenação determinística, limite padrão e máximo, cursor validado | Integrador, Todas | **Dado** um cursor adulterado ou emitido para outro tenant, **quando** é usado, **então** a resposta é `400` e nenhum dado de outro tenant é exposto |
| FR-API-05 | `ETag`, `If-Match` e `Idempotency-Key` como contrato padrão de concorrência e idempotência | Integrador | **Dado** uma mutação que exige `If-Match`, **quando** o header está ausente, **então** a resposta indica a pré-condição obrigatória conforme documentado |
| FR-API-06 | OpenAPI 3.1 publicado e fiel ao comportamento | Integrador | **Dado** o contrato publicado, **quando** comparado ao comportamento em execução por teste automatizado, **então** não há divergência de rotas, códigos ou esquemas |

### 4.12 OBS — Observability & Operations (básico)

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-OBS-01 | Health checks de liveness e readiness (incluindo banco) | Operação | **Dado** o banco indisponível, **quando** a readiness é consultada, **então** reporta indisponibilidade |
| FR-OBS-02 | Métricas técnicas: taxa de requisições, erros, duração (p50, p95, p99), pool de conexões | Operação | **Dado** tráfego na aplicação, **quando** o endpoint de métricas é consultado, **então** as séries existem sem labels de alta cardinalidade (nenhum tenant ID bruto) |
| FR-OBS-03 | Métricas de negócio: organizações provisionadas, convites aceitos, projetos criados, quota rejeitada, tarefas concluídas, pagamentos iniciados/confirmados/recusados | Operação, Produto | **Dado** cada evento de negócio, **quando** ocorre, **então** o contador correspondente é incrementado |
| FR-OBS-04 | Logs estruturados com correlation ID e trace ID, com dados sensíveis redigidos | Operação | **Dado** uma requisição, **quando** seus logs são inspecionados, **então** compartilham o mesmo correlation ID e não contêm tokens, cookies ou dados de cartão |
| FR-OBS-05 | Runbooks para os incidentes previstos (suspeita de vazamento cross-tenant — conter e preservar evidências —, noisy neighbor, falha de quota, pagamento não confirmado, falha de banco, falha de migration, backup e restore) | Operação | **Dado** um runbook, **quando** é seguido em ambiente de laboratório, **então** os passos são executáveis e produzem o resultado descrito |
| FR-OBS-06 | Dashboards Grafana do P0 (saúde, RED por rota, rejeições de autorização, PostgreSQL, pool, pagamentos, quotas) e tracing distribuído, no profile de observabilidade | Operação | **Dado** o profile de observabilidade ativo, **quando** há tráfego, **então** cada dashboard exibe dados reais |

## 5. Requisitos funcionais — P1

Iniciados somente após a aprovação dos requisitos críticos do P0.

| ID | Requisito | Persona | Critério de aceite |
|---|---|---|---|
| FR-OBS-07 | Painéis de Redis, RabbitMQ, backlog do outbox e DLQ | Operação | **Dado** mensageria e cache ativos, **quando** há backlog ou mensagem em DLQ, **então** o painel exibe o valor real |
| FR-CCH-01 | Cache de leitura com chaves tenant-scoped, TTL e invalidação | Todas | **Dado** dados de A em cache, **quando** B consulta o mesmo recurso lógico, **então** nunca recebe a entrada de A |
| FR-CCH-02 | Indisponibilidade do Redis não derruba a aplicação | Todas | **Dado** o Redis fora do ar, **quando** uma leitura é feita, **então** o dado vem do PostgreSQL |
| FR-CCH-03 | Redis nunca decide autorização, membership, confirmação financeira ou quota | Todas | **Dado** um membro revogado com entradas ainda em cache, **quando** acessa, **então** é negado com base no PostgreSQL |
| FR-CCH-04 | Métricas de hit/miss e comparação de desempenho antes/depois | Operação | **Dado** uma alegação de melhoria, **quando** é registrada, **então** há medição antes e depois no mesmo cenário |
| FR-MSG-01 | Evento de negócio gravado na outbox na mesma transação da operação | Sistema | **Dado** rollback da operação, **quando** a outbox é inspecionada, **então** o evento não existe |
| FR-MSG-02 | Relay publica com confirmação do broker, retries e sem perda | Sistema | **Dado** o broker indisponível, **quando** volta, **então** os eventos pendentes são publicados |
| FR-MSG-03 | Consumers idempotentes, com deduplicação e validação de envelope e tenant | Sistema | **Dado** o mesmo evento entregue duas vezes, **quando** processado, **então** o efeito ocorre uma única vez |
| FR-MSG-04 | Dead Letter Queue e replay autorizado | Operação | **Dado** um evento que falha além do limite de tentativas, **quando** vai para a DLQ, **então** pode ser reprocessado por operação autorizada e auditada |
| FR-IMP-01 | Upload autorizado de CSV de projetos e tarefas, com limites de tamanho e validação de colunas | OWNER, ADMIN, MANAGER | **Dado** um arquivo acima do limite ou com colunas inválidas, **quando** enviado, **então** é rejeitado com motivo claro |
| FR-IMP-02 | Dry-run com relatório de linhas aprovadas e rejeitadas | OWNER, ADMIN, MANAGER | **Dado** um dry-run, **quando** conclui, **então** nada é persistido e o relatório lista cada rejeição com motivo |
| FR-IMP-03 | Importação respeita quota, duplicidades e a política de atomicidade definida | OWNER, ADMIN, MANAGER | **Dado** um arquivo que excederia a quota, **quando** importado, **então** o comportamento segue a política documentada e a quota nunca é ultrapassada |
| FR-IMP-04 | Relatórios exportados protegidos contra formula injection | OWNER, ADMIN, MANAGER | **Dado** uma célula iniciada por `=`, `+`, `-` ou `@`, **quando** exportada, **então** é neutralizada |
| FR-WHK-01 | Cadastro de endpoints de webhook por organização, com allowlist e proteção SSRF | OWNER, Integrador | **Dado** um destino interno, de loopback ou que redireciona para rede interna, **quando** cadastrado ou chamado, **então** é recusado |
| FR-WHK-02 | Entregas assinadas com HMAC, timestamp e identificador único de evento | Integrador | **Dado** uma entrega, **quando** o receptor valida assinatura e timestamp, **então** consegue detectar adulteração e replay |
| FR-WHK-03 | Rotação de secrets, timeout, retry, DLQ e auditoria de entregas | OWNER, Integrador | **Dado** um destino indisponível, **quando** as tentativas se esgotam, **então** a entrega vai para DLQ e o histórico registra cada tentativa |
| FR-FLG-01 | Feature flags por organização, persistidas e auditadas | Operação | **Dado** uma flag ativa em A e inativa em B, **quando** avaliada, **então** cada organização recebe o próprio valor |
| FR-FLG-02 | Flag não substitui autorização e tem comportamento previsível em falha | Todas | **Dado** uma flag ativa, **quando** um papel sem permissão tenta a ação, **então** continua negado |

## 6. Requisitos funcionais — P2

Implementados somente mediante ADR específico, critério de aceite e experimento isolado.

| ID | Requisito | Persona | Critério de aceite (a detalhar no ADR) |
|---|---|---|---|
| FR-ENX-01 | SSO por tenant (federação com provedor de identidade do cliente) | OWNER, ADMIN | **Dado** uma organização com SSO configurado, **quando** seus usuários entram, **então** autenticam no provedor da organização sem afetar outras |
| FR-ENX-02 | ABAC avançado, preservando deny-by-default | OWNER, ADMIN | **Dado** uma política por atributo, **quando** nenhum atributo autoriza, **então** a ação é negada |
| FR-ENX-03 | Armazenamento de arquivos e relatórios em S3 com isolamento por tenant | Todas | **Dado** uma URL temporária de A, **quando** usada para acessar objeto de B, **então** falha |
| FR-ENX-04 | Infraestrutura como código (Terraform), sem provisionar recursos faturáveis sem autorização | Operação | **Dado** os módulos, **quando** validados (`plan`), **então** descrevem a topologia sem aplicar nada |
| FR-ENX-05 | Experimento documentado de execução em Kubernetes | Operação | **Dado** o experimento, **quando** executado em ambiente isolado, **então** readiness, liveness e rolling update são demonstrados; Kubernetes não é requisito do ambiente local |

## 7. Requisitos não funcionais

| ID | Requisito | Prioridade | Persona | Critério de aceite |
|---|---|---|---|---|
| NFR-SEC-01 | Zero acesso cruzado entre tenants | P0 | Todas | **Dado** a suíte adversarial de isolamento em PostgreSQL real, **quando** executada, **então** nenhuma tentativa lê ou modifica dados não autorizados |
| NFR-SEC-02 | Nenhum segredo no repositório | P0 | Operação | **Dado** o histórico Git, **quando** analisado por scanner de segredos, **então** não há achados |
| NFR-SEC-03 | Nenhum JWT em `localStorage` ou `sessionStorage` | P0 | Todas | **Dado** o frontend em execução, **quando** os storages são inspecionados em teste automatizado, **então** não contêm tokens |
| NFR-SEC-04 | Content Security Policy e cabeçalhos de segurança aplicados. A rota de checkout tem política dedicada e mínima, sem fonte curinga, `unsafe-inline` ou `unsafe-eval`, com as origens do provedor listadas por diretiva (`GOV-20`; lista validada em sandbox na capacidade de checkout, [ADR-010](../adr/ADR-010-framework-free-frontend.md)) | P0 | Todas | **Dado** qualquer página, **quando** a resposta é inspecionada, **então** a CSP está presente e scripts inline não autorizados são bloqueados; **dado** a rota de checkout, **então** a política contém somente as origens aprovadas do provedor; **dado** qualquer outra rota, **então** não contém origem externa |
| NFR-SEC-05 | Dependências e imagens verificadas (CodeQL, Gitleaks, Trivy, SBOM CycloneDX) | P0 | Operação | **Dado** um pull request, **quando** os scanners rodam, **então** achados críticos bloqueiam o merge |
| NFR-SEC-06 | Logs e auditoria sem dados sensíveis | P0 | Operação | **Dado** os logs de uma jornada completa, **quando** varridos por padrões de token, cookie, cartão e dados do pagador (documento, telefone, endereço), **então** não há ocorrências |
| NFR-SEC-07 | Dados de cartão não trafegam em claro pelo backend nem são armazenados; nenhuma certificação PCI DSS é alegada | P0 | OWNER | **Dado** o fluxo de cartão, **quando** o tráfego para o backend é inspecionado, **então** contém apenas o artefato protegido pelo mecanismo do provedor |
| NFR-SEC-08 | Consultas sempre parametrizadas | P0 | Operação | **Dado** entradas com metacaracteres SQL, **quando** enviadas, **então** são tratadas como dado |
| NFR-PERF-01 | **Hipótese de laboratório:** 50 requisições por segundo durante 10 minutos, com p95 de leitura ≤ 200 ms | P0 | Todas | **Dado** o cenário k6 documentado (hardware, dataset, warm-up, commit), **quando** executado, **então** o resultado medido é registrado e comparado à hipótese; a meta não é resultado obtido |
| NFR-PERF-02 | Listagens sempre paginadas, com limite padrão e máximo | P0 | Integrador | **Dado** um limite acima do máximo, **quando** solicitado, **então** é rejeitado ou reduzido conforme documentado |
| NFR-PERF-03 | Ausência de consultas N+1 nas listagens | P0 | Todas | **Dado** uma listagem, **quando** o número de consultas é medido em teste, **então** não cresce com o número de itens |
| NFR-REL-01 | Atomicidade das operações compostas (provisionamento, criação com quota, ativação financeira) | P0 | Todas | **Dado** falha injetada em qualquer passo, **quando** a operação termina, **então** nenhum estado parcial permanece |
| NFR-REL-02 | Correção sob concorrência (quota, aceite de convite, último OWNER, confirmação de pagamento) | P0 | Todas | **Dado** os testes de concorrência em PostgreSQL real, **quando** executados repetidamente, **então** as invariantes se mantêm em todas as execuções |
| NFR-REL-03 | Reinício da aplicação preserva os dados | P0 | Todas | **Dado** dados criados, **quando** a aplicação reinicia, **então** permanecem íntegros |
| NFR-REL-04 | Backup e restore reais do PostgreSQL, com RTO e RPO medidos no cenário | P0 | Operação | **Dado** um backup, **quando** restaurado em ambiente isolado, **então** dados, organizações e RLS são validados e os tempos são registrados |
| NFR-REL-05 | Entrega assíncrona at-least-once, sem prometer exactly-once | P1 | Sistema | **Dado** falhas no relay ou no consumer, **quando** recuperados, **então** nenhum evento é perdido e duplicatas são toleradas |
| NFR-OPS-01 | Conjunto core do Compose (aplicação, PostgreSQL, Keycloak, frontend) executável em máquina com 4 GB de RAM | P0 | Operação | **Dado** os limites de memória definidos, **quando** o ambiente sobe, **então** todos os serviços ficam saudáveis; suítes pesadas rodam em CI e isso é informado |
| NFR-OPS-02 | Pipeline com gates bloqueantes (build, testes, arquitetura, formatação, scanners, frontend) | P0 | Operação | **Dado** um gate vermelho, **quando** o pull request é avaliado, **então** o merge é bloqueado |
| NFR-OPS-03 | Versões e imagens fixadas; sem `latest`, `SNAPSHOT` ou versões dinâmicas | P0 | Operação | **Dado** os arquivos de build e compose, **quando** verificados, **então** todas as versões são exatas |
| NFR-OPS-04 | Migrations versionadas e forward-only | P0 | Operação | **Dado** um banco na versão anterior, **quando** a nova versão sobe, **então** as migrations aplicam sem alterar changesets já aplicados |
| NFR-UX-01 | Interface responsiva em desktop e mobile | P0 | Todas | **Dado** as jornadas principais, **quando** executadas em viewport desktop e mobile (Playwright), **então** concluem com sucesso |
| NFR-UX-02 | Acessibilidade: navegação por teclado, rótulos, contraste e foco visível (alvo WCAG 2.1 AA — suposição a confirmar) | P0 | Todas | **Dado** as telas principais, **quando** auditadas, **então** não há violações críticas |
| NFR-UX-03 | Feedback de ações e confirmação de operações relevantes | P0 | Todas | **Dado** uma ação destrutiva ou financeira, **quando** acionada, **então** exige confirmação explícita e informa o resultado |
| NFR-UX-04 | Mensagens de erro compreensíveis, em PT-BR, sem detalhes técnicos internos | P0 | Todas | **Dado** um erro, **quando** exibido, **então** diz o que aconteceu e o que o usuário pode fazer |
| NFR-MNT-01 | Regras arquiteturais verificadas automaticamente (ArchUnit) | P0 | Operação | **Dado** uma dependência proibida entre camadas ou módulos, **quando** o build roda, **então** falha |
| NFR-MNT-02 | Formatação padronizada (Spotless + Google Java Format; lint no frontend) | P0 | Operação | **Dado** código fora do padrão, **quando** o build roda, **então** falha |
| NFR-MNT-03 | Decisões arquiteturais registradas em ADR com alternativas e consequências | P0 | Operação | **Dado** uma decisão relevante, **quando** implementada, **então** existe ADR correspondente |
| NFR-MNT-04 | Cobertura de testes definida por criticidade, não por percentual único | P0 | Operação | **Dado** isolamento, autorização, quota e pagamentos, **quando** a estratégia de testes é verificada, **então** cada invariante tem teste que falha se ela for quebrada |

## 8. Premissas

| # | Premissa | Risco se falsa |
|---|---|---|
| A1 | Os requisitos do briefing refletem o Blueprint v3.1 — **verificada em 2026-12-20**: conciliação feita; as duas divergências (`GOV-15`, `GOV-16`) foram decididas em 2026-12-20, e as extensões `GOV-04` e `GOV-05`, depois (A4, A6 e A7) | Retrabalho |
| A2 | Conta sandbox do PagBank disponível com Pix, débito e crédito habilitados | Homologação dos três meios fica parcial |
| A3 | O sandbox permite simular aprovação, recusa, desafio 3DS e pagamento Pix | Cenários de teste precisam de alternativa documentada |
| A4 | Preço fictício do PRO: R$ 49,90 (4990 centavos, BRL) por 30 dias, pagamento único, sem renovação automática — **aprovado em 2026-12-27 para desenvolvimento e homologação (`GOV-38`)** | Ajuste de catálogo e documentação |
| A5 | Limites de 5 e 50 projetos ativos são valores de demonstração | Nenhum, se mantidos configuráveis no catálogo |
| A6 | Matriz de permissões conforme a [matriz](ACCESS_CONTROL_MATRIX.md): escopo dos papéis decidido em 2026-12-20 (`GOV-16`) e as demais questões até 2026-12-26 (`GOV-25`, `GOV-05`, `GOV-34`) | Regras de autorização e testes mudam |
| A7 | Máquinas de estado conforme as [regras de domínio](DOMAIN_RULES.md): a de tarefas decidida em 2026-12-25 e os estados de pagamento aprovados em 2026-12-27 (`GOV-05`); as transições de pagamento aguardam o aceite do `PAY-01` | Regras de transição e testes mudam |
| A8 | Convites são entregues fora da plataforma no P0 (o link é exibido uma vez a quem convida); não há envio de e-mail | Necessidade de serviço de e-mail entra no escopo |
| A9 | Uma única instância da aplicação no P0 | Sessões e agendamentos precisam de estratégia distribuída |
| A10 | Notificações do provedor podem não alcançar o ambiente local; a confirmação por consulta autenticada cobre esse caso | Ativação dependeria de exposição pública do endpoint |

## 9. Fora de escopo

- Renovação automática, cobrança recorrente, cupons, pró-rata e troca de plano no meio do período.
- Parcelamento no cartão de crédito (somente à vista no escopo inicial).
- Estorno, cancelamento e chargeback automatizados no P0: o comportamento está documentado em
  [Regras de domínio](DOMAIN_RULES.md), mas **não implementado**; é uma lacuna de prontidão para
  produção.
- Segundo provedor de pagamento em paralelo (Cielo é apenas alternativa arquitetural).
- Envio de e-mail transacional, notificações push, chat e comentários.
- Gantt, dependências entre tarefas, sprints, time tracking, anexos de arquivos (P2 avalia S3).
- Aplicativo móvel nativo.
- Operação em produção e cobrança real.

## 10. Dependências entre capacidades

```mermaid
flowchart LR
    IAM --> ORG
    IAM --> ISO
    ORG --> ISO
    ISO --> ACC
    ACC --> PRJ
    ENT --> PRJ
    ORG --> ENT
    PRJ --> TSK
    ACC --> AUD
    ENT --> PAY
    AUD --> PAY
    API -.-> ORG & ACC & PRJ & TSK & PAY
    PRJ & TSK & ACC & ENT & PAY & AUD --> WEB
    OBS -.-> IAM & ORG & PRJ & PAY
```

| Capacidade | Depende de | Motivo |
|---|---|---|
| ORG | IAM | O provisionamento exige identidade autenticada |
| ISO | ORG, IAM | Precisa de tenant e de principal para validar contexto |
| ACC | ISO | Memberships e convites são dados tenant-scoped |
| ENT | ORG | Plano e consumo nascem no provisionamento |
| PRJ | ACC, ENT | Autorização por papel e quota atômica |
| TSK | PRJ | Tarefa pertence a projeto |
| AUD | ISO | Trilha tenant-scoped; consumida por todas as capacidades |
| PAY | ENT, ACC, AUD | Ativa assinatura, exige OWNER, audita |
| WEB | Todas as capacidades P0 de backend | Interface consome o BFF |
| API | Transversal | Aplicada desde o primeiro endpoint |
| OBS | Transversal | Incremental desde a fundação |
| Capacidades P1 | P0 aprovado | Não iniciam antes |

Dependências externas: Keycloak 26, PostgreSQL 17, conta sandbox PagBank, GitHub Actions.

## 11. Rastreabilidade

| Artefato | Relação com este PRD |
|---|---|
| [Casos de uso](USE_CASES.md) | Cada caso de uso referencia os FR que realiza |
| [Jornadas](USER_JOURNEYS.md) | Cada jornada referencia os FR percorridos |
| [Backlog](PRODUCT_BACKLOG.md) | Itens agrupados por capacidade e FR |
| [Matriz de acesso](ACCESS_CONTROL_MATRIX.md) | Detalha FR-ACC-01 |
| [Regras de domínio](DOMAIN_RULES.md) | Detalha FR-TSK-05, FR-ENT-07 e os estados de FR-PAY |
| `docs/PROJECT_CHECKLIST.md` | Status, evidências e testes executados por microtarefa |
