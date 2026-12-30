# Sessão do navegador: limites, encerramento e revogação (`IAM-06`)

> **English summary.** The backend-for-frontend keeps the browser signed in with a server-side
> session behind an `HttpOnly`, `Secure`, `SameSite=Lax` cookie; no token reaches the browser. A
> signed-in session now has two exact limits, checked on every request by a filter of the browser
> chain with an injected clock: 30 minutes without a request (renewed by activity) and 8 hours
> since sign-in (never renewed; both values approved in `GOV-31`). Reaching either invalidates the
> session, clears the request's security context, drops the cookie and answers `401
> auth.session_expired` before CSRF or any controller, so a mutation on an expired session changes
> nothing. Roles and memberships are never cached in the session: every request resolves them, so
> a role change applies to the next request and a revocation answers `404` while the session
> itself stays valid. The application's session, the provider's single sign-on session and the
> tokens are separate mechanisms, described one by one below.

**Estado:** implementado, testado e aceito (`IAM-06`). Visão gráfica: [visão 41](../architecture/diagrams/rendered/41-browser-session-lifecycle.light.svg)
([escuro](../architecture/diagrams/rendered/41-browser-session-lifecycle.dark.svg)).

## 1. Os mecanismos, um por um

| Mecanismo | O que é | Quando termina | O que o Nexus faz |
|---|---|---|---|
| **Sessão local, inatividade** | A sessão HTTP do BFF, na memória da instância | 30 min sem requisição (`NEXUS_SESSION_IDLE_TIMEOUT`) | Cada requisição aceita renova o prazo. No limite: `401 auth.session_expired`, sessão invalidada, cookie apagado. O timeout do contêiner é só reserva de memória e vale o limite absoluto (8 h), nunca o de inatividade |
| **Sessão local, limite absoluto** | O mesmo objeto, medido desde o login | 8 h depois do login (`NEXUS_SESSION_ABSOLUTE_TIMEOUT`, aprovado no `GOV-31`) | Nada renova. Atividade constante não mantém uma sessão roubada ou esquecida para sempre |
| **Tokens do provedor** | ID token e access token obtidos no login, guardados só no servidor, na sessão | Access token: 5 min (padrão do realm) | Não são reapresentados: a superfície do navegador autentica pela sessão, não pelo token. Morrem com a sessão |
| **Sessão SSO do Keycloak** | A sessão do provedor, independente da do Nexus | Padrões do Keycloak: 30 min de inatividade, 10 h no total | Não controlada pelo Nexus. Enquanto existir, um novo login no Nexus pode ser concluído sem digitar a senha |
| **Logout local** | `POST /app/logout` com o token CSRF | Imediato | `204`, sessão invalidada, cookie apagado; o cookie antigo não autentica mais |
| **Logout federado** | O navegador vai ao endereço de logout do provedor, publicado por `GET /app/api/v1/session` | Quando o navegador o visita | Encerra a sessão SSO. Iniciado pelo cliente; o encerramento iniciado pelo provedor (back-channel) **não existe** |
| **Revogação de membership** | Remoção pela administração de membros (`ACC-02`) | Na requisição seguinte | A sessão continua válida; a organização responde `404` e some da lista. Não há revogação de sessão |
| **Mudança de papel** | Alteração pela administração de membros | Na requisição seguinte | O papel é relido a cada requisição; nada é guardado na sessão |

## 2. Como os limites são aplicados

- **Marca do login.** O manipulador de sucesso do login grava o instante do login e da última
  requisição na sessão, depois da troca do identificador (proteção contra fixação), então as marcas
  pertencem à sessão autenticada, nunca à anônima que carregou o pedido de login.
- **Filtro** (`BrowserSessionLifetimeFilter`), logo depois de a cadeia carregar o contexto de
  segurança e antes de CSRF, logout e autorização. Sessão sem marca (sem login ou login em
  andamento) passa intacta. A sessão de um login em andamento tem timeout próprio de 30 min no
  container, em vez das 8 h da sessão autenticada, e o login bem-sucedido restaura as 8 h
  (`PendingLoginRequestRepository`, `SEC-02`; ver [proteção da borda HTTP](RATE_LIMITING.md),
  seção 6). Com marca: se `agora >= login + absoluto` ou `agora >= última + inatividade`,
  invalida a sessão, limpa o contexto, apaga o cookie e responde `401 auth.session_expired`; senão,
  renova a última requisição e segue.
- **Relógio injetado** (`Clock`, UTC): os limites são comparados como instantes, sem fuso horário da
  máquina, e testados no instante exato do limite sem esperar.
- **Por que um filtro, além do timeout do contêiner:** o timeout do Tomcat não tem limite absoluto,
  tem granularidade de minutos inteiros (o Spring Boot arredonda para minutos, no mínimo 1), só é
  observável esperando o tempo real e não diferencia "sem sessão" de "sessão vencida". O contêiner
  conta a inatividade a partir do **fim** da última requisição e descarta a sessão sozinho: com o
  mesmo prazo do filtro, a requisição seguinte chegava sem sessão e recebia
  `auth.authentication_required`, sem apagar o cookie (reproduzido no Tomcat real, revisão de
  2026-12-26). Por isso o timeout do contêiner é o limite absoluto, e a subida recusa um valor menor:
  o contêiner guarda toda sessão que o filtro possa precisar encerrar, e o filtro decide os dois
  limites no instante exato.

## 3. Tempos aprovados (`GOV-31`, decidido em 2026-12-23)

| Limite | Valor | Motivo | Alternativas consideradas |
|---|---|---|---|
| Inatividade | **30 min**, aprovado | Igual ao padrão de inatividade do SSO do Keycloak; comum em aplicações B2B de gestão | 15 min (mais rígido, mais logins); 60 min (mais conforto, janela maior para sessão abandonada) |
| Absoluto | **8 h**, aprovado | Uma jornada de trabalho, abaixo do tempo total padrão do SSO (10 h): o Nexus nunca vive mais que a sessão do provedor | 12 h (turnos longos); 24 h (menos logins, risco maior de sessão esquecida) |

Ambos são configuráveis por variável de ambiente; nada no código depende do valor. Um valor vazio,
ilegível, zero ou negativo, ou um limite absoluto menor que o de inatividade, impede a aplicação de
subir: nenhuma configuração desliga a expiração em silêncio (`BrowserSessionLifetimeTest`, nove
combinações recusadas, e os padrões lidos do `application.yaml` real).

**O que o fim da sessão local não promete.** Quando a sessão do Nexus termina por inatividade ou pelo
limite absoluto, o próximo login passa pelo Keycloak. Se a sessão SSO do Keycloak ainda for válida,
ele devolve a pessoa sem pedir a senha de novo. Pedir a senha sempre exigiria `prompt=login` ou
`max_age` no pedido de autorização, decisão não tomada. Para encerrar também a sessão do provedor, o
navegador visita o endereço de logout federado publicado em `GET /app/api/v1/session`.

## 4. Provas

| # | Cenário | Teste |
|---|---|---|
| 1 | Login válido | `BrowserLoginIntegrationTest.aSuccessfulLoginRegistersTheIdentityAndChangesTheSessionId` |
| 2 | Rotação do identificador no login | Mesmo teste |
| 3 | Sessão ativa e renovação | `BrowserSessionLifetimeIntegrationTest.aSessionEndsAfterThirtyMinutesWithoutARequest` (29 + 29 min aceitos); `BrowserSessionLifetimeFilterTest` |
| 4 | Expiração por inatividade, no instante exato | `BrowserSessionLifetimeTest`, `BrowserSessionLifetimeFilterTest`, integração |
| 5 | Expiração absoluta, mesmo com atividade | `anActiveSessionEndsEightHoursAfterSignIn`; `anActiveSessionStillEndsAtTheAbsoluteLimit` |
| 6 | Reutilizar sessão invalidada | Cookie antigo reenviado depois da expiração e depois do logout: `401` |
| 7 e 8 | Logout com e sem CSRF | `logoutRequiresTheCsrfTokenAndEndsTheLocalSessionOnly`; logout de sessão vencida: `logoutOfAnExpiredSessionIsAnsweredAsExpired` |
| 9 | Sem sessão | `anAnonymousRequestIsAnsweredWithAProblemAndNoSession` |
| 10 | Sessão vencida antes de uma mutação | `aMutationOnAnExpiredSessionChangesNothing` (`401`, nenhuma organização criada) |
| 11 | Membership revogada com sessão ativa | `MemberHttpIntegrationTest.aRemovedMemberLosesAccessOnTheNextRequest`; `OrganizationWorkspaceHttpIntegrationTest.aRevocationTakesEffectOnTheNextRequest` |
| 12 | Papel alterado com sessão ativa | `MemberHttpIntegrationTest.aRoleChangedDuringTheSessionAppliesToTheNextRequest` |
| 13 e 14 | Duas abas; troca de organização | `twoTabsOfTheSameSessionReadDifferentOrganizationsAtTheSameTime`; `oneSessionMovesBetweenOrganizationsByRouteOnly`. Na interface (`WEB-04`), a organização fica no endereço de cada aba: `overview.spec.js` ("two tabs stay on their own organizations") e, com a aplicação e o Keycloak reais, `onboarding.spec.js` ("the switcher changes organization, and two tabs stay on their own") |
| 15 | Nenhum token na resposta | `theSessionResponseCarriesNoTokenNoRawClaimAndNoSubject` (nem token, nem subject, nem e-mail; o único valor que vem de uma claim é o nome de exibição, como a plataforma o gravou: `theSessionCarriesTheNameRecordedAtThisSignIn`) |
| 16 | Credenciais separadas entre API e BFF | `aBearerTokenDoesNotOpenTheBrowserSurface`; `aBrowserSessionDoesNotOpenTheIntegrationApi` |
| 17 | Keycloak indisponível | No login: `503` (`BrowserLoginFailureHandlerTest`) e chaves de assinatura limitadas (`SEC-06`). Com sessão ativa: nenhum efeito, a sessão não consulta o provedor |
| 18 | Organização suspensa | `aSuspendedOrganizationIsListedWithItsStatusAndCannotBeOpened` (`403 tenant.suspended`). Na interface, a organização continua na lista e no seletor com a palavra "Suspensa", e a página dela explica a suspensão sem mostrar dado algum: `organizations.spec.js`, `overview.spec.js` |

Mutações controladas (3 de 3 reprovadas): sem o limite absoluto; sem renovar a inatividade; sem
invalidar a sessão vencida.

**Runtime com o Keycloak real** (2026-12-23, imagem desta entrega, limites encurtados para 20 s de
inatividade e 40 s absolutos por um override temporário fora do repositório): login real da
`ana.synthetic`; `200` aos 0, 12 e 24 s (renovação aos 12 s) e `401 auth.session_expired` aos 45 s;
com uma requisição a cada 12 s, `200` até os 36 s e `401 auth.session_expired` aos 41 s. Com os
valores padrão, smoke 34/34 e laboratórios 24/24, 22/22 e 23/23.

## 5. Limites conhecidos

- Sessão na memória de uma instância (ADR-004, premissa A9): reiniciar a aplicação encerra todas as
  sessões; duas instâncias exigiriam sessão compartilhada.
- Não há encerramento iniciado pelo provedor: desativar a pessoa no Keycloak não encerra uma sessão
  do Nexus já aberta; ela termina pelos limites acima. O acesso a cada organização, porém, depende
  da membership, relida a cada requisição.
- Não há revogação de sessão por administrador nem lista de sessões ativas.
- O nome publicado pela sessão (`displayName`) é o gravado naquele login. Uma mudança de nome no
  provedor de identidade aparece no login seguinte, e não durante a sessão.
