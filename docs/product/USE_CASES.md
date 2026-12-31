# Catálogo de casos de uso — Nexus SaaS

> **Summary (EN):** Catalogue of business use cases with the application contract that implements
> each one (`CreateOrganizationUseCase`, `CreateInvitationUseCase`, `CreatePaymentUseCase`, ...).
> Contracts without an entry of their own are named after the index. Each entry lists actor,
> preconditions, main flow, alternative flows, postconditions and business
> rules, with references to the PRD requirements. Names follow the architecture convention (one
> responsibility per use case, `Default*` implementation). What is implemented is recorded in the
> project checklist, not here.

Status: **catálogo de referência**; o que já está implementado é registrado no
[checklist](../PROJECT_CHECKLIST.md), por capacidade. Os nomes seguem a convenção de [Arquitetura](../architecture/ARCHITECTURE.md)
(interface em `application/usecase`, implementação `Default*`, uma responsabilidade por caso de
uso). A lista pode ser ajustada durante a implementação, mantendo a rastreabilidade com o
[PRD](PRD.md).

Regra transversal a todos os casos tenant-scoped (não repetida em cada entrada): o tenant vem da
rota, é validado contra a membership ativa do principal, a organização precisa estar `ACTIVE` para
qualquer operação de negócio, leitura ou mutação (organização `SUSPENDED` → `403` com código de
erro específico; decisão `GOV-15`), e a autorização segue a
[Matriz de acesso](ACCESS_CONTROL_MATRIX.md).

## Índice

