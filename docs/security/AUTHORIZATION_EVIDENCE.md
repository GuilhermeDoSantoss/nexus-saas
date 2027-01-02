# Evidência de autorização e isolamento (`ACC-05`)

> **English summary.** The authorization boundary of the whole browser API, proved over HTTP against
> the real application, PostgreSQL and the test identity provider. Every route of the product is
> called by every kind of caller (the five roles, a member of another organization only, a revoked
> member, a member of a suspended organization, nobody, and three service principals): 408 cells,
> each a test of its own, each refused cell also proving that the persisted state did not change.
> Scenarios cover what a matrix cannot express: an ADMIN creating or touching an OWNER, a role
> raising itself, the last OWNER leaving, and identifiers of one organization used through another
> (IDOR/BOLA). The grid below is checked against the test's oracle by a unit test, so this document
> cannot drift from what is proved.

**Estado:** implementado em 2026-12-23 (`ACC-05`); estendido com a criação de projetos (`PRJ-01`) e
com a listagem, a leitura e a alteração de projetos (`PRJ-02`, `PRJ-03`), com o arquivamento
(`PRJ-04`), com os participantes de projeto (`PRJ-05`) e com criar, listar e ler tarefas (`TSK-02`), com
alterar tarefas (`TSK-03`), com o cenário IDOR/BOLA de tarefas (`TSK-04`), com as consultas de consumo
e de assinatura (`ENT-05`), com a trilha de auditoria (`AUD-03`), com o resumo da organização
(`WEB-05`), com criar e ler pagamentos (`PAY-03`), com o histórico de pagamentos (`PAY-10`), com o histórico de um
projeto (`PRJ-06`), com os meios de pagamento (`PAY-08`) e com a autenticação de um cartão (`PAY-09`), em que o `422`
do OWNER vem do provedor simulado, que não pede cartão. Cobre todas as rotas da API do navegador que existem; a exceção é o aceite de convite, que não
depende de papel e tem suíte própria (seção 3).

## 1. Como ler

- **Oráculo:** `AuthorizationBoundaryExpectations`, escrito à mão a partir das decisões aprovadas
  (`GOV-05`, `GOV-15`, `GOV-16`, `GOV-25`, `GOV-29`, `ISO-06`, `IAM-02`, `IAM-05`), nunca calculado a
  partir do código de produção. Se a matriz, o resolvedor ou as cadeias de segurança regredirem, a
  aplicação deixa de concordar com ele.
- **Teste:** cada célula é um teste dinâmico de `AuthorizationBoundaryHttpIntegrationTest`, com o nome
  `AÇÃO × CHAMADOR → resultado` (por exemplo, `MEMBER_LIST × MEMBER → 403 permission_denied`).
- **Evidência:**
  - **HTTP:** status e código do documento de erro, pela aplicação real.
  - **BD:** em toda recusa, o estado persistido do alvo é lido antes e depois e precisa ser igual.
  - **Isolamento:** em todo sucesso de listagem, nenhum dado da organização B aparece.
- **Alvos:** toda escrita age sobre um alvo novo que um ADMIN pode administrar (um VIEWER promovido
  a MEMBER, um VIEWER removido, um MEMBER convidado ou desconvidado, um projeto criado bem dentro da
  quota). Leitura, alteração e arquivamento de projeto agem sobre um projeto novo **sem ninguém
  atribuído** (no arquivamento, ocupando sua vaga no contador, como uma criação real deixaria), para
  que a condição de atribuição (N4) apareça na própria matriz: MANAGER, MEMBER e VIEWER não o veem.
  Assim as linhas medem a matriz; as regras sobre OWNER e sobre atribuição ficam nos cenários da
  seção 3 e nas suítes de projetos.
- **Fixtures:** organizações, memberships e o vínculo do service principal são criados só no teste,
  pelos repositórios e pelo runbook do operador. Nenhum código de produção as conhece.

## 2. Matriz rota × chamador

Chamadores: os cinco papéis da organização A; **Fora** = membro só da organização B; **Revogado** =
ex-ADMIN de A; **Suspensa** = OWNER de uma organização suspensa, agindo nela; **Anônimo** = sem
sessão; **SP vinc.** = service principal vinculado a A com escopo; **SP s/ vínc.** = com escopo e sem
vínculo; **SP s/ escopo** = vinculado a A sem escopo. `…` abrevia `/app/api/v1/organizations`.

