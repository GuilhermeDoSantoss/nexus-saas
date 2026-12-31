package com.guilhermedosantoss.nexus.bootstrap.openapi;

/**
 * A descrição geral do contrato (API-03): as regras de que um cliente precisa antes de ler qualquer
 * rota. Fica aqui, ao lado da configuração que as aplica ao documento.
 */
final class ApiDescription {

  static final String TEXT =
      """
      API REST do Nexus SaaS para a aplicação web, servida pelo BFF na mesma origem, e API de \
      integração para sistemas parceiros. Plataforma B2B multi-tenant de organizações, equipes, \
      projetos e tarefas.

      ## Autenticação e sessão
      O navegador inicia o login em `GET /oauth2/authorization/keycloak` (OIDC com PKCE). O \
      retorno cria a sessão no servidor, no cookie `NEXUS_SESSION` (`HttpOnly`, `Secure`, \
      `SameSite=Lax`); nenhum token chega ao JavaScript. A sessão expira após 30 minutos sem uso \
      ou 8 horas desde o login (`401 auth.session_expired`). `POST /app/logout`, com o \
      cabeçalho CSRF, encerra a sessão local e responde `204`. Um token bearer não abre sessão \
      nesta API.

      ## CSRF
      Toda alteração (`POST`, `PUT`, `PATCH`, `DELETE`) envia no cabeçalho `X-XSRF-TOKEN` o \
      valor do cookie `XSRF-TOKEN`. Sem ele: `403 auth.csrf_rejected`.

      ## Organização da rota
      Toda rota com `{tenantId}` é resolvida contra a membership ativa da pessoa antes de \
      executar: sem membership, `404 tenant.not_found` (a organização não existe para quem \
      pergunta); organização suspensa, `403 tenant.suspended`. O papel vem dessa membership, \
      nunca do cliente, e é conferido a cada requisição. Não existe "trocar de organização": \
      duas abas em duas organizações não interferem uma na outra.

      ## Autorização
      Papéis OWNER, ADMIN, MANAGER, MEMBER e VIEWER, decididos pelo servidor (deny-by-default). \
      Um recurso que o papel não pode ver responde `404` igual a um inexistente; uma ação que o \
      papel não pode fazer responde `403 authorization.permission_denied`.

      ## Paginação
      Listas por cursor: `limit` de 1 a 100 (padrão 50) e o `cursor` opaco devolvido em \
      `nextCursor`, que é `null` na última página. Um cursor só vale para a mesma lista, \
      organização e filtros; caso contrário, `400 <recurso>.invalid_cursor`.

      ## Concorrência otimista
      Leituras de recursos versionados devolvem `ETag`. Alterações exigem `If-Match` com essa \
      tag: sem ele ou com `*`, `428 request.precondition_required`; tag que não é a atual, `412 \
      <recurso>.version_mismatch`, sem nada gravado. A resposta traz o novo `ETag`.

      ## Idempotência
      `POST /app/api/v1/organizations` exige `Idempotency-Key`: a repetição com a mesma chave e o \
      mesmo corpo devolve o mesmo `201` sem criar nada; a mesma chave com outro corpo é `409 \
      provisioning.idempotency_key_reused`.

      ## Resultado desconhecido
      Uma alteração respondida com `500 platform.outcome_unknown`, ou que fica sem resposta, pode \
      ter sido gravada: o servidor executou o pedido e não recebeu do banco a confirmação. Não \
      repita às cegas; leia o estado atual e decida. A repetição é segura nas rotas com \
      `Idempotency-Key`, com a mesma chave, e nas que exigem `If-Match`, com a mesma tag: se a \
      primeira valeu, a segunda é recusada com `412`. Em membros, participantes e convites, o \
      estado atual recusa a segunda ou a torna sem efeito. Só criar um projeto ou uma tarefa não \
      tem proteção nenhuma, e repetir pode criar outro. Já um `503 \
      platform.dependency_unavailable` significa que nada foi alterado.

      ## Erros
      Todo erro é `application/problem+json` (RFC 9457) com `code` estável e `correlationId` \
      (também no cabeçalho `X-Correlation-Id`). Trate `code`, não o texto. Nenhuma resposta de \
      erro repete valores enviados nem revela dados internos.

      ## Cache
      Respostas com dados da organização trazem `Cache-Control: no-store`.

      ## API de integração (`/api/v1`)
      Para sistemas parceiros, sem sessão nem CSRF: token bearer obtido do provedor de identidade \
      pelo fluxo Client Credentials. Cada rota exige exatamente um scope (`projects:read` ou \
      `tasks:read`); qualquer outra rota ou método é `403 auth.access_denied`. A organização da \
      rota precisa ser a vinculada ao client pelo operador, conferida no banco a cada \
      requisição: sem vínculo, vínculo revogado ou outra organização, `404 tenant.not_found`; \
      organização suspensa, `403 tenant.suspended`. Nenhum claim do token escolhe a \
      organização. Só leitura: a integração lê a organização inteira, com os mesmos corpos, \
      cursores e filtros da API do navegador.
      """;

  private ApiDescription() {}
}