| Módulo | Casos de uso |
|---|---|
| `organizations` | [CreateOrganization](#uc-org-01--createorganizationusecase) · [ListMyOrganizations](#uc-org-02--listmyorganizationsusecase) · [UpdateOrganizationSettings](#uc-org-03--updateorganizationsettingsusecase) · [ListMembers](#uc-acc-02--listmembersusecase) · [CreateInvitation](#uc-acc-03--createinvitationusecase) · [AcceptInvitation](#uc-acc-04--acceptinvitationusecase) · [RevokeInvitation](#uc-acc-05--revokeinvitationusecase) · [ChangeMemberRole](#uc-acc-06--changememberroleusecase) · [RemoveMember](#uc-acc-07--removememberusecase) · [CountCollaborators](#uc-acc-08--countcollaboratorsusecase) |
| `access` | [TenantAccessResolver](#uc-acc-01--tenantaccessresolver) |
| `projects` | [CreateProject](#uc-prj-01--createprojectusecase) · [ListProjects](#uc-prj-02--listprojectsusecase) · [GetProject](#uc-prj-03--getprojectusecase) · [UpdateProject](#uc-prj-04--updateprojectusecase) · [AssignProjectMember](#uc-prj-05--assignprojectmemberusecase) · [ArchiveProject](#uc-prj-06--archiveprojectusecase) · [GetOrganizationSummary](#uc-prj-07--getorganizationsummaryusecase) · [CreateTask](#uc-tsk-01--createtaskusecase) · [ListTasks](#uc-tsk-02--listtasksusecase) · [UpdateTask, responsável](#uc-tsk-03--updatetaskusecase-responsável) · [UpdateTask, detalhes](#uc-tsk-04--updatetaskusecase-detalhes) · [UpdateTask, estado](#uc-tsk-05--updatetaskusecase-estado) |
| `entitlements` | [GetEntitlementSummary](#uc-ent-01--getentitlementsummaryusecase) · [ReserveProjectSlot](#uc-ent-02--reserveprojectslotusecase) · [ReleaseProjectSlot](#uc-ent-03--releaseprojectslotusecase) · [ActivateSubscription](#uc-ent-04--activatesubscriptionusecase) · [RecordPlanExpiration](#uc-ent-05--recordplanexpirationusecase) |
| `payments` | [CreatePayment](#uc-pay-01--createpaymentusecase) · [GetPayment](#uc-pay-02--getpaymentusecase) · [ListPayments](#uc-pay-03--listpaymentsusecase) · [ReceivePaymentNotification](#uc-pay-04--receivepaymentnotificationusecase) · [ConfirmPayment](#uc-pay-05--confirmpaymentusecase) · [ReconcilePayment](#uc-pay-06--reconcilepaymentusecase) |
| `audit` | [RecordAuditEvent](#uc-aud-01--recordauditeventusecase) · [ListAuditEvents](#uc-aud-02--listauditeventsusecase) |

Leituras e operações sem entrada própria, que seguem as regras das entradas do mesmo módulo: em
`organizations`, `GetOrganizationUseCase`, `ListCollaboratorsUseCase` e `ListInvitationsUseCase`; em
`projects`, `GetTaskUseCase`, `ListProjectMembersUseCase`, `UnassignProjectMemberUseCase` e as quatro
leituras da [API de integração](../architecture/INTEGRATION_API.md) (`ListProjectsForIntegrationUseCase`,
`GetProjectForIntegrationUseCase`, `ListTasksForIntegrationUseCase` e `GetTaskForIntegrationUseCase`).
Os contratos internos entre módulos (travas, registros em lote) ficam descritos no código.

---

## Organizations

### UC-ORG-01 — CreateOrganizationUseCase

| Campo | Descrição |
|---|---|
| Ator | Usuário autenticado (torna-se OWNER) |
| Requisitos | FR-ORG-01, FR-ORG-02, FR-ORG-03, FR-ORG-07, FR-ENT-02 |
| Pré-condições | Sessão válida; `Idempotency-Key` presente |
| Fluxo principal | 1. Validar nome e slug. 2. Verificar a chave de idempotência. 3. Em uma única transação: registrar a identidade se ainda não existir; criar a organização com novo tenant ID; criar a membership OWNER; atribuir o plano FREE; criar o registro de consumo zerado; registrar auditoria. 4. Guardar o resultado associado à chave. 5. Retornar a organização criada |
| Alternativas | A1. Mesma chave e mesmo payload → retorna o resultado original. A2. Mesma chave, payload diferente → conflito. A3. Slug em uso → conflito, nada criado. A4. Falha em qualquer passo → rollback total. A5. Requisições concorrentes com a mesma chave → uma executa, as demais recebem o mesmo resultado |
| Pós-condições | Organização `ACTIVE`, um OWNER, plano FREE, consumo 0, evento de auditoria |
| Regras de negócio | Nunca há organização parcial; slug é único na plataforma; a organização nasce com exatamente um OWNER |

### UC-ORG-02 — ListMyOrganizationsUseCase

| Campo | Descrição |
|---|---|
| Ator | Qualquer usuário autenticado |
| Requisitos | FR-ORG-04, FR-ISO-07 |
| Pré-condições | Sessão válida |
| Fluxo principal | 1. Identificar a identidade pelo issuer + subject. 2. Consultar, por lookup restrito, as memberships ativas dessa identidade. 3. Retornar organizações com nome, slug, status e papel |
| Alternativas | A1. Nenhuma membership → lista vazia (a interface leva ao onboarding) |
| Pós-condições | Nenhuma alteração de estado |
| Regras de negócio | O lookup retorna somente dados da própria identidade; não existe consulta genérica entre tenants. Uma organização `SUSPENDED` continua na lista, com o seu status: é o que resta disponível ao membro durante a suspensão (`GOV-15`) |

### UC-ORG-03 — UpdateOrganizationSettingsUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER |
| Requisitos | FR-ORG-06 |
| Pré-condições | Membership OWNER ativa; organização `ACTIVE` |
| Fluxo principal | 1. Autorizar. 2. Validar os campos permitidos (nome de exibição). 3. Persistir. 4. Auditar |
| Alternativas | A1. Outro papel → negado. A2. Campo não permitido (ex.: slug, plano) → ignorado: só o nome muda |
| Pós-condições | Configuração atualizada e auditada |
| Regras de negócio | Slug e tenant ID são imutáveis (proposta); plano nunca é alterado por este caso de uso |

---

## Access

Os identificadores `UC-ACC-NN` seguem a **capacidade** (Memberships, Roles & Invitations), não o
módulo. Conforme o Blueprint v3.1, `UC-ACC-01` pertence ao módulo `access` (tenant resolver e
matriz de permissões) e `UC-ACC-02` a `UC-ACC-08` pertencem ao módulo `organizations`, dono de
memberships e convites.

### UC-ACC-01 — TenantAccessResolver

| Campo | Descrição |
|---|---|
| Ator | Sistema (executado em toda requisição tenant-scoped) |
| Requisitos | FR-ISO-01, FR-ISO-08, FR-ORG-05, FR-IAM-09 |
| Pré-condições | Principal autenticado (sessão ou JWT) |
| Fluxo principal | 1. Ler o tenant da rota. 2. Consultar a membership ativa do principal nesse tenant (ou o vínculo do service principal). 3. Verificar o status da organização. 4. Produzir o contexto: tenant, identidade e papel |
| Alternativas | A1. Sem membership ativa → recurso inexistente (`404`). A2. Organização `SUSPENDED` → toda operação de negócio negada, leitura ou mutação, com `403` e código específico (a membership existe, por isso não é `404`). A3. Identificador de tenant malformado → requisição inválida |
| Pós-condições | Contexto de tenant disponível para o caso de uso; nenhuma alteração de estado |
| Regras de negócio | Headers, claims, slug e parâmetros nunca definem o tenant sozinhos; a membership é consultada no PostgreSQL, nunca em cache |

### UC-ACC-02 — ListMembersUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER |
| Requisitos | FR-ACC-02 |
| Fluxo principal | 1. Autorizar. 2. Listar as memberships da organização com papel, status e identificação mínima; por padrão, as ativas |
| Alternativas | A1. MEMBER → negado; tem a lista de colaboradores (`ListCollaboratorsUseCase`), só com identificador público e nome de exibição dos membros ativos (`GOV-25` A). A2. VIEWER → negado nas duas |
| Pós-condições | Nenhuma alteração |
| Regras de negócio | Somente dados pessoais mínimos necessários são retornados |

### UC-ACC-03 — CreateInvitationUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN |
| Requisitos | FR-ACC-03, FR-ACC-04, FR-ACC-11, FR-ACC-12 |
| Pré-condições | Autor com permissão para conceder o papel solicitado |
| Fluxo principal | 1. Autorizar o papel solicitado conforme a matriz. 2. Gerar token criptograficamente seguro. 3. Persistir o hash do token, o destinatário pretendido, o papel, o tenant e a expiração. 4. Auditar (sem o token). 5. Retornar o token em claro uma única vez |
| Alternativas | A1. ADMIN solicita OWNER → negado (ADMIN convida para ADMIN, MANAGER, MEMBER ou VIEWER; `GOV-16`). A2. Destinatário já é membro ativo → o convite é criado; a recusa vem no aceite (UC-ACC-04, A4). A3. Já existe convite pendente e válido para o mesmo destinatário → conflito, até o anterior ser revogado |
| Pós-condições | Convite `PENDING` |
| Regras de negócio | O token em claro nunca é persistido nem registrado; o convite vence 7 dias depois de criado (`GOV-28`) |

### UC-ACC-04 — AcceptInvitationUseCase

| Campo | Descrição |
|---|---|
| Ator | Convidado autenticado |
| Requisitos | FR-ACC-05, FR-ACC-06 |
| Pré-condições | Sessão válida; e-mail do convidado verificado pelo provedor de identidade (`GOV-30`); token do convite |
| Fluxo principal | 1. Localizar o convite pelo hash do token (lookup restrito, anterior ao contexto de tenant). 2. Na transação do tenant do convite, com lock na linha do convite: verificar estado `PENDING`, validade e correspondência com o destinatário pretendido. 3. Registrar a identidade se necessário. 4. Criar a membership com o papel do convite. 5. Marcar o convite como `ACCEPTED`. 6. Auditar |
| Alternativas | A1. Expirado, revogado ou já aceito → recusado. A2. Identidade diferente do destinatário → recusado. A3. Aceites concorrentes → exatamente um tem sucesso. A4. Já é membro ativo → recusado sem alterar o papel; o convite continua pendente. A5. Organização suspensa → recusado com `403` e o código de organização suspensa; nenhuma membership é criada (`GOV-15`). A6. E-mail não verificado → recusado com `403 invitation.recipient_unverified`, antes de o token ser examinado |
| Pós-condições | Membership ativa no tenant do convite; convite consumido |
| Regras de negócio | O tenant vem do convite, nunca da requisição; uso único garantido no banco |

### UC-ACC-05 — RevokeInvitationUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN (apenas convites de papéis que pode conceder) |
| Requisitos | FR-ACC-07 |
| Fluxo principal | 1. Autorizar. 2. Verificar que o convite está `PENDING`. 3. Marcar `REVOKED`. 4. Auditar |
| Alternativas | A1. Convite já aceito, expirado ou revogado → conflito. A2. Revogação concorrente com aceite → prevalece a operação que obtiver o lock primeiro; a outra é recusada |
| Pós-condições | Convite não pode mais ser aceito |

### UC-ACC-06 — ChangeMemberRoleUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN |
| Requisitos | FR-ACC-08, FR-ACC-10, FR-ACC-11 |
| Fluxo principal | 1. Carregar o papel atual do alvo. 2. Autorizar considerando papel atual e papel desejado. 3. Com lock que serialize alterações de OWNERs da organização, verificar a invariante do último OWNER. 4. Persistir. 5. Auditar papel anterior e novo |
| Alternativas | A1. ADMIN sobre OWNER, ou concedendo OWNER → negado (ADMIN altera o papel de qualquer membro não-owner, inclusive outro ADMIN; `GOV-16`). A2. Rebaixar o último OWNER → conflito. A3. Papel igual ao atual → sem efeito |
| Pós-condições | Papel atualizado; efeito na próxima requisição do alvo |
| Regras de negócio | A organização mantém ao menos um OWNER; ninguém concede acima do próprio alcance |

### UC-ACC-07 — RemoveMemberUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN |
| Requisitos | FR-ACC-09, FR-ACC-10, FR-ISO-08 |
| Fluxo principal | 1. Autorizar conforme o papel do alvo. 2. Verificar a invariante do último OWNER (com lock). 3. Encerrar a membership. 4. Na mesma transação, remover as atribuições de projeto do membro e deixar as tarefas dele sem responsável (`GOV-05`, Q6). 5. Auditar a remoção e cada tarefa e atribuição afetada |
| Alternativas | A1. Remover o último OWNER → conflito. A2. ADMIN remove OWNER → negado (ADMIN remove qualquer membro não-owner, inclusive outro ADMIN; `GOV-16`). A3. Remoções concorrentes dos dois últimos OWNERs → no máximo uma tem sucesso |
| Pós-condições | Membership inativa; acesso negado a partir da próxima requisição |

### UC-ACC-08 — CountCollaboratorsUseCase

| Campo | Descrição |
|---|---|
| Ator | Outro módulo, em nome da pessoa (hoje, `GetOrganizationSummaryUseCase`) |
| Requisitos | FR-WEB-03 |
| Fluxo principal | 1. Conferir se o papel pode ver os colaboradores. 2. Contar as memberships ativas da organização, na transação de quem pediu |
| Alternativas | A1. Papel sem essa permissão (VIEWER) → ausência de valor, sem consultar o banco |
| Pós-condições | Nenhuma alteração |
| Regras de negócio | Quem pede recebe só o número: a tabela de memberships continua lida apenas pelo módulo dono |

---

## Projects

### UC-PRJ-01 — CreateProjectUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER |
| Requisitos | FR-PRJ-01, FR-PRJ-02, FR-ENT-03, FR-ENT-04 |
| Pré-condições | Organização `ACTIVE` |
| Fluxo principal | Em uma única transação: 1. Autorizar. 2. Reservar vaga (`ReserveProjectSlotUseCase`): lock na linha de consumo, verificar plano vigente e quota. 3. Criar o projeto `ACTIVE` com versão inicial. 4. Atribuir ao projeto quem o criou, qualquer que seja o papel. 5. Auditar. 6. Confirmar |
| Alternativas | A1. Quota esgotada → rejeição específica de quota; nada criado. A2. Dados inválidos → erro de validação. A3. Falha após reservar a vaga → rollback desfaz a reserva |
| Pós-condições | Projeto criado; consumo incrementado em 1; auditoria registrada |
| Regras de negócio | O lock de consumo é sempre adquirido antes de qualquer lock em projetos; a quota nunca é excedida sob concorrência |

### UC-PRJ-02 — ListProjectsUseCase

| Campo | Descrição |
|---|---|
| Ator | Todos os papéis; Integrador |
| Requisitos | FR-PRJ-03, FR-API-04 |
| Fluxo principal | 1. Autorizar. 2. Aplicar a visibilidade do papel (todos, ou apenas atribuídos). 3. Paginar por cursor com ordenação determinística |
| Alternativas | A1. Cursor inválido → requisição inválida. A2. Limite acima do máximo → conforme contrato |
| Regras de negócio | O cursor não permite atravessar tenants nem ampliar a visibilidade do papel |

### UC-PRJ-03 — GetProjectUseCase

| Campo | Descrição |
|---|---|
| Ator | Todos os papéis com visibilidade sobre o projeto |
| Requisitos | FR-PRJ-04 |
| Fluxo principal | 1. Autorizar. 2. Carregar o projeto. 3. Retornar com `ETag` |
| Alternativas | A1. Projeto de outro tenant ou não visível → inexistente |

### UC-PRJ-04 — UpdateProjectUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído |
| Requisitos | FR-PRJ-05, FR-PRJ-08 |
| Pré-condições | `If-Match` com a versão conhecida |
| Fluxo principal | 1. Autorizar. 2. Validar alterações. 3. Atualizar condicionando à versão esperada. 4. Auditar alterações relevantes. 5. Retornar novo `ETag` |
| Alternativas | A1. Versão divergente → pré-condição falhou (`412`). A2. Projeto arquivado → conflito |
| Regras de negócio | A verificação de versão é atômica na persistência; não há lost update |

### UC-PRJ-05 — AssignProjectMemberUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído |
| Requisitos | FR-PRJ-06, FR-ISO-06 |
| Fluxo principal | 1. Autorizar. 2. Verificar que o alvo tem membership ativa na organização. 3. Registrar a atribuição. 4. Auditar |
| Alternativas | A1. Alvo sem membership ativa → recusado. A2. Já atribuído → sem efeito. A3. Projeto arquivado → conflito. A4. Remoção de atribuição (`UnassignProjectMemberUseCase`) → as tarefas do membro naquele projeto ficam sem responsável, na mesma transação e com auditoria (`GOV-05`, Q6) |
| Regras de negócio | A atribuição define a visibilidade de MANAGER, MEMBER e VIEWER sobre o projeto |

### UC-PRJ-06 — ArchiveProjectUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído |
| Requisitos | FR-PRJ-07, FR-PRJ-08 |
| Fluxo principal | Em uma única transação: 1. Autorizar. 2. Lock na linha de consumo. 3. Marcar o projeto `ARCHIVED` (condicionado à versão). 4. Liberar a vaga (`ReleaseProjectSlotUseCase`). 5. Auditar |
| Alternativas | A1. Já arquivado → sem efeito (idempotente), sem liberar vaga novamente. A2. Versão divergente → `412` |
| Pós-condições | Projeto preservado para leitura; consumo decrementado em 1 |
| Regras de negócio | Não há exclusão física; a mesma ordem de locks da criação é respeitada |

### UC-PRJ-07 — GetOrganizationSummaryUseCase

| Campo | Descrição |
|---|---|
| Ator | Todos os papéis, cada um sobre o que pode ler |
| Requisitos | FR-WEB-03 |
| Fluxo principal | Em uma transação de leitura: 1. Autorizar a leitura de projetos e de tarefas. 2. Contar, numa única instrução, os projetos por estado e as tarefas dos projetos ativos por situação, com as atrasadas em relação ao dia informado por quem lê. 3. Pedir o número de membros a `CountCollaboratorsUseCase` |
| Alternativas | A1. Dia ausente ou malformado → `400`. A2. Papel que não vê os colaboradores → número de membros ausente, e não zero |
| Pós-condições | Nenhuma alteração |
| Regras de negócio | O recorte é o mesmo da lista de projetos: um total nunca conta um projeto que a pessoa não pode abrir ([resumo da organização](../architecture/ORGANIZATION_SUMMARY.md)) |

### UC-PRJ-08 — ListProjectHistoryUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído |
| Requisitos | FR-PRJ-09, FR-API-04 |
| Fluxo principal | 1. Autorizar. 2. Em uma transação de leitura, encontrar o projeto e reavaliar a permissão com a participação atual. 3. Pedir a `ReadProjectTrailUseCase` uma página dos eventos do projeto, do mais antigo ao mais recente. 4. Nomear, num único lote, autores e participantes |
| Alternativas | A1. Papel que não lê histórico → acesso negado, exista ou não o projeto. A2. Projeto inexistente, de outro tenant ou de que o MANAGER não participa → inexistente. A3. Cursor de outro projeto ou inválido → requisição inválida |
| Pós-condições | Nenhuma alteração |
| Regras de negócio | Só criação, edição, arquivamento, entrada e saída de participantes; nada de tarefas nem de pagamentos. Os nomes são os atuais ([histórico do projeto](../architecture/PROJECT_HISTORY.md)) |

### UC-TSK-01 — CreateTaskUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído |
| Requisitos | FR-TSK-01 |
| Fluxo principal | 1. Autorizar. 2. Verificar que o projeto existe no tenant e está `ACTIVE`. 3. Criar a tarefa em `TODO`. 4. Auditar se relevante |
| Alternativas | A1. Projeto arquivado → conflito. A2. Responsável informado que não é membro do projeto → recusado |

### UC-TSK-02 — ListTasksUseCase

| Campo | Descrição |
|---|---|
| Ator | Todos os papéis com visibilidade sobre o projeto |
| Requisitos | FR-TSK-02 |
| Fluxo principal | 1. Autorizar. 2. Listar tarefas do projeto com paginação |
| Alternativas | A1. Projeto não visível → inexistente |

### UC-TSK-03 — UpdateTaskUseCase (responsável)

UC-TSK-03, UC-TSK-04 e UC-TSK-05 são três regras do mesmo contrato, `UpdateTaskUseCase`: uma só
alteração (`PATCH`) pode mudar o responsável, os detalhes e o estado, cada parte com a sua permissão.

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído |
| Requisitos | FR-TSK-03, FR-ISO-06 |
| Pré-condições | `If-Match` |
| Fluxo principal | 1. Autorizar. 2. Verificar que o novo responsável é membro do projeto com membership ativa. 3. Atualizar condicionando à versão. 4. Auditar a troca de responsável |
| Alternativas | A1. MEMBER tenta reatribuir → negado. A2. Responsável inválido → recusado. A3. Versão divergente → `412` |

### UC-TSK-04 — UpdateTaskUseCase (detalhes)

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN, MANAGER atribuído; MEMBER responsável (campos restritos) |
| Requisitos | FR-TSK-04, FR-TSK-06, FR-TSK-07 |
| Pré-condições | `If-Match` |
| Fluxo principal | 1. Autorizar por papel e por recurso. 2. Restringir os campos alteráveis conforme o papel. 3. Atualizar condicionando à versão |
| Alternativas | A1. MEMBER em tarefa alheia → negado. A2. MEMBER altera campo não permitido → negado. A3. Projeto arquivado → conflito. A4. Versão divergente → `412` |

### UC-TSK-05 — UpdateTaskUseCase (estado)

| Campo | Descrição |
|---|---|
| Ator | Idem UC-TSK-04 |
| Requisitos | FR-TSK-05 |
| Fluxo principal | 1. Autorizar. 2. Validar a transição na máquina de estados ([regras](DOMAIN_RULES.md)). 3. Atualizar condicionando à versão. 4. Auditar transições relevantes (conclusão, cancelamento, reabertura) |
| Alternativas | A1. Transição inválida → recusada pelo domínio. A2. Estado terminal `CANCELED` → recusada |
| Regras de negócio | A validade da transição é regra de domínio, independente do papel |

---

## Entitlements

### UC-ENT-01 — GetEntitlementSummaryUseCase

| Campo | Descrição |
|---|---|
| Ator | Todos os papéis |
| Requisitos | FR-ENT-01, FR-ENT-05 |
| Fluxo principal | 1. Autorizar. 2. Calcular plano efetivo (PRO vigente ou FREE), limite, consumo e fim do período. Atende às duas consultas do blueprint: `GET /organizations/{tenantId}/usage` e `GET /organizations/{tenantId}/subscription` |
| Regras de negócio | PRO com período encerrado, ou com a assinatura `SUSPENDED`, é apresentado como FREE; o vencimento é derivado da data de fim, não de um status gravado (`GOV-15`) |

### UC-ENT-02 — ReserveProjectSlotUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (chamado por `CreateProjectUseCase` na mesma transação) |
| Requisitos | FR-ENT-03, FR-ENT-04, FR-ENT-07 |
| Fluxo principal | 1. Lock na linha de consumo do tenant. 2. Determinar o limite efetivo. 3. Se consumo < limite, incrementar; caso contrário, rejeitar por quota |
| Regras de negócio | Sempre dentro da transação do chamador; nunca decidido por cache. Limite efetivo: PRO somente com assinatura `ACTIVE` dentro do período; nos demais casos, FREE. Com consumo igual ou acima do limite FREE depois do vencimento, a criação fica bloqueada até a organização arquivar projetos ou renovar o PRO; nenhum projeto ou tarefa é excluído, arquivado ou bloqueado para leitura e edição (`GOV-15`) |

### UC-ENT-03 — ReleaseProjectSlotUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (chamado por `ArchiveProjectUseCase` na mesma transação) |
| Requisitos | FR-PRJ-07 |
| Fluxo principal | 1. Lock na linha de consumo. 2. Decrementar, sem ficar abaixo de zero |

### UC-ENT-04 — ActivateSubscriptionUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (chamado por `ConfirmPaymentUseCase` na mesma transação) |
| Requisitos | FR-ENT-06, FR-ENT-08, FR-PAY-15 |
| Pré-condições | Pagamento em transição para `CONFIRMED`, verificado junto ao provedor |
| Fluxo principal | 1. Verificar que o pagamento ainda não originou assinatura. 2. Registrar a assinatura PRO com início e fim do período. 3. Atualizar o limite efetivo. 4. Auditar |
| Alternativas | A1. Assinatura já registrada para este pagamento → sem efeito. A2. Falha → rollback de toda a unidade, incluindo a confirmação do pagamento |
| Regras de negócio | Um pagamento gera no máximo um período; nenhum outro caminho ativa o PRO |

### UC-ENT-05 — RecordPlanExpirationUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (execução agendada, a cada minuto) |
| Requisitos | FR-ENT-07, FR-ENT-08 |
| Fluxo principal | 1. Localizar assinaturas PRO com período encerrado e vencimento ainda não auditado. 2. Registrar o vencimento na auditoria como evento do sistema (o vencimento não é status e não altera o status gravado, que continua sendo um dos dois do blueprint, `ACTIVE` ou `SUSPENDED`; decidido em `GOV-15`) |
| Alternativas | A1. Outra instância já registrou → sem efeito. A2. A organização compra de novo antes da rotina → a compra faz o registro na sua transação. A3. Falha → marca e evento desfeitos juntos, nova tentativa na rodada seguinte |
| Regras de negócio | Nenhum projeto é excluído ou arquivado; a decisão de quota não depende deste registro; um período interrompido não vence depois; a suspensão da organização não impede o registro |

---

## Payments

### UC-PAY-01 — CreatePaymentUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER |
| Requisitos | FR-PAY-01..09, FR-PAY-16 |
| Pré-condições | Membership OWNER ativa; `Idempotency-Key`; método escolhido (Pix, débito, crédito) |
| Fluxo principal | 1. Autorizar. 2. Obter plano, valor, moeda e período do catálogo. 3. **Transação 1:** verificar a chave de idempotência e a cobrança em aberto; registrar a cobrança em `CREATED`; conferir, depois de registrar, se há período em vigor; não havendo, registrar na auditoria o fim do anterior, se a rotina ainda não o fez; reler o papel de quem pede; auditar. 4. **Fora de transação:** solicitar a cobrança ao provedor pela porta `PaymentGateway`. 5. **Transação 2:** registrar o identificador do provedor e o novo estado; auditar. 6. Retornar os dados para o acompanhamento (QR Code e copia e cola no Pix; dados para autenticação no débito) |
| Alternativas | A1. Não-OWNER → negado. A2. Mesma chave e payload → resultado original. A3. Mesma chave, payload diferente → conflito. A4. Já existe pagamento confirmado para o período vigente → nenhuma cobrança nova. A5. Existe cobrança em aberto → com o mesmo meio, retornar a existente; com outro meio, consultar o provedor sobre a existente, fora de transação, e decidir de novo: paga → o plano é ativado por ela e a nova é recusada; encerrada sem dinheiro → a nova é criada; pendente ou desconhecida → recusar (ADR-007, seção 5). A6. Timeout ou resposta perdida do provedor → `PROCESSING`; reconciliação obrigatória antes de nova tentativa. A7. Recusa imediata → `DECLINED`. A8. É certo que o provedor não criou a cobrança → `CANCELED`, e a organização pode tentar de novo. A9. Ambiente sem provedor → recusado, sem registrar nada. A10. O provedor respondeu e a resposta não pôde ser gravada → a cobrança continua `CREATED` e bloqueia outra |
| Pós-condições | Cobrança registrada e vinculada a tenant, OWNER, plano, período, valor, método e chave; plano inalterado |
| Regras de negócio | Valor nunca vem do browser; nenhuma transação de banco aberta durante a chamada externa; dados de cartão nunca persistidos nem registrados. Dados do pagador: somente os que o contrato do provedor exige para o meio escolhido, repassados ao provedor e nunca persistidos nem registrados (`GOV-19`, [ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 10) |

### UC-PAY-02 — GetPaymentUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER |
| Requisitos | FR-PAY-10, FR-PAY-16 |
| Fluxo principal | 1. Autorizar. 2. Carregar a cobrança do tenant. 3. Se estiver em estado não terminal, antecipar a próxima consulta da reconciliação (`ReconcilePaymentUseCase`), com pausa mínima de 15 segundos; quem lê não espera pelo provedor. 4. Retornar o estado atual e os dados de acompanhamento |
| Alternativas | A1. Cobrança de outro tenant → inexistente. A2. Outro papel → negado |
| Regras de negócio | A frequência de consulta ao provedor é controlada pelo backend, não pelo browser |

### UC-PAY-03 — ListPaymentsUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER |
| Requisitos | FR-PAY-11 |
| Fluxo principal | 1. Autorizar. 2. Listar as cobranças da organização, da mais recente para a mais antiga, com plano, método, valor, status e datas, paginadas por cursor. 3. Acrescentar a cada uma o que aconteceu com o dinheiro dela: divergências, com o tratamento se já houve, devolução e contestação |
| Alternativas | A1. Outro papel → negado. A2. Cursor de outra organização ou alterado → recusado, e o cliente recomeça da primeira página. A3. Nenhuma cobrança → página vazia |
| Regras de negócio | Nenhum código que paga aparece na lista, nem a referência no provedor, o operador ou o chamado; ler o histórico não antecipa a consulta ao provedor |

### UC-PAY-04 — ReceivePaymentNotificationUseCase

| Campo | Descrição |
|---|---|
| Ator | Provedor de pagamento (endpoint isolado) |
| Requisitos | FR-PAY-12, FR-PAY-14 |
| Pré-condições | Requisição recebida no endpoint de notificações financeiras |
| Fluxo principal | 1. Validar a autenticidade pelo mecanismo oficial do provedor, no adaptador, antes de qualquer consulta ao banco. 2. Extrair somente dois identificadores: o da cobrança no provedor e o nosso. 3. Localizar a cobrança interna e seu tenant por lookup restrito. 4. Numa transação do tenant, anotar a cobrança anunciada e antecipar a consulta que `ReconcilePaymentUseCase` faz. 5. Responder, sem chamar o provedor |
| Alternativas | A1. Autenticidade inválida → rejeitada, nenhum estado alterado. A2. Cobrança desconhecida → contada e ignorada, com a mesma resposta de uma conhecida. A3. Notificação repetida → a mesma linha, sem efeito adicional. A4. Cinco cobranças de um pagamento já esperam resposta → a nova não é anotada. A5. Aviso de algo posterior à venda → contado e sem efeito, porque a mensagem não diz de qual cobrança se trata; sem prova de origem, rejeitado como os outros |
| Regras de negócio | A notificação é apenas um gatilho; nunca é a evidência da confirmação. O tenant nunca vem do conteúdo da notificação |

### UC-PAY-05 — ConfirmPaymentUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (acionado por notificação, reconciliação ou consulta de acompanhamento) |
| Requisitos | FR-PAY-13, FR-PAY-15, FR-PAY-17 |
| Fluxo principal | 1. **Fora de transação:** consultar o provedor de forma autenticada. 2. Conferir referência, identificador, valor, moeda e status com a cobrança original. 3. **Em uma única transação do tenant, com lock na cobrança:** validar o estado atual; transicionar para `CONFIRMED`; chamar `ActivateSubscriptionUseCase`; auditar; confirmar |
| Alternativas | A1. Provedor ainda não confirma → sem alteração. A2. Valor ou moeda divergente → não confirma; registra divergência. A3. Cobrança já `CONFIRMED` → sem efeito. A4. Estado terminal diferente → não regride; se o provedor mostra dinheiro recebido, registra a divergência financeira, sem ativar (`GOV-39`). A5. Confirmações concorrentes → uma efetiva, as demais sem efeito. A6. Falha na ativação → rollback total; cobrança permanece no estado anterior para nova tentativa. A7. Provedor indica recusa ou expiração → transição para `DECLINED` ou `EXPIRED`, sem ativação |
| Pós-condições | Pagamento `CONFIRMED` e assinatura PRO ativa, ou nenhum dos dois. Única exceção: um segundo pagamento com PRO vigente fica `CONFIRMED` sem criar outro período, com a divergência registrada para devolução (`GOV-39`) |
| Regras de negócio | Ativação exatamente uma vez; evidência é sempre a consulta autenticada |

### UC-PAY-06 — ReconcilePaymentUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (agendado e sob demanda) |
| Requisitos | FR-PAY-16, FR-PAY-17 |
| Fluxo principal | 1. Buscar os pagamentos com a consulta vencida: os que não têm desfecho e, até 24 horas depois da validade, o Pix que terminou sem pagamento, e qualquer um sobre o qual o provedor anunciou algo. 2. Marcar a consulta seguinte, antes de chamar o provedor. 3. Consultar o provedor e aplicar a resposta via `ConfirmPaymentUseCase`, que também expira o Pix vencido |
| Alternativas | A1. Provedor indisponível → nova tentativa posterior; estado preservado. A2. Identificador do provedor desconhecido, porque a resposta da criação se perdeu → manter como está e esperar a notificação; o provedor não tem consulta pela referência interna, e a criação não pode ser repetida sem os dados do pagador, que não são guardados. Pix sem notificação expira depois da validade; cartão vai para alerta e runbook (ADR-007, seção 3) |
| Regras de negócio | Recupera resposta perdida e falha parcial; garante progresso mesmo sem receber notificações |

---

## Audit

### UC-AUD-01 — RecordAuditEventUseCase

| Campo | Descrição |
|---|---|
| Ator | Sistema (chamado por outros casos de uso na mesma transação) |
| Requisitos | FR-AUD-01, FR-AUD-03, FR-AUD-04 |
| Fluxo principal | 1. Receber tenant, ator, ação, recurso, data, correlation ID e metadados mínimos. 2. Inserir o evento |
| Regras de negócio | Somente inserção; participa da transação do chamador (rollback da ação remove o evento); metadados nunca contêm segredos, tokens ou dados de cartão |

### UC-AUD-02 — ListAuditEventsUseCase

| Campo | Descrição |
|---|---|
| Ator | OWNER, ADMIN |
| Requisitos | FR-AUD-02 |
| Fluxo principal | 1. Autorizar. 2. Listar eventos do tenant em ordem cronológica decrescente, paginados |
| Alternativas | A1. Outro papel → negado. A2. Cursor inválido → requisição inválida |

---

## Casos de uso P1 e P2

Serão detalhados quando as capacidades forem iniciadas. Nomes previstos: `PublishOutboxEventsUseCase`,
`ImportProjectsCsvUseCase`, `ValidateCsvImportUseCase` (dry-run), `RegisterWebhookEndpointUseCase`,
`DeliverWebhookUseCase`, `RotateWebhookSecretUseCase`, `SetFeatureFlagUseCase`,
`EvaluateFeatureFlagUseCase`, `ReplayDeadLetterUseCase`.

## Pontos em aberto

| # | Questão | Onde é decidida |
|---|---|---|
| 1 | ~~Cadastro e vínculo de service principal a um tenant (caso de uso administrativo)~~ | Definido no [ADR-016](../adr/ADR-016-service-principal-links.md): feito por um operador, pelo [runbook](../operations/runbooks/service-principal-link.md), sem caso de uso nem tela |
| 2 | ~~Tratamento das tarefas de um membro removido~~ | Decidido (`GOV-05`): [matriz de acesso](ACCESS_CONTROL_MATRIX.md), Q6; UC-ACC-07, passo 4 |
| 3 | ~~Comportamento com cobrança pendente ao contratar novamente~~ | Definido no [ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 5 |
| 4 | ~~Suspensão de organização: quem executa e por qual caso de uso~~ | O **efeito** foi decidido em 2026-12-20 (`GOV-15`, [máquinas de estado](../architecture/data/state-machines.md), seção 3) e o ator, em 2026-12-26 (`GOV-21`): um operador da plataforma, pelo [runbook](../operations/runbooks/organization-suspension.md), sem rota HTTP nem caso de uso da aplicação |
| 5 | Detalhes dependentes do provedor em UC-PAY-01, 04, 05 e 06 | [ADR-007](../adr/ADR-007-payment-integration-strategy.md): conferidos na documentação oficial; as provas em sandbox estão listadas lá |
