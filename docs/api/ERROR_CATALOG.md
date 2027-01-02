# Catálogo de erros da API

Contrato de erro HTTP do Nexus SaaS, conforme a
[RFC 9457 — Problem Details for HTTP APIs](https://www.rfc-editor.org/rfc/rfc9457).

> **English summary.** Every failure is an RFC 9457 problem with the members `type`, `title`,
> `status`, `detail`, `instance`, `code` and `correlationId`; validation errors add `details`. A
> program receives it as `application/problem+json`; a person who opened an address outside the APIs
> in a browser receives a page of the interface, with the same status. Clients must branch on
> `code`, never on `detail`. Nothing internal (stack trace, SQL, exception message, data of another
> tenant) is ever part of a response.

**Estado: implementado** na fundação da aplicação (microtarefa `API-01`); os códigos de negócio
(`<módulo>.<motivo>`) entram neste catálogo junto com cada capacidade (seção 4). As tabelas das seções 2 e 3 são verificadas por teste (`ProblemCatalogTest`): tipo,
título, status ou código divergente do código-fonte quebra o build. O restante do documento é
prosa mantida em revisão; cada regra descrita tem o teste que a prova citado na seção 8.

<p align="center">
  <a href="../architecture/diagrams/rendered/33-http-error-contract.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="../architecture/diagrams/rendered/33-http-error-contract.dark.svg">
      <img src="../architecture/diagrams/rendered/33-http-error-contract.light.svg" width="940" alt="Contrato de erros HTTP. Erros do Spring MVC, de filtros, da segurança e do container convergem: os três primeiros chegam ao GlobalProblemHandler, diretamente ou por pontes, e os do container ao ContainerErrorController. Ambos usam a ProblemDetailFactory e o ProblemLogger, que produzem o problema e a linha de log com o mesmo correlation id. As exceções de negócio dos use cases chegam ao mesmo handler. No fim, a ProblemRepresentation decide só o formato: application/problem+json para programas, ou uma página HTML para quem abriu o endereço no navegador.">
    </picture>
  </a>
</p>

Fonte e variantes da imagem: [índice dos diagramas](../architecture/diagrams/README.md), visão 33.

## 1. Formato

```http
HTTP/1.1 409 Conflict
Content-Type: application/problem+json
X-Correlation-Id: 0f8fad5b-d9cb-469f-a165-70867728950e

{
  "type": "/problems/conflict",
  "title": "Conflict",
  "status": 409,
  "detail": "Texto estável e seguro que descreve a ocorrência.",
  "instance": "/api/v1/caminho-da-requisicao",
  "code": "modulo.motivo",
  "correlationId": "0f8fad5b-d9cb-469f-a165-70867728950e"
}
```

| Membro | Origem | Regra |
|---|---|---|
| `type` | RFC 9457 | Referência de URI relativa que identifica a classe do problema (seção 3). Conjunto fechado |
| `title` | RFC 9457 | Fixo por `type`; não muda entre ocorrências |
| `status` | RFC 9457 | Igual ao status HTTP da resposta |
| `detail` | RFC 9457 | Explicação legível. Pode ser reescrita entre versões; **não** usar para decisão em código |
| `instance` | RFC 9457 | Caminho da requisição que falhou, sem query string, sem parâmetros de caminho (`;nome=valor`) e com as barras iniciais repetidas reduzidas a uma |
| `code` | Extensão | Identificador estável da situação, `contexto.motivo` em minúsculas. É o campo para decisão em código |
| `correlationId` | Extensão | Mesmo valor do cabeçalho `X-Correlation-Id`. Liga a resposta às entradas de log |
| `details` | Extensão | Presente apenas quando há campos ou parâmetros a apontar (seção 5) |

Nenhum outro membro é emitido. A ausência de `timestamp`, `path`, `error`, `message`, `exception`
e `trace` é deliberada e verificada em todo teste que recebe um erro.

### Por que `type` é uma referência relativa

A RFC recomenda uma URI que, quando resolvida, leve à documentação do problema. O projeto não
possui um host público de documentação, e inventar uma URL absoluta deixaria um identificador
apontando para lugar nenhum ou atrelaria o contrato a uma hospedagem. A referência relativa
`/problems/<slug>` é válida (RFC 9457, seção 3.1.1), é idêntica em todos os ambientes e passa a ser
resolvível quando a aplicação publicar este catálogo naquele caminho, sem alterar o identificador.
Contrapartida aceita: a RFC alerta que nem todo consumidor resolve referências relativas; por isso
o campo de decisão é `code`.

### Quando a resposta é uma página

Quem abre no navegador um endereço que não pode ser atendido recebe uma página da interface, e não o
documento JSON (`WEB-10`). **Só o formato é negociado:** status, `Retry-After`, `Allow`,
`X-Correlation-Id`, cookies, linha de log e métrica são os mesmos, então pedir HTML não abranda nem
esconde uma recusa.

A página sai quando as três condições valem ao mesmo tempo; em qualquer outro caso sai o JSON:

| Condição | Por quê |
|---|---|
| O método é `GET` ou `HEAD` | Abrir um endereço não altera nada. Uma alteração recusada foi enviada por um programa |
| O tipo nomeado com maior preferência no `Accept` é `text/html` | É o que um navegador pede ao abrir um endereço. `*/*`, `Accept` ausente ou ilegível e `application/json` são de programas, que continuam recebendo o que sempre receberam. O `User-Agent` não é lido. A exceção conhecida é o cliente HTTP de versões antigas do Java, que pede HTML sem que ninguém mande: fora das APIs, recebe a página, com o mesmo status |
| O caminho não é de uma API nem operacional (`/app`, `/api`, `/actuator` e tudo abaixo) | O contrato dessas rotas publica um formato de erro só. Quem digita um endereço delas está inspecionando a API |

São três páginas, e a escolha segue o que a pessoa pode fazer, não o motivo da recusa:

| Página | Quando | O que oferece |
|---|---|---|
| `sign-in-failed.html` | Falha no retorno do provedor de identidade (`auth.login_failed` ou `503`) e sessão vencida (`auth.session_expired`) | Um login novo, ou voltar ao início. O retorno não pode ser repetido: o login pendente já foi gasto |
| `unavailable.html` | `429` em qualquer endereço e os demais `5xx` | Aguardar e atualizar a página, ou voltar ao início |
| `not-found.html` | Todas as outras recusas, incluído o `401` de um endereço que não existe | Voltar ao início |

- **A página não diz o motivo.** Um endereço desconhecido e um protegido recebem a mesma página e o
  mesmo `401`: um `404` só para o primeiro revelaria o que existe. O endereço pedido, os parâmetros e
  o `code` nunca são escritos nela; só o código de suporte, que é o `correlationId`, escapado.
- **A política de conteúdo é a dos documentos** (`PageResponseHeaders`), e só ela: a política mais
  restrita das respostas JSON impediria a página de carregar o próprio estilo.
- As páginas são lidas do build da interface na subida e ficam em memória, então enviá-las não
  depende de nada que também possa estar falhando ([interface web](../architecture/WEB_FRONTEND.md),
  seção 3.10).

## 2. Tipos de problema

| `type` | `title` | `status` | Quando ocorre |
|---|---|---|---|
| `/problems/bad-request` | Bad request | `400` | Requisição ilegível, parâmetro ausente ou em formato inválido, valor que o modelo não aceita |
| `/problems/validation-failed` | Validation failed | `400` | Validação de campos reprovada; acompanha `details` |
| `/problems/unauthenticated` | Authentication required | `401` | Credencial ausente ou recusada |
| `/problems/access-denied` | Access denied | `403` | Chamador autenticado sem permissão para a operação no próprio tenant |
| `/problems/not-found` | Resource not found | `404` | Recurso inexistente **ou pertencente a outro tenant**, e rota inexistente |
| `/problems/method-not-allowed` | Method not allowed | `405` | Método HTTP não suportado no caminho; o cabeçalho `Allow` é mantido |
| `/problems/not-acceptable` | Not acceptable | `406` | Nenhuma representação pedida em `Accept` pode ser produzida |
| `/problems/conflict` | Conflict | `409` | Conflito com o estado atual: duplicidade, quota esgotada, transição inválida, chave de idempotência reutilizada com outro payload |
| `/problems/precondition-failed` | Precondition failed | `412` | Versão desatualizada do recurso (`If-Match` divergente) |
| `/problems/precondition-required` | Precondition required | `428` | Alteração que exige `If-Match` com uma versão chegou sem ele, ou com `*` (RFC 6585) |
| `/problems/content-too-large` | Content too large | `413` | Corpo da requisição acima do limite aceito pela API (64 KB; `SEC-02`) |
| `/problems/unsupported-media-type` | Unsupported media type | `415` | `Content-Type` não suportado |
| `/problems/too-many-requests` | Too many requests | `429` | Limite de requisições do chamador esgotado; o cabeçalho `Retry-After` diz quantos segundos esperar ([limitação de taxa](../security/RATE_LIMITING.md)) |
| `/problems/business-rule-violation` | Business rule violation | `422` | Regra de negócio rejeita uma requisição bem formada, quando o contrato da operação documentar |
| `/problems/internal-error` | Internal server error | `500` | Defeito. O corpo traz apenas um texto fixo e o `correlationId` |
| `/problems/outcome-unknown` | Outcome unknown | `500` | A alteração foi executada e o banco não confirmou se ela ficou gravada (`R-19`). Conferir o estado atual antes de repetir |
| `/problems/service-unavailable` | Service unavailable | `503` | Dependência temporariamente indisponível; nada foi alterado, e repetir a requisição é adequado. As exceções são dois códigos próprios da compra (seção 4) e o login: a identidade da pessoa pode ter sido registrada antes da falha, e entrar de novo encontra a mesma |

Status `4xx` sem linha própria, informado pelo container ou pelo framework (por exemplo `431`),
mantém o status original e usa o tipo padrão da RFC: `about:blank`, com `title` igual à
frase do status (`Client error` quando o código não tem frase registrada) e `code`
`request.rejected`. `type` e `title` são escritos explicitamente: o documento tem os mesmos membros
em todo erro.

Um status `5xx` informado pelo framework nunca é rebaixado para erro do cliente, mesmo quando a
classe da exceção costuma significar `400`: variável de caminho ausente e valor de retorno reprovado
são defeitos da aplicação e respondem `500`.

**`429 Too Many Requests`** é produzido pela limitação de taxa (`SEC-02`, ADR-019), sempre com
`Retry-After` em segundos inteiros: o cliente que espera esse tempo é admitido. A resposta não diz
qual limite se esgotou nem qual chave foi contada. O cliente repete com espera exponencial e jitter
a partir do valor recebido ([limitação de taxa](../security/RATE_LIMITING.md)).

## 3. Erros da plataforma

Detectados antes ou fora de um caso de uso. Os textos de `detail` são fixos e definidos pela
aplicação; mensagens do framework nunca são repassadas.

| `code` | `type` | `status` | Origem | Situação |
|---|---|---|---|---|
| `request.malformed_body` | `/problems/bad-request` | `400` | Transporte | Corpo ausente, que não pode ser lido como o JSON esperado, ou que repete um membro (`SEC-03`) |
| `request.invalid_parameter` | `/problems/bad-request` | `400` | Transporte | Parâmetro ou cabeçalho obrigatório ausente, ou com tipo inválido; `details` nomeia o parâmetro. Também a query string que não pode ser decodificada (percent-encoding inválido), sem `details` |
| `request.rejected` | `/problems/bad-request` | `400` | Transporte | Requisição recusada antes de chegar à aplicação: firewall HTTP, ou o próprio Tomcat ao ler a requisição (cabeçalhos acima de 8 KB, barra codificada no caminho). Neste último caso, o relatório de erro do container escreve o mesmo documento e os mesmos cabeçalhos de segurança (`SEC-03`) |
| `request.validation_failed` | `/problems/validation-failed` | `400` | Validação | Um ou mais campos inválidos; ver `details` |
| `auth.authentication_required` | `/problems/unauthenticated` | `401` | Autenticação | Requisição sem credencial em rota protegida; também a notificação do provedor de pagamento sem prova de quem a enviou (`PAY-05`), que não diz o que faltou |
| `auth.invalid_token` | `/problems/unauthenticated` | `401` | Autenticação | Token malformado, expirado ou não válido para esta API |
| `auth.login_failed` | `/problems/unauthenticated` | `401` | Autenticação | Login do navegador recusado no retorno do provedor de identidade (state, nonce, código, PKCE, ID token ou identidade inválidos); nenhuma sessão autenticada é criada |
| `auth.session_expired` | `/problems/unauthenticated` | `401` | Autenticação | A sessão do navegador existia, mas atingiu o limite de inatividade (30 min sem requisição) ou o limite absoluto (8 h desde o login; aprovado no `GOV-31`). A sessão é invalidada e o cookie apagado; a requisição não chega a nenhum controller, mesmo sendo mutação com token CSRF válido. O cliente inicia um novo login ([sessão do navegador](../security/BROWSER_SESSION.md)) |
| `auth.access_denied` | `/problems/access-denied` | `403` | Autorização | Operação negada na borda HTTP |
| `auth.csrf_rejected` | `/problems/access-denied` | `403` | Autorização | Requisição de alteração da superfície do navegador sem o token CSRF válido da sessão; o cliente lê a sessão de novo e repete |
| `request.route_not_found` | `/problems/not-found` | `404` | Transporte | Nenhum recurso no caminho |
| `request.method_not_allowed` | `/problems/method-not-allowed` | `405` | Transporte | Método não suportado |
| `request.not_acceptable` | `/problems/not-acceptable` | `406` | Transporte | `Accept` não atendível. O erro é entregue como `application/problem+json` mesmo assim, salvo quando a resposta é uma página (seção 1) |
| `request.unsupported_media_type` | `/problems/unsupported-media-type` | `415` | Transporte | `Content-Type` não suportado |
| `request.body_too_large` | `/problems/content-too-large` | `413` | Transporte | Corpo acima de 64 KB: recusado pelo `Content-Length` declarado, antes de qualquer outro filtro, ou durante a leitura, quando o corpo chega sem tamanho declarado |
| `request.rate_limited` | `/problems/too-many-requests` | `429` | Limitação de taxa | Limite do chamador esgotado (por endereço, pessoa, service principal ou fluxo sensível); `Retry-After` em segundos |
| `platform.internal_error` | `/problems/internal-error` | `500` | Infraestrutura | Falha inesperada. Não diz nada sobre a gravação: um defeito depois do `COMMIT` responde o mesmo que um antes dele. Numa alteração, tratar como resultado desconhecido |
| `platform.outcome_unknown` | `/problems/outcome-unknown` | `500` | Infraestrutura | A conexão com o banco caiu, ou ficou muda por 15 s, depois de o `COMMIT` de uma alteração ser pedido. A gravação pode existir. Só alterações respondem com este código |
| `platform.dependency_unavailable` | `/problems/service-unavailable` | `503` | Infraestrutura | Banco inacessível ou saturado, transação que não pôde ser aberta, conexão perdida antes do `COMMIT`, condição transitória de banco, chaves do provedor de identidade indisponíveis. Nada foi alterado |

Regras de segurança que este conjunto materializa:

- **Token recusado não é explicado.** Assinatura inválida, emissor errado, audiência errada e
  expiração produzem o mesmo corpo (`auth.invalid_token`) e o mesmo desafio. Os desafios
  `WWW-Authenticate` da API de integração são valores fixos (tabela abaixo): o desafio padrão do
  Spring Security copiava a mensagem do decodificador para `error_description` e montava uma URL a
  partir do cabeçalho `Host` da requisição, e por isso não é usado.
- **Login recusado não é explicado.** Todo retorno inválido do provedor de identidade produz
  `auth.login_failed`, com o mesmo texto; o `error_description` que a URL de retorno trouxer nunca
  é publicado, porque qualquer um pode forjá-lo. Provedor inacessível durante o login responde
  `503` (`platform.dependency_unavailable`), porque repetir mais tarde pode funcionar.
- **Token que não pôde ser verificado não é token inválido.** Se as chaves do provedor de
  identidade não puderem ser obtidas, a resposta é `503`, não `401`: um `401` faria clientes
  corretos descartarem uma credencial válida.
- **Defeito não vira indisponibilidade.** Violação de constraint ou erro de SQL que chegue à borda
  é `500`. Responder `503` convidaria o cliente a repetir algo que nunca vai funcionar.
- **Dúvida não vira certeza (`R-19`).** Quando uma alteração falha, a API só diz que nada mudou se
  isso estiver provado. A tabela abaixo mostra os quatro casos.
- **Recurso de outro tenant responde `404`, nunca `403`,** para não confirmar a existência.
- **Entrada do cliente não vira erro de servidor.** Query string que o container não consegue
  decodificar responde `400`. Sem esse tratamento, qualquer chamador elevaria a taxa de `5xx` e os
  alertas que a observam.

O que a resposta de uma alteração prova sobre a gravação (`R-19`):

| Caso | O que aconteceu | Resposta | Repetir |
|---|---|---|---|
| Recusada antes da gravação | Validação, autorização, regra de negócio, versão desatualizada | `4xx` com o código da recusa | Só depois de corrigir o motivo |
| Rollback comprovado | O trabalho falhou antes do `COMMIT`, ou o banco respondeu que o recusou | `503 platform.dependency_unavailable` | Seguro |
| Confirmada | O banco respondeu ao `COMMIT` | `2xx` | Não se aplica |
| Resultado desconhecido | O `COMMIT` foi pedido e a resposta não chegou, ou o cliente ficou sem resposta, ou houve um defeito | `500 platform.outcome_unknown`, `500 platform.internal_error`, ou nenhuma | Conferir o estado atual antes |

O que acontece quando a pessoa repete, igual, uma alteração que tinha sido gravada sem resposta. Cada
linha é um caso de `UnknownWriteOutcomeHttpIntegrationTest`, com o corte feito antes e depois de o
banco aplicar o `COMMIT`:

| Alteração | A repetição responde | Duplica? |
|---|---|---|
| Criar organização, com a mesma `Idempotency-Key` | `201`, a mesma organização | Não |
| Contratar o PRO, com a mesma `Idempotency-Key` | `201` ou `202`, o mesmo pagamento | Não |
| Alterar organização, projeto ou tarefa; arquivar projeto | `412`, a versão enviada não é mais a atual | Não |
| Convidar; revogar ou aceitar convite | `409` (`invitation.already_pending`, `invitation.not_pending`) | Não |
| Alterar o papel de um membro | `200`, nada muda | Não |
| Remover membro | `409 organization.membership_already_revoked` | Não |
| Incluir ou retirar participante | `204`, nada muda | Não |
| Criar projeto ou tarefa | `201`, **outro** projeto ou tarefa | **Sim.** Não há chave nem versão, e o servidor não sabe que é a mesma intenção. A interface confere a lista antes de deixar repetir |

Desafios `WWW-Authenticate` da API de integração (`/api/v1/**`, RFC 6750 seção 3):

| Situação | Status | `code` | `WWW-Authenticate` |
|---|---|---|---|
| Requisição sem credencial | `401` | `auth.authentication_required` | `Bearer` |
| Token recusado, por qualquer motivo | `401` | `auth.invalid_token` | `Bearer error="invalid_token"` |
| Token válido sem o scope da operação, ou operação não declarada (`IAM-03`, negação por padrão) | `403` | `auth.access_denied` | `Bearer error="insufficient_scope"` |
| Token que não pôde ser verificado | `503` | `platform.dependency_unavailable` | ausente: o cliente deve repetir, não reautenticar |

Na API de integração, uma rota que não está declarada no catálogo de operações responde `403`
mesmo que não exista handler: a negação acontece antes do roteamento, então um token válido não
distingue rota inexistente de rota não concedida. `request.route_not_found` só aparece dentro de
um padrão declarado. A produção declara as quatro leituras de projetos e tarefas (`API-07`).

## 4. Erros de negócio

Domínio e aplicação lançam exceções que estendem `NexusException`, com um `ErrorCode`, uma
`ErrorCategory` e um `detail` publicável. Nenhuma delas conhece HTTP. A borda converte a categoria
em status:

| Categoria (`ErrorCategory`) | `type` | `status` |
|---|---|---|
| `INVALID_INPUT` | `/problems/bad-request` | `400` |
| `ACCESS_DENIED` | `/problems/access-denied` | `403` |
| `NOT_FOUND` | `/problems/not-found` | `404` |
| `CONFLICT` | `/problems/conflict` | `409` |
| `PRECONDITION_FAILED` | `/problems/precondition-failed` | `412` |
| `PRECONDITION_REQUIRED` | `/problems/precondition-required` | `428` |
| `RULE_VIOLATION` | `/problems/business-rule-violation` | `422` |
| `DEPENDENCY_UNAVAILABLE` | `/problems/service-unavailable` | `503` |

O `detail` de uma exceção de negócio é devolvido como escrito. Por contrato, ele descreve a
situação em termos que o chamador já conhece e nunca contém dado de outro tenant, SQL,
identificador interno, credencial ou dado de pagamento. Contexto de diagnóstico vai para o log.

Códigos de negócio publicados:

| `code` | Categoria | `status` | Lançado por | Situação |
|---|---|---|---|---|
| `tenant.invalid_identifier` | `INVALID_INPUT` | `400` | `TenantId` (`shared.domain.tenant`) | O identificador de organização recebido não é um UUID versão 4 na forma canônica. O `detail` é constante e não repete o valor recebido |
| `tenant.not_found` | `NOT_FOUND` | `404` | `TenantAccessResolver` (`shared.application.usecase`) | A pessoa não tem membership ativa na organização da rota: nenhuma membership, membership revogada, organização inexistente ou de terceiros. Uma só resposta para todos os casos; `detail` constante, sem o identificador |
| `tenant.suspended` | `ACCESS_DENIED` | `403` | `TenantAccessResolver` (`shared.application.usecase`) | A pessoa é membro ativo, mas a organização está suspensa (`GOV-15`): toda operação de negócio é negada, leitura ou escrita. Só membros ativos recebem esta resposta |
| `tenant.service_principal_not_linked` | `ACCESS_DENIED` | `403` | Borda HTTP do resolvedor (`access.adapter.inbound.web`) | Um token de integração chegou a uma rota feita para pessoas (membro com papel). Um service principal nunca tem papel: atua só pelo próprio vínculo, nas rotas de integração (`IAM-05`, [ADR-016](../adr/ADR-016-service-principal-links.md)). A resposta não depende da organização pedida nem do vínculo. O código manteve o nome publicado |
| `authorization.permission_denied` | `ACCESS_DENIED` | `403` | `PermissionGuard` (`shared.application.usecase`) | O membro está ativo numa organização ativa, mas o seu papel não permite a ação, ou a permite só num recurso a que o membro não está ligado. `detail` constante: não cita ação, papel nem identificador ([autorização por papel](../architecture/AUTHORIZATION.md)) |
| `organization.invalid_name` | `INVALID_INPUT` | `400` | `OrganizationName` (`organizations.domain.organization`) | Nome vazio depois da normalização, com mais de 150 caracteres, ou com caractere de controle ou de direção de texto. `detail` constante |
| `organization.invalid_slug` | `INVALID_INPUT` | `400` | `OrganizationSlug` (`organizations.domain.organization`) | Slug fora do formato: 3 a 63 letras minúsculas, dígitos ou hífens isolados. `detail` constante |
| `organization.slug_unavailable` | `CONFLICT` | `409` | `OrganizationRepository` (`organizations.application.port`) | Outra organização já usa o slug. Detectado só pela constraint única, nunca por consulta prévia. `detail` constante, sem repetir o slug |
| `provisioning.invalid_idempotency_key` | `INVALID_INPUT` | `400` | `IdempotencyKey` (`shared.domain.idempotency`) | O cabeçalho `Idempotency-Key` existe mas não tem 16 a 128 letras, dígitos, `-` ou `_`. O valor recebido não é repetido na resposta nem nos logs. O código manteve o nome publicado |
| `provisioning.idempotency_key_reused` | `CONFLICT` | `409` | `CreateOrganizationUseCase` (`organizations.application.usecase`) | A mesma pessoa enviou a mesma chave com outro nome ou slug. A primeira requisição vale; a resposta não revela o que ela criou ([provisionamento](../architecture/ORGANIZATION_PROVISIONING.md)) |
| `organization.invalid_status_transition` | `CONFLICT` | `409` | `Organization` (`organizations.domain.organization`) | Suspender uma organização suspensa ou reativar uma ativa |
| `organization.membership_already_exists` | `CONFLICT` | `409` | `MembershipRepository` (`organizations.application.port`) | A pessoa já tem membership nesta organização, ativa ou revogada. Detectado só pela chave primária `memberships_pkey`. `detail` constante, sem identificadores |
| `organization.membership_already_revoked` | `CONFLICT` | `409` | `Membership` (`organizations.domain.membership`) | Remover um membro já removido, ou alterar o papel de uma membership revogada: o papel de uma membership revogada é histórico e não muda |
| `identity.invalid_identifier` | `INVALID_INPUT` | `400` | `IdentityId` (`shared.domain.tenant`) | O identificador de membro da rota (`/members/{identityId}`) não é um UUID versão 4 na forma canônica. `detail` constante, sem o valor recebido |
| `organization.invalid_member_role` | `INVALID_INPUT` | `400` | `MembershipRole` (`organizations.domain.membership`) | O papel pedido não é exatamente `OWNER`, `ADMIN`, `MANAGER`, `MEMBER` ou `VIEWER`. `detail` lista os nomes aceitos, nunca repete o recebido |
| `organization.invalid_member_cursor` | `INVALID_INPUT` | `400` | Borda HTTP de membros (`organizations.adapter.inbound.web`) | O `cursor` não é um que a API emitiu para esta lista e este filtro (cursor de colaboradores na lista de membros, de `status=ACTIVE` sob `status=REVOKED`, ou de formato anterior). Use o `nextCursor` da página anterior ([paginação](PAGINATION.md)) |
| `organization.member_not_found` | `NOT_FOUND` | `404` | `ChangeMemberRoleUseCase`, `RemoveMemberUseCase` (`organizations.application.usecase`) | A pessoa não tem membership, ativa ou revogada, nesta organização. Só OWNER e ADMIN chegam a esta resposta (os outros papéis recebem `403` antes); um membro de outra organização é indistinguível de quem não existe |
| `organization.last_owner` | `CONFLICT` | `409` | `OwnerContinuity` (`organizations.domain.membership`) | Remover ou rebaixar o único OWNER ativo deixaria a organização sem OWNER, inclusive quando duas requisições concorrentes tentam isso juntas. Promova outro membro a OWNER antes ([administração de membros](../architecture/MEMBER_ADMINISTRATION.md)) |
| `organization.membership_changed_concurrently` | `CONFLICT` | `409` | `ChangeMemberRoleUseCase`, `RemoveMemberUseCase` (`organizations.application.usecase`) | O papel do próprio chamador mudou entre a resolução da requisição e o lock da operação. Nada foi alterado; reenviar avalia o papel atual |
| `organization.version_mismatch` | `PRECONDITION_FAILED` | `412` | `UpdateOrganizationSettingsUseCase` (`organizations.application.usecase`) | Nenhuma tag do `If-Match` corresponde à atual: outra alteração foi confirmada antes, ou as tags não podem corresponder (fracas, de outro papel, sem papel, valores que não são versão, lista vazia). Avaliado depois da permissão e da associação. Ausência ou `*` é `428 request.precondition_required`; sintaxe inválida, `400 request.invalid_precondition` ([precondições](CONDITIONAL_REQUESTS.md)). Nada foi gravado; leia a organização de novo ([espaço de trabalho](../architecture/ORGANIZATION_WORKSPACE.md)) |
| `request.precondition_required` | `PRECONDITION_REQUIRED` | `428` | `VersionCondition` (`shared.application.usecase`), avaliado pelo caso de uso | A alteração exige `If-Match` com o `ETag` da versão lida, e ele não veio, ou veio `*`, que é HTTP válido mas não nomeia versão (regra do Nexus). O `detail` orienta o reenvio em cada caso. Resposta com `Cache-Control: no-store`. Nada foi gravado ([precondições](CONDITIONAL_REQUESTS.md)) |
| `request.invalid_precondition` | `INVALID_INPUT` | `400` | `VersionCondition` (`shared.application.usecase`), avaliado pelo caso de uso | O `If-Match` não é `*` nem uma lista de tags de entidade (RFC 9110, seção 13.1.1): valor sem aspas, aspas desbalanceadas, `*` dentro de lista, ou mais de 16 elementos. Uma lista válida não é erro. O valor não é ecoado ([precondições](CONDITIONAL_REQUESTS.md)) |
| `organization.not_active` | `CONFLICT` | `409` | `Organization` (`organizations.domain.organization`) | Alteração pedida para uma organização suspensa. Normalmente inalcançável por HTTP: o resolvedor já responde `403 tenant.suspended`; existe para o agregado manter a regra sozinho |
| `invitation.invalid_email` | `INVALID_INPUT` | `400` | `InvitationEmail` (`organizations.domain.invitation`) | O endereço do convite não tem forma de e-mail (uma `@`, domínio com ponto, sem espaço ou caractere de controle, até 254 caracteres). `detail` constante, nunca repete o endereço |
| `invitation.already_pending` | `CONFLICT` | `409` | `JdbcInvitationRepository` (índice `invitations_one_pending_per_email`) | A organização já tem um convite pendente e válido para esse endereço. Revogue-o antes de convidar de novo |
| `invitation.not_pending` | `CONFLICT` | `409` | `Invitation` (`organizations.domain.invitation`) | O convite já foi aceito, revogado ou venceu; estados terminais não mudam. No aceite, inclui o perdedor de aceites simultâneos e o aceite repetido |
| `invitation.not_found` | `NOT_FOUND` | `404` | `DefaultRevokeInvitationUseCase`, `DefaultAcceptInvitationUseCase`, `InvitationController` | Nenhum convite com esse identificador na organização da rota (o mesmo para o de outra organização e para um identificador que não é UUID); no aceite, token desconhecido, malformado ou de outra pessoa |
| `invitation.invalid_cursor` | `INVALID_INPUT` | `400` | Borda HTTP de convites (`organizations.adapter.inbound.web`) | O `cursor` não é um que a API emitiu para a lista de convites. Use o `nextCursor` da página anterior ([paginação](PAGINATION.md)) |
| `invitation.recipient_unverified` | `ACCESS_DENIED` | `403` | `DefaultAcceptInvitationUseCase` (`organizations.application.usecase`) | A pessoa autenticada não tem endereço verificado pelo provedor: sem `email`, `email_verified` ausente ou falso, ou sessão aberta antes do escopo `nexus-verified-email`. Conferido antes do token, não revela nada sobre convites. Verificar o e-mail no provedor e entrar de novo |
| `invitation.already_member` | `CONFLICT` | `409` | `DefaultAcceptInvitationUseCase` | Quem aceita já é membro ativo da organização do convite; nada muda e o convite continua pendente |
| `invitation.inviter_not_authorized` | `CONFLICT` | `409` | `DefaultAcceptInvitationUseCase` | Quem convidou não é mais membro ativo ou não tem mais papel que permita conceder o papel convidado ([ADR-017](../adr/ADR-017-invitation-acceptance.md)); pedir um convite novo |
| `entitlements.quota_exceeded` | `CONFLICT` | `409` | `ProjectQuota` (`entitlements.domain.quota`) | A organização já tem tantos projetos ativos quanto o plano vigente permite (FREE 5, PRO 50, lidos do catálogo). Nada foi criado. Recusa de negócio, nunca falha técnica: espera de lock além do limite ou banco indisponível é `503`. O `detail` não cita plano nem preço ([criação de projetos](../architecture/PROJECTS.md)) |
| `project.invalid_name` | `INVALID_INPUT` | `400` | `ProjectName` (`projects.domain.project`) | Nome vazio depois da normalização, com mais de 150 caracteres, ou com caracteres de controle ou de direção de texto. O valor não é ecoado |
| `project.invalid_description` | `INVALID_INPUT` | `400` | `ProjectDescription` (`projects.domain.project`) | Descrição com mais de 2000 caracteres, ou com caracteres de controle (exceto quebra de linha) ou de direção de texto. Ausente ou em branco é "sem descrição". O valor não é ecoado |
| `project.not_found` | `NOT_FOUND` | `404` | `ProjectNotFoundException` (`projects.application.usecase`) | Nenhum projeto que quem chama pode ler tem esse identificador nesta organização: não existe, é de outra organização, ou existe e quem chama não está atribuído a ele (MANAGER, MEMBER, VIEWER). Os três casos respondem igual (FR-PRJ-04, ADR-005). Um identificador que não é UUID v4 canônico também ([projetos](../architecture/PROJECTS.md)) |
| `project.version_mismatch` | `PRECONDITION_FAILED` | `412` | `StaleProjectVersionException` (`projects.application.usecase`) | O `If-Match` não nomeia a versão atual do projeto: alguém alterou antes. Nada foi gravado, nenhuma versão mudou, nenhum evento foi registrado. Leia o projeto de novo e repita a alteração a partir do novo `ETag`. No arquivamento (`PRJ-04`), também a repetição com a tag anterior ao arquivamento: relido, o projeto aparece `ARCHIVED`, e nenhuma vaga é devolvida duas vezes |
| `project.archived` | `CONFLICT` | `409` | `ProjectArchivedException` (`projects.domain.project`) | O projeto está arquivado e não aceita alteração (FR-PRJ-08). Continua legível. Arquivar de novo não usa este código: com a tag atual responde `204` sem efeito ([arquivamento](../architecture/PROJECT_ARCHIVING.md)) |
| `project.member_not_found` | `NOT_FOUND` | `404` | `ProjectMemberNotFoundException` (`projects.application.usecase`) | A identidade indicada para participar do projeto não é membro ativo desta organização: desconhecida, revogada ou só de outra organização (FR-PRJ-06, I7). Os três casos respondem igual; um identificador que não é UUID v4 canônico também ([participantes](../architecture/PROJECT_PARTICIPANTS.md)) |
| `project.invalid_cursor` | `INVALID_INPUT` | `400` | Borda HTTP de projetos (`projects.adapter.inbound.web`) | O `cursor` não serve à lista de projetos desta organização, à lista de membros ou ao histórico deste projeto: malformado, sem uma posição válida, de outra lista ou emitido listando outra organização ou outro projeto (FR-API-04, `PRJ-05`, `PRJ-06`). O valor não é ecoado |
| `task.invalid_title` | `INVALID_INPUT` | `400` | `InvalidTaskTitleException` (`projects.domain.task`) | O título da tarefa tem de ter 1 a 150 caracteres, numa linha, sem caracteres de controle nem de direção de texto ([tarefas](../architecture/TASKS.md)). Exposto a partir do `TSK-02` |
| `task.invalid_description` | `INVALID_INPUT` | `400` | `InvalidTaskDescriptionException` (`projects.domain.task`) | A descrição da tarefa tem de ter 1 a 2000 caracteres, com a quebra de linha como único controle. Exposto a partir do `TSK-02` |
| `task.invalid_transition` | `CONFLICT` | `409` | `InvalidTaskTransitionException` (`projects.domain.task`) | A máquina de estados (`GOV-05`) não permite ir do estado atual ao pedido, qualquer que seja o papel; nada muda. Exposto a partir do `TSK-03` |
| `task.not_found` | `NOT_FOUND` | `404` | `TaskNotFoundException` (`projects.application.usecase`) | Nenhuma tarefa deste projeto tem esse identificador: não existe, é de outro projeto ou de outra organização; um identificador que não é UUID v4 canônico também ([tarefas](../architecture/TASKS.md)) |
| `task.assignee_not_participant` | `RULE_VIOLATION` | `422` | `TaskAssigneeNotParticipantException` (`projects.application.usecase`) | O responsável indicado não participa do projeto com associação ativa (FR-TSK-03): fora do projeto, revogado, desconhecido ou malformado. Os casos respondem igual |
| `task.assignee_not_eligible` | `RULE_VIOLATION` | `422` | `TaskAssigneeNotEligibleException` (`projects.application.usecase`) | O responsável participa do projeto, mas o papel não pode ter tarefas: VIEWER (`TSK-03`, N6). Também ao reabrir uma tarefa concluída cujo responsável virou VIEWER; o mesmo pedido pode trocar ou remover o responsável |
| `task.version_mismatch` | `PRECONDITION_FAILED` | `412` | `StaleTaskVersionException` (`projects.application.usecase`) | O `If-Match` não nomeia a versão atual da tarefa: outra alteração, ou uma desatribuição por saída ou rebaixamento, veio antes. Nada foi gravado |
| `task.invalid_status` | `INVALID_INPUT` | `400` | Borda HTTP de tarefas (`projects.adapter.inbound.web`) | O `status` enviado num `PATCH` não é um dos cinco estados, escrito exatamente, ou veio `null`. O valor não é ecoado |
| `task.invalid_due_date` | `INVALID_INPUT` | `400` | Borda HTTP de tarefas (`projects.adapter.inbound.web`) | O prazo não é uma data de calendário no formato `AAAA-MM-DD`, com ano de quatro dígitos (1000 a 9999) (`GOV-13`). O valor não é ecoado |
| `task.invalid_filter` | `INVALID_INPUT` | `400` | Borda HTTP de tarefas (`projects.adapter.inbound.web`) | Um filtro da lista não é um estado da tarefa (nome exato) nem um identificador canônico de membro. O valor não é ecoado |
| `task.invalid_cursor` | `INVALID_INPUT` | `400` | Borda HTTP de tarefas (`projects.adapter.inbound.web`) | O `cursor` não é um que a API emitiu para esta lista de tarefas: malformado, editado, de outro projeto, de outros filtros ou de outra organização (FR-API-04). O valor não é ecoado |
| `payment.invalid_transition` | `CONFLICT` | `409` | `InvalidPaymentTransitionException` (`payments.domain.payment`) | O pagamento não aceita a mudança no estado em que está (`GOV-05`), como a recusa de um que já foi confirmado; nada muda. Nenhuma rota o devolve hoje |
| `payment.invalid_plan` | `INVALID_INPUT` | `400` | Borda HTTP de pagamentos (`payments.adapter.inbound.web`) | O `plan` não é `PRO`, escrito exatamente: `FREE` é um plano, mas não se compra (`PAY-03`). O valor não é ecoado |
| `payment.invalid_method` | `INVALID_INPUT` | `400` | Borda HTTP de pagamentos (`payments.adapter.inbound.web`) | O `method` não é `PIX`, `DEBIT_CARD` ou `CREDIT_CARD`, escrito exatamente (`PAY-03`). O valor não é ecoado |
| `payment.invalid_payer_document` | `INVALID_INPUT` | `400` | Borda HTTP de pagamentos (`payments.adapter.inbound.web`) | O `payerDocument` não é um CPF nem um CNPJ com dígitos verificadores corretos (`PAY-07`). O valor não é ecoado, gravado nem registrado em log |
| `payment.card_required` | `INVALID_INPUT` | `400` | `CardRequiredException` (`payments.application.usecase`) | O provedor deste ambiente cobra por esse `method` com um cartão cifrado, e a compra, nova, veio sem `card` (`PAY-08`). Nada foi gravado nem cobrado |
| `payment.invalid_card` | `INVALID_INPUT` | `400` | Borda HTTP de pagamentos (`payments.adapter.inbound.web`) | O `card` não traz um cartão com a forma de um cifrado, ou o `holderName` não é um nome: só letras, espaço, apóstrofo, ponto, hífen e `&`, sem dígitos (`PAY-08`). A resposta não diz qual dos dois nem repete valor algum: o que veio pode ser um cartão em claro. Acima do tamanho do contrato, a resposta é `request.validation_failed` |
| `payment.card_authentication_required` | `INVALID_INPUT` | `400` | `CardAuthenticationRequiredException` (`payments.application.usecase`) | O `method` só é cobrado depois de o banco autenticar o portador do cartão (`DEBIT_CARD`, `PAY-09`), e a compra, nova, veio sem `card.authenticationId` ou com um texto que não é o identificador de uma autenticação. O cliente autentica de novo. Nada foi gravado nem cobrado, e o que veio não é repetido. Acima do tamanho do contrato, a resposta é `request.validation_failed` |
| `payment.unexpected_field` | `INVALID_INPUT` | `400` | Borda HTTP de pagamentos (`payments.adapter.inbound.web`) | O corpo tem um campo que a contratação não aceita, como o número, a validade ou o código de um cartão, um `card` numa compra por Pix, um `authenticationId` numa por crédito ou outro dado do pagador (`GOV-19`). O campo não é nomeado, gravado nem registrado em log. Campos de preço (`amount`, `amountCents`, `price`, `currency`, `periodDays`) são a exceção: são ignorados, porque vale o catálogo |
| `payment.invalid_cursor` | `INVALID_INPUT` | `400` | Borda HTTP de pagamentos (`payments.adapter.inbound.web`) | O `cursor` não é um que a API emitiu para o histórico de pagamentos desta organização: malformado, editado, de outra lista ou de outra organização (FR-API-04, `PAY-10`). O valor não é ecoado |
| `payment.not_found` | `NOT_FOUND` | `404` | `PaymentNotFoundException` (`payments.application.usecase`) | A organização da rota não tem esse pagamento. A mesma resposta para um pagamento de outra organização e para um identificador malformado |
| `payment.idempotency_key_reused` | `CONFLICT` | `409` | `PaymentKeyReusedException` (`payments.application.usecase`) | A `Idempotency-Key` já iniciou outra contratação da organização, com outro plano ou método. Nada foi cobrado |
| `payment.in_progress` | `CONFLICT` | `409` | `PaymentInProgressException` (`payments.application.usecase`) | A organização tem uma cobrança que ainda pode ser paga ou que pode já ter sido: uma aberta por outro método, ou uma que o provedor anunciou e pela qual ainda não respondeu (ADR-007, seção 5). Nada foi cobrado por este pedido. O cliente lê o histórico: havendo uma cobrança aberta, mostra-a com o prazo dela (`expiresAt`); não havendo, pede para tentar de novo em instantes |
| `payment.plan_already_in_force` | `CONFLICT` | `409` | `PaidPlanInForceException` (`payments.application.usecase`) | A organização tem um período pago vigente, e não há contratação antecipada (FR-PAY-09). Nada foi cobrado por este pedido. O período pode ter acabado de começar: se havia uma cobrança aberta por outro método, ela foi consultada e estava paga |
| `payment.method_unavailable` | `RULE_VIOLATION` | `422` | `PaymentMethodUnavailableException` (`payments.application.usecase`) | O `method` existe no produto, mas o provedor deste ambiente não cobra por ele: com o PagBank, `DEBIT_CARD` enquanto estiver desligado (`PAY-09`, `GOV-22`). Ao abrir a autenticação de um cartão, nenhum meio oferecido exige uma. Nada foi gravado nem cobrado, e uma cobrança aberta não foi consultada. Uma compra que já existe por esse meio continua a ser respondida |
| `payment.purchases_unavailable` | `DEPENDENCY_UNAVAILABLE` | `503` | `PurchasesUnavailableException` (`payments.application.usecase`) | O ambiente foi iniciado sem provedor de pagamento, que é o padrão. Esta requisição não gravou nem cobrou nada; o resto da plataforma funciona. Vale também para uma chave já usada: sem provedor, a API não procura a cobrança anterior |
| `payment.card_authentication_unavailable` | `DEPENDENCY_UNAVAILABLE` | `503` | `CardAuthenticationUnavailableException` (`payments.application.usecase`) | O provedor não abriu a autenticação de um cartão, ou respondeu algo que não é uma (`PAY-09`). Nada foi gravado nem cobrado; pedir outra é seguro, e os outros meios continuam |
| `payment.result_not_stored` | `DEPENDENCY_UNAVAILABLE` | `503` | `ChargeResultNotStoredException` (`payments.application.usecase`) | A cobrança foi pedida ao provedor e não se confirmou que o resultado ficou gravado. A cobrança pode existir, e a resposta diz isso; o pagamento fica em aberto e bloqueia outro. Repetir com a mesma `Idempotency-Key` mostra o pagamento, sem nova cobrança |
| `payment.purchase_not_decided` | `DEPENDENCY_UNAVAILABLE` | `503` | `PurchaseNotDecidedException` (`payments.application.usecase`) | O provedor foi consultado sobre a cobrança aberta por outro método e, depois disso, a compra não pôde ser decidida. Nada foi cobrado por este pedido, mas aquela cobrança pode ter mudado, inclusive ativado o PRO, e a compra nova pode ter ficado guardada, sem cobrança; por isso a resposta não é a geral, que diz que nada foi alterado. Repetir com a mesma `Idempotency-Key` é seguro |
| `audit.invalid_filter` | `INVALID_INPUT` | `400` | Borda HTTP da auditoria (`audit.adapter.inbound.web`) | Um filtro da trilha não está nos formatos fechados que a trilha grava (ação, tipo de recurso, identificador de recurso), ou o período não é de instantes ISO-8601, do ano 1 ao 9999, com o fim depois do início (`AUD-03`, D6). O valor não é ecoado |
| `audit.invalid_cursor` | `INVALID_INPUT` | `400` | Borda HTTP da auditoria (`audit.adapter.inbound.web`) | O `cursor` não é um que a API emitiu para a trilha desta organização com estes filtros: malformado, editado, de outros filtros ou de outra organização (FR-API-04, `AUD-03`). O valor não é ecoado |

`organization.invalid_name`, `organization.invalid_slug` e `organization.slug_unavailable` são
observáveis em HTTP desde o provisionamento (`ORG-02`, `POST /app/api/v1/organizations`). Os códigos
de membros (`organization.member_not_found`, `organization.last_owner`,
`organization.membership_already_revoked`, `organization.membership_changed_concurrently`,
`organization.invalid_member_role`, `organization.invalid_member_cursor`) e
`identity.invalid_identifier` são observáveis nas rotas de administração de membros (`ACC-02`).
Os códigos `invitation.*` são observáveis nas rotas de convites (`ACC-03`).
`organization.membership_already_exists` é observável no aceite (`ACC-04`).
`organization.invalid_status_transition` existe no domínio; a suspensão (`ORG-04`) não tem rota HTTP,
e a repetição de uma suspensão ou reativação é recusada pelo procedimento do banco com o SQLSTATE
`NXO03` ([runbook](../operations/runbooks/organization-suspension.md)). `organization.slug_unavailable` revela
que algum slug está em uso, e nada mais; a sondagem sistemática é tratada pela limitação de taxa
(`SEC-02`). Uma violação de qualquer outra constraint de `tenants` não é conflito: é defeito e
responde `500` (seção 3).

`tenant.invalid_identifier` descreve apenas a **forma** do identificador. Um identificador bem
formado de uma organização que não existe, ou à qual o chamador não pertence, responde `404`
`tenant.not_found` (regra da seção 3): a diferença entre "não existe" e "não é sua" nunca é
revelada. Os quatro códigos `tenant.*` são produzidos pelo resolvedor de tenant (`ISO-06`,
[resolução do tenant](../architecture/TENANT_ACCESS_RESOLUTION.md)). São observáveis em produção
nas rotas de membros (`ACC-02`), as primeiras rotas tenant-scoped de uma capacidade de negócio;
`tenant.service_principal_not_linked` segue provado por uma rota de teste. Nas rotas de integração,
um token sem vínculo ativo com a organização da rota recebe `404 tenant.not_found` e uma organização
suspensa `403 tenant.suspended`, como para pessoas (`IAM-05`); são observáveis em produção nas
quatro leituras `GET` de projetos e tarefas da API de integração (`API-07`).

## 5. Extensão `details`

Lista de campos ou parâmetros rejeitados:

```json
"details": [
  { "field": "name", "code": "NotBlank", "message": "must not be blank" },
  { "code": "ConsistentPeriod", "message": "end must be after start" }
]
```

| Membro | Regra |
|---|---|
| `field` | Caminho da propriedade ou nome do parâmetro. Ausente quando a violação é da requisição como um todo |
| `code` | Nome da regra violada, estável o suficiente para o cliente traduzir |
| `message` | Explicação legível da regra |

O **valor rejeitado nunca é devolvido**: repeti-lo copiaria para a resposta, e para todo sistema
que a armazena, o que o chamador enviou, inclusive uma senha ou um número de cartão.

Há duas origens de `message`, tratadas de forma diferente:

| Origem | `code` | `message` |
|---|---|---|
| Restrição de validação reprovada | Nome da restrição (`NotBlank`, `Size`) | Texto escrito por quem declarou a restrição; publicado como está |
| Falha de conversão (o texto enviado não cabe no tipo do campo ou do parâmetro) | `typeMismatch` | Sempre `has an invalid format`. A mensagem do framework cita o valor enviado e os tipos Java, e nunca é publicada |

A tradução das exceções de Bean Validation está implementada e coberta por teste
(`GlobalProblemHandlerValidationTest`) e é usada pelos corpos de requisição validados com `@Valid`:
criação e alteração de organização, projeto e tarefa, convite e aceite de convite e troca de papel
de membro. O starter de validação é dependência da aplicação.

## 6. Correlation ID

| Aspecto | Regra |
|---|---|
| Cabeçalho | `X-Correlation-Id`, na requisição (opcional) e em **toda** resposta, inclusive as de sucesso |
| Valor de entrada aceito | 8 a 64 caracteres de `A-Z a-z 0-9 . _ -`, começando por letra ou dígito |
| Valor de entrada recusado | Substituído em silêncio por um UUID gerado. A requisição nunca é recusada por isso |
| Log | Chave `correlationId` no contexto de log durante a requisição; removida ao final |
| Erros renderizados pelo container | O identificador da requisição original é preservado |

O cabeçalho de entrada é escrito pelo chamador e acaba em linhas de log e em corpos de resposta;
por isso é tratado como entrada não confiável. O alfabeto restrito impede quebra de linha de log,
de string JSON e de cabeçalho HTTP. Um identificador fornecido pelo cliente é **chave de busca, não
identidade**: não é garantidamente único e não prova quem enviou a requisição.

## 7. Limites conhecidos

- **Recusas anteriores à aplicação saem sempre em JSON.** O que o container recusa ao ler a
  requisição (cabeçalhos acima de 8 KB, `%2F` ou caractere proibido no caminho, linha ilegível) é
  respondido pelo relatório de erro do container (`ContainerProblemReportValve`), com este contrato,
  `X-Correlation-Id` e os cabeçalhos de segurança, mas sem página, mesmo para quem navega. Nenhum
  link do produto leva a um endereço assim.
- **`401` sem `WWW-Authenticate` fora da API de integração.** As rotas negadas por padrão, os
  endpoints operacionais e a superfície do navegador (`/app/**`, sessão por cookie criada pelo login
  OIDC) não oferecem esquema de autenticação HTTP e respondem `401` sem desafio. A RFC 9110 pede um
  desafio em todo `401`; o desvio continua em aberto, agora que a superfície do navegador existe, e
  não tem item próprio no checklist.
- **Metadados de recurso protegido (RFC 9728) não publicados.** O desafio não anuncia
  `resource_metadata` e `/.well-known/oauth-protected-resource` cai na negação padrão (`401`).
  Publicar o documento, com URL de configuração e nunca derivada do cabeçalho `Host`, é item do
  checklist (`SEC-05`).
- **Resposta já iniciada** (`API-06`). Se a falha ocorrer depois que a resposta começou a ser
  enviada, o documento de erro não é escrito (seria colado ao corpo parcial, um JSON ilegível que
  pareceria completo). A falha é registrada no log como `500`, com o correlation id, e devolvida ao
  container, que fecha a conexão sem terminar o corpo, então o cliente percebe o truncamento. Antes
  da correção o documento de erro era anexado ao corpo parcial (reproduzido em teste). Um cliente
  que desconecta no meio da resposta não recebe nada, não é registrado como erro e não conta como
  `5xx` na métrica HTTP (`ResponseInterruptionIntegrationTest`, com socket real).
- **Sem `Retry-After` no `503`.** Não há base medida para sugerir um intervalo.
- **Documento ainda não servido em `/problems/<slug>`.** O contrato OpenAPI (`API-03`, concluído)
  é versionado no repositório e não é servido ([contrato OpenAPI](OPENAPI.md), seção 3), e nenhuma
  rota da aplicação responde em `/problems/<slug>`: a referência segue apenas como identificador
  estável do tipo de problema (seção 1).

## 8. Onde está no código

| Responsabilidade | Local |
|---|---|
| Vocabulário sem HTTP (`ErrorCode`, `ErrorCategory`, `NexusException`) | `shared/domain/error` |
| Catálogo (`ProblemType`, `PlatformError`) e fábrica do documento (`ProblemDetailFactory`) | `bootstrap/error` |
| Classificação de toda exceção (`GlobalProblemHandler`) | `bootstrap/error` |
| Exceções lançadas por filtros, antes dos controllers (`ProblemTranslationFilter`) | `bootstrap/error` |
| Erros informados pelo container por `sendError` (`ContainerErrorController`) | `bootstrap/error` |
| Recusas do container antes da aplicação (`ContainerProblemReportValve`) | `bootstrap/error` |
| Formato da resposta, JSON ou página (`ProblemRepresentation`, `BrowserNavigation`) | `bootstrap/error` |
| Método e caminho que o cliente enviou, também quando o container monta o erro num segundo dispatch (`OriginalRequest`) | `bootstrap/error` |
| Cabeçalhos de segurança de uma recusa anterior às cadeias (`ApiResponseHeaders`) | `bootstrap/web` |
| Páginas de erro lidas do build da interface (`ErrorPage`, `ErrorPages`) | `bootstrap/web` |
| Correlation ID (regras e filtro) | `bootstrap/observability` |
| Ponte entre o Spring Security e o handler global, e desafios fixos (`BearerChallenge`) | `bootstrap/security` |
| Falha do login do navegador traduzida para o contrato (`BrowserLoginFailureHandler`, `BrowserLoginFailedException`) | `bootstrap/security`, `bootstrap/error` |

Ordem dos filtros que sustenta o contrato: `CorrelationIdFilter` (primeiro) → filtro de observação
HTTP do Spring Boot → `ProblemTranslationFilter` → cadeia do Spring Security → demais filtros. O
filtro de tradução fica depois do de correlação para que a entrada de log tenha o identificador, e
antes da segurança para que uma falha dela (chaves do provedor de identidade inacessíveis) seja
respondida e registrada uma única vez, pela aplicação, e não pelo container.

Testes que provam cada regra:

| Regra | Teste |
|---|---|
| Tabelas das seções 2 e 3 iguais ao código | `ProblemCatalogTest` |
| A conexão com o banco cortada antes e depois de o `COMMIT` ser aplicado, em cada alteração da API do navegador: a mesma resposta, e nenhuma duplicação que não esteja na tabela | `UnknownWriteOutcomeHttpIntegrationTest` |
| O que prova um rollback e o que é dúvida, inclusive o banco que fica mudo | `TransactionOutcomeIntegrationTest` |
| Contrato completo em toda origem de erro, sobre HTTP real | `ProblemDetailsIntegrationTest` |
| `instance` reduzido; `about:blank` com `type` e `title` | `ProblemDetailFactoryTest` |
| `details`, falha de conversão e status `5xx` do framework preservado | `GlobalProblemHandlerValidationTest` |
| Desafios fixos e recusa mantida quando nada é renderizado | `ProblemSecurityBridgesTest` |
| O log conta o método do cliente, e a contagem de problemas existe desde a subida | `ProblemLoggerTest` |
| O que o filtro de tradução assume e o que deixa para o container | `ProblemTranslationFilterTest`, `ContainerErrorControllerTest` |
| Provedor de identidade fora do ar: `503`, sem desafio, um único log | `IdentityProviderOutageIntegrationTest` |
| Requisição que o container recusa sozinho não revela o servidor; as recusas do firewall e do limite de corpo levam os cabeçalhos de segurança | `ContainerLevelRejectionIntegrationTest`, `RequestBodyLimitHttpIntegrationTest` |
| Quem pede documento e quem pede JSON, a página de cada recusa e o que ela nunca contém | `BrowserNavigationTest`, `ProblemRepresentationTest`, `ErrorPagesTest`, `ErrorPageNegotiationIntegrationTest` |
| Login recusado (`auth.login_failed`) em cada forma de retorno inválido; CSRF ausente (`auth.csrf_rejected`) | `BrowserLoginIntegrationTest`, `CrossSiteRequestExposureIntegrationTest` |
| Falha de login por provedor inacessível × recusa | `BrowserLoginFailureHandlerTest` |