<!-- authorization-matrix:start -->
| Rota | OWNER | ADMIN | MANAGER | MEMBER | VIEWER | Fora | Revogado | Suspensa | Anônimo | SP vinc. | SP s/ vínc. | SP s/ escopo |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| `GET /app/api/v1/session` | 200 | 200 | 200 | 200 | 200 | 200 | 200 | 200 | 401 | 401 | 401 | 401 |
| `GET /app/api/v1/organizations` | 200 | 200 | 200 | 200 | 200 | 200 | 200 | 200 | 401 | 401 | 401 | 401 |
| `POST /app/api/v1/organizations` | 201 | 201 | 201 | 201 | 201 | 201 | 201 | 201 | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET /app/api/v1/organizations/{tenantId}` | 200 | 200 | 200 | 200 | 200 | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `PATCH /app/api/v1/organizations/{tenantId}` | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/members` | 200 | 200 | 200 | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/collaborators` | 200 | 200 | 200 | 200 | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `PATCH …/{tenantId}/members/{identityId}` | 200 | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `DELETE …/{tenantId}/members/{identityId}` | 204 | 204 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `POST …/{tenantId}/invitations` | 201 | 201 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/invitations` | 200 | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `DELETE …/{tenantId}/invitations/{invitationId}` | 204 | 204 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `POST …/{tenantId}/projects` | 201 | 201 | 201 | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/projects` | 200 | 200 | 200 | 200 | 200 | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/projects/{projectId}` | 200 | 200 | 404 project.not_found | 404 project.not_found | 404 project.not_found | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `PATCH …/{tenantId}/projects/{projectId}` | 200 | 200 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `DELETE …/{tenantId}/projects/{projectId}` | 204 | 204 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/projects/{projectId}/members` | 200 | 200 | 404 project.not_found | 404 project.not_found | 404 project.not_found | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `PUT …/{tenantId}/projects/{projectId}/members/{identityId}` | 204 | 204 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `DELETE …/{tenantId}/projects/{projectId}/members/{identityId}` | 204 | 204 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/projects/{projectId}/history` | 200 | 200 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `POST …/{tenantId}/projects/{projectId}/tasks` | 201 | 201 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/projects/{projectId}/tasks` | 200 | 200 | 404 project.not_found | 404 project.not_found | 404 project.not_found | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/projects/{projectId}/tasks/{taskId}` | 200 | 200 | 404 project.not_found | 404 project.not_found | 404 project.not_found | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `PATCH …/{tenantId}/projects/{projectId}/tasks/{taskId}` | 200 | 200 | 404 project.not_found | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/summary` | 200 | 200 | 200 | 200 | 200 | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/usage` | 200 | 200 | 200 | 200 | 200 | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/subscription` | 200 | 200 | 200 | 200 | 200 | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/payment-options` | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `POST …/{tenantId}/card-authentications` | 422 payment.method_unavailable | 403 permission_denied | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `POST …/{tenantId}/payments` | 201 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 403 CSRF | 403 CSRF | 403 CSRF |
| `GET …/{tenantId}/payments` | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/payments/{paymentId}` | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
| `GET …/{tenantId}/audit` | 200 | 200 | 403 permission_denied | 403 permission_denied | 403 permission_denied | 404 tenant.not_found | 404 tenant.not_found | 403 tenant.suspended | 401 | 401 | 401 | 401 |
<!-- authorization-matrix:end -->

Leituras da matriz que valem decisão de produto:

- **Fora e Revogado recebem `404`, nunca `403`.** Quem não é membro não fica sabendo se a
  organização existe (`ISO-06`).
- **Anônimo recebe `401` também nas escritas.** A sessão anônima obtém o cookie CSRF, então a
  recusa vem da autenticação e não só do CSRF.
- **Um service principal nunca é uma sessão de navegador**, com ou sem vínculo, com ou sem escopo
  (`IAM-05`). Como nunca tem o cookie CSRF, suas escritas param na primeira verificação. As
  rotas M2M de leitura de projetos e tarefas (`/api/v1`) têm suíte própria
  (`IntegrationProjectApiHttpIntegrationTest`), e o que distingue os três service principals está
  provado também numa rota de fixture da cadeia M2M (seção 3).

## 3. Cenários que a matriz não expressa

| Ação | Papel | Contexto | Resultado esperado | Teste | Evidência |
|---|---|---|---|---|---|
| Promover a si mesmo ou outro membro a OWNER; mudar, remover, convidar ou desconvidar um OWNER | ADMIN | Organização A | `403 authorization.permission_denied` nas seis tentativas | `anAdminCanNeitherCreateAnOwnerNorActOnOne` | HTTP; BD: memberships e convites de A iguais antes e depois |
| Promover a si mesmo a ADMIN ou OWNER | MANAGER, MEMBER, VIEWER | Organização A | `403 authorization.permission_denied` | `noRoleBelowAdminRaisesItself` | HTTP; BD: papel inalterado |
| Rebaixar ou remover a si mesmo sendo o único OWNER | OWNER | Organização com um só OWNER | `409 organization.last_owner` | `theLastOwnerCannotLeaveTheOrganizationWithoutOne` | HTTP; BD: segue `OWNER ACTIVE` |
| Alterar ou remover um membro de B pela rota de A; revogar um convite de B pela rota de A | OWNER de A | IDOR/BOLA | `404 organization.member_not_found`, `404 invitation.not_found` | `objectsOfAnotherOrganizationAreNotFoundThroughThisOne` | HTTP; BD: B inalterada |
| Ler, alterar ou revogar pelas rotas de B, inclusive com um membro de A no caminho | OWNER de A | Acesso horizontal | `404 tenant.not_found` | Idem | HTTP; BD: B inalterada |
| Ler ou alterar uma tarefa de B, ou de outro projeto de A, pela rota de um projeto de A; listar tarefas de um projeto de B pela rota de A; ler, alterar ou criar tarefas pelas rotas de B; atribuir a tarefa de A a um membro de B | OWNER de A | IDOR/BOLA e acesso horizontal (`TSK-04`) | `404 task.not_found`, `404 project.not_found`, `404 tenant.not_found`, `422 task.assignee_not_participant` | `tasksOfAnotherOrganizationOrProjectAreNotFoundThroughThisOne` | HTTP; BD: tarefas de A e B inalteradas |
| Trocar a organização por header ou query parameter | Membro de A | Acesso horizontal | A organização é sempre a da rota | `TenantAccessHttpIntegrationTest.headersAndQueryParametersCannotRedirectTheRequestToAnotherOrganization` | HTTP (`ISO-06`) |
| Mudança de papel entre duas requisições da mesma sessão | Qualquer | Sessão aberta | A nova regra vale na requisição seguinte | `PermissionHttpIntegrationTest.aRoleChangedBetweenRequestsAppliesToTheNextRequest`, `TenantAccessHttpIntegrationTest.aRevocationIsHonouredByTheNextRequestOfTheSameSession` | HTTP (`ACC-01`, `ISO-06`) |
| Aceitar convite de outra pessoa, sem e-mail verificado, reutilizado, expirado, revogado; campos extras no corpo | Pessoa autenticada | Antes de ser membro | `404`, `403`, `409`; campos extras ignorados | `InvitationAcceptanceHttpIntegrationTest`, `InvitationAcceptanceIntegrationTest` | HTTP e BD (`ACC-04`) |
| Aceite por quem convidou e perdeu a autoridade | Pessoa convidada | Quem convidou foi rebaixado ou removido | Pela administração de membros, o convite já foi revogado: `409 invitation.not_pending`; por mudança fora dela, `409 invitation.inviter_not_authorized`; nada gravado | `InvitationAcceptanceIntegrationTest`, `InvitationAcceptanceConcurrencyIntegrationTest` | BD, inclusive sob concorrência (`ACC-04`, `GOV-33`) |
| Rebaixar ou remover quem emitiu convites; recuperar o papel depois | OWNER, ADMIN | Organização A | Convites que o emissor não pode mais conceder revogados na mesma transação; recuperação não os reativa | `IssuedInvitationRevocationIntegrationTest`, `IssuedInvitationRevocationConcurrencyIntegrationTest`, `MemberHttpIntegrationTest` | HTTP e BD (`GOV-33`) |
| Rota M2M com cliente vinculado, de outra organização, sem vínculo, sem escopo, organização suspensa | Service principal | Cadeia M2M, rota de fixture | `200` só para a própria organização; `404`, `403 tenant.service_principal_not_linked`, `403` de escopo, `403 tenant.suspended` | `IntegrationAccessHttpIntegrationTest` | HTTP (`IAM-05`) |
| Sessão na API M2M; token na API do navegador | Pessoa; service principal | Credencial na superfície errada | `401` nos dois casos | `TenantAccessHttpIntegrationTest.aSessionCookieIsNotAnIntegrationCredentialAndATokenIsNotABrowserSession` | HTTP (`IAM-05`) |
| Leitura ou escrita direta em tabela de outra organização | Runtime do banco | RLS | Nenhuma linha visível; escrita recusada (`42501`) | `TenantRowLevelSecurityIntegrationTest`, `BusinessTablesIsolationIntegrationTest`, `MultiOrganizationIsolationScenarioIntegrationTest` | BD (`ISO-02`, `ISO-05`) |

## 4. Mutações

Cada mutação foi aplicada uma de cada vez no código de produção e desfeita em seguida:

| Defeito injetado | Reprovado por |
|---|---|
| A matriz deixa o MEMBER listar membros | Só a célula `MEMBER_LIST × MEMBER` |
| O ADMIN pode conceder OWNER (a condição de papel concedido sai da célula) | `anAdminCanNeitherCreateAnOwnerNorActOnOne` |
| O resolvedor ignora a suspensão | As nove células da organização suspensa |

## 5. Limites

- **Atributos do recurso:** cada célula de projeto e de tarefa usa um projeto sem participantes, para
  medir o papel isolado. O que depende da participação, da responsabilidade pela tarefa, da quota ou
  de o alvo ser OWNER é provado nos cenários da seção 3 e nas suítes de projetos e tarefas.
- **Resumo da organização:** a célula prova só quem lê. O que cada papel conta está em
  `OrganizationSummaryIntegrationTest`.
- **Autoridade recuperada:** resolvida pelo `GOV-33` (convites revogados na perda, sem reativação);
  provas na seção 3.
