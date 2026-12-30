# Runbook: diagnóstico de autenticação (`401`, `403`, `503`)

> **Summary (EN):** How to tell why a request to the integration API was refused. The response
> never explains a rejected token: missing credential is `auth.authentication_required` with
> `WWW-Authenticate: Bearer`; every rejected token is `auth.invalid_token` with
> `Bearer error="invalid_token"`; a token that could not be verified is `503`
> `platform.dependency_unavailable` with no challenge. At the default log level a `401` leaves
> **no log entry**, so the correlation id finds nothing; the reason is obtained by decoding the
> token claims locally or by temporarily raising two log levels. A valid token without the scope of the
> operation, or on an operation the API does not declare, is `403` `auth.access_denied` with
> `Bearer error="insufficient_scope"`; the smoke test proves it. The `401` and `503` cases below were
> injected and observed on 2026-12-20, the `403` and `404` ones on 2026-12-30.

Contrato: [catálogo de erros](../../api/ERROR_CATALOG.md), seções 3 e 6. Queda do provedor de
identidade: [Keycloak indisponível](keycloak-unavailable.md).

## Sintoma

Um cliente da API de integração (`/api/v1/**`) recebe `401`, `403` ou `503` e informa o
`correlationId` do corpo da resposta (igual ao cabeçalho `X-Correlation-Id`).

## Impacto

Limitado ao chamador afetado, exceto no `503`: ele indica que a aplicação não conseguiu obter as
chaves do provedor de identidade e atinge todo token cuja chave não esteja em cache.

## Diagnóstico

### 1. Ler a resposta

```bash
curl -sS -i -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/smoke
```

Resposta observada para um token com assinatura adulterada:

```http
HTTP/1.1 401
X-Correlation-Id: aa32336c-3f1a-4ff6-8fbc-1be99e9c9374
WWW-Authenticate: Bearer error="invalid_token"
Content-Type: application/problem+json

{"detail":"The access token is malformed, expired or not valid for this API.","instance":"/api/v1/smoke","status":401,"title":"Authentication required","type":"/problems/unauthenticated","code":"auth.invalid_token","correlationId":"aa32336c-3f1a-4ff6-8fbc-1be99e9c9374"}
```

### 2. Classificar por status, `code` e desafio

As linhas de `401` e `503` foram observadas na aplicação em execução em 2026-12-20; as de `403` e `404`,
em 2026-12-30, e `scripts/smoke-test.sh` também as exige.

| Status | `code` | `WWW-Authenticate` | Situações que produziram esta resposta |
|---|---|---|---|
| `401` | `auth.authentication_required` | `Bearer` | Sem cabeçalho `Authorization`; `Authorization: Basic ...`; token enviado em `?access_token=` (a query string não é aceita como credencial) |
| `401` | `auth.invalid_token` | `Bearer error="invalid_token"` | `Authorization: Bearer ` sem token; texto que não é JWT; assinatura adulterada; chave desconhecida; token de outro realm; audiência sem `nexus-api`; emissor diferente do configurado; token expirado |
| `401` | `auth.authentication_required` | ausente | Requisição **fora** de `/api/v1/**` (`/console`, `/actuator/env`, `/actuator/health/db`, `/app/api/v1/...`), **mesmo com token válido**: essas superfícies não aceitam bearer token |
| `503` | `platform.dependency_unavailable` | ausente | A aplicação não conseguiu buscar as chaves do provedor de identidade |
| `403` | `auth.access_denied` | `Bearer error="insufficient_scope"` | Token **aceito**, sem o scope da operação, ou operação que a API não declara (`/api/v1/smoke`, usada nestes exemplos, é uma delas) |
| `404` | `tenant.not_found` | ausente | Token **aceito**, com o scope da rota, de um client sem vínculo ativo com a organização pedida ([vínculo de service principal](service-principal-link.md)) |

A API de integração só declara a leitura de projetos e de tarefas, cada rota com um scope
([API de integração](../../architecture/INTEGRATION_API.md)). As páginas da interface, como `/`, são
públicas e respondem `200` com ou sem token. As recusas depois da autenticação estão em
[problemas de autorização](authorization-problems.md).

### 3. Procurar o `correlationId` no log

```bash
docker compose logs --no-log-prefix --since 15m app | grep -c '"correlationId":"<correlation-id>"'
```

Resultado por status, no nível de log padrão (`401` e `503` observados em 2026-12-20; `403` e `404`,
em 2026-12-30):

| Status | Linhas encontradas | Conteúdo |
|---|---|---|
| `401` | **0** | Nada. A entrada do `401` é emitida em `DEBUG`, desligado por padrão |
| `403` (sem o scope, ou operação não declarada) | 1 | `WARN` `HTTP problem status=403 code=auth.access_denied method=GET route=-` |
| `404` (sem vínculo com a organização) | 1 | `INFO` `HTTP problem status=404 code=tenant.not_found method=GET route=` e o padrão da rota |
| `503` | 1 | `ERROR` com stack trace; a última linha `Caused by` diz por que as chaves não vieram ([Keycloak indisponível](keycloak-unavailable.md), seção Diagnóstico) |

Portanto: **para um `401`, o log padrão não diz nada**. Ausência de linha não é sinal de que a
requisição não chegou. Siga para o item 4 ou 5.

### 4. Decodificar as claims do token (sem alterar o ambiente)

O token é uma credencial: decodifique localmente, nunca em site de terceiros, e não cole o token
em ticket, chat ou log. O comando abaixo imprime só cabeçalho e claims escolhidas (requer
`python3`):

```bash
printf '%s' "$TOKEN" | python3 -c '
import sys, base64, json
head, payload = sys.stdin.read().strip().split(".")[:2]
dec = lambda s: json.loads(base64.urlsafe_b64decode(s + "=" * (-len(s) % 4)))
h, p = dec(head), dec(payload)
print(json.dumps({"kid": h.get("kid"), "alg": h.get("alg"),
                  **{k: p.get(k) for k in ("iss", "aud", "azp", "scope", "iat", "exp")}}, indent=1))'
date +%s
```

Claims de um token aceito, como observadas em 2026-12-20. Hoje o realm emite `aud` só com `nexus-api` e,
quando o client os pede, os scopes em `scope` (conferido pelo smoke test):

```json
{
 "kid": "Zb-Jl9dOb3NsAxTy03xQ04H9BWYUXXVuXb8k4pqqcYg",
 "alg": "RS256",
 "iss": "http://localhost:8081/realms/nexus",
 "aud": ["nexus-api", "account"],
 "azp": "nexus-integration-sample",
 "iat": 1797770995,
 "exp": 1797771295
}
```

Compare com o que a aplicação exige:

| Claim | Valor exigido | Onde está definido | Observado quando diverge |
|---|---|---|---|
| `iss` | Igual a `NEXUS_OIDC_ISSUER_URI` da aplicação (`http://localhost:8081/realms/nexus` no Compose) | [`compose.yaml`](../../../compose.yaml) | Token do realm `master` (`iss` `.../realms/master`): `401` |
| `aud` | Contém `nexus-api` | `application.yaml` (fixo) | Token com `aud` `account` apenas: `401` |
| `exp` | No futuro, com tolerância de cerca de 60 s | Padrão do Spring Security | Aceito 55 s depois de `exp`; recusado 65 s depois |
| `kid` | Presente nas chaves publicadas pelo realm | Keycloak | `kid` desconhecido: `401` |
| `scope` | Contém o scope da operação: `projects:read` ou `tasks:read` | `IntegrationRouteCatalog` | Sem ele: `403` `auth.access_denied` |

Chaves que o realm publica agora (identificadores públicos; requer `jq`):

```bash
curl -sS http://localhost:8081/realms/nexus/protocol/openid-connect/certs \
  | jq -c '[.keys[] | select(.use == "sig") | .kid]'
```

Se o `kid` do token não está na lista, o token foi emitido por outra instância: no ambiente local,
**todo reinício do Keycloak troca as chaves** e invalida os tokens anteriores.

O emissor não depende de como o token foi pedido: um token solicitado por
`http://127.0.0.1:8081` trouxe `iss` `http://localhost:8081/realms/nexus` e foi aceito
(`KC_HOSTNAME` fixo no Compose).

### 5. Obter o motivo exato no log (reinicia a aplicação)

Quando as claims não explicam a recusa, eleve temporariamente dois níveis de log. Não existe
endpoint para mudar nível em execução: é preciso recriar o container da aplicação, o que
**descarta as chaves em cache e as conexões do pool**. Não faça isso durante uma queda do
Keycloak.

Crie o arquivo de override **fora do repositório**, para não ser versionado por engano:

```bash
cat > /tmp/nexus-auth-debug.yaml <<'EOF'
services:
  app:
    environment:
      LOGGING_LEVEL_COM_GUILHERMEDOSANTOSS_NEXUS_BOOTSTRAP_ERROR: DEBUG
      LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY_OAUTH2: TRACE
EOF
docker compose -f compose.yaml -f /tmp/nexus-auth-debug.yaml up --detach --build --wait app
```

Repita a requisição com um identificador escolhido, para achar as linhas com facilidade (8 a 64
caracteres de letras, dígitos, `.`, `_` e `-`):

```bash
curl -sS -i -H "X-Correlation-Id: diag-token-check-01" -H "Authorization: Bearer $TOKEN" \
  http://127.0.0.1:8080/api/v1/smoke
docker compose logs --no-log-prefix --since 5m app | grep '"correlationId":"diag-token-check-01"' \
  | jq -r '[.log.level, (.log.logger | split(".") | last), .message, (.error.message // "")] | @tsv'
```

Mensagens observadas para cada falha injetada:

| Falha injetada | Linha que revela o motivo |
|---|---|
| Sem token | `TRACE BearerTokenAuthenticationFilter  Did not process request since did not find bearer token` |
| Texto que não é JWT | `TRACE NimbusJwtDecoder  Failed to parse token` — `Invalid JWT serialization: Missing dot delimiter(s)` |
| Assinatura adulterada | `TRACE NimbusJwtDecoder  Failed to process JWT` — `Signed JWT rejected: Invalid signature` |
| Chave desconhecida (token assinado por chave própria, ou emitido antes de um reinício do Keycloak) | `Signed JWT rejected: Another algorithm expected, or no matching key(s) found` |
| Token de outro realm (`master`) | A mesma mensagem de chave desconhecida: a assinatura é verificada antes do emissor |
| Audiência sem `nexus-api` | `DEBUG JwtClaimValidator  The aud claim is not valid` |
| Emissor diferente do configurado | `DEBUG JwtClaimValidator  The iss claim is not valid` |
| Token aceito | `DEBUG JwtAuthenticationProvider  Authenticated token` |

Em todos os casos de recusa há também
`DEBUG ProblemLogger  HTTP problem status=401 code=auth.invalid_token method=GET route=-`.

As linhas `TRACE` trazem stack trace. Nos logs capturados com esses níveis **não apareceu
material de token**: cabeçalho, payload e assinatura de cinco tokens usados foram procurados no
log e não foram encontrados. Ainda assim, trate esse log como sensível e não deixe o override
ativo.

Desfazer (obrigatório ao terminar):

```bash
docker compose up --detach --build --wait
rm /tmp/nexus-auth-debug.yaml
```

## Causas prováveis

| Causa | Evidência |
|---|---|
| Cliente não envia o cabeçalho, ou usa outro esquema | `auth.authentication_required` com `WWW-Authenticate: Bearer` |
| Token expirado | `exp` menor que `date +%s` menos 60 |
| Keycloak local reiniciado depois da emissão | `kid` do token fora da lista publicada |
| Client sem o mapper de audiência `nexus-api` | `aud` sem `nexus-api` |
| Aplicação e Keycloak com emissores diferentes (porta ou host alterado em um só lado) | `iss` diferente de `NEXUS_OIDC_ISSUER_URI` |
| Token usado na superfície errada | `401` sem `WWW-Authenticate` fora de `/api/v1/**` |
| Token pedido sem o scope da operação, ou operação que a API não declara | `403` `auth.access_denied`; `scope` ausente nas claims |
| Provedor de identidade fora do ar ou URL de chaves errada | `503`, log `ERROR` |

## Recuperação

| Causa | Ação |
|---|---|
| Token expirado ou emitido antes de um reinício do Keycloak | Pedir token novo (comando em [Keycloak indisponível](keycloak-unavailable.md), seção Verificação) |
| Audiência ausente | Usar o client `nexus-integration-sample`, que tem o mapper, ou adicionar o mapper `nexus-api` ao client em [`infra/keycloak/realm/nexus-realm.json`](../../../infra/keycloak/realm/nexus-realm.json) |
| Emissor divergente | Conferir `KEYCLOAK_PORT` no `.env` e recriar os containers com `docker compose up --detach --build --wait`, para que aplicação e Keycloak usem o mesmo valor |
| Scope ausente | Pedir o token de novo com o parâmetro `scope` (`projects:read`, `tasks:read`). Um scope que o client não recebeu é recusado pelo provedor com `400 invalid_scope` |
| `503` | [Keycloak indisponível](keycloak-unavailable.md) |

## Verificação

A requisição a `/api/v1/smoke` passa a responder `403` com `code` `auth.access_denied`: o token foi
aceito e a operação não existe. A requisição real do cliente responde `200`. `scripts/smoke-test.sh`
termina com `smoke test passed`.

## Prevenção

- Clientes devem decidir pelo `code`, renovar o token em `auth.invalid_token` e apenas repetir em
  `platform.dependency_unavailable`.
- Não deixar o override de log ativo: o nível `TRACE` multiplica o volume de log por requisição.
- A métrica `nexus_http_problems_total` conta as recusas por `status` e `code`, e o alerta
  `NexusAuthenticationFailures` dispara com muitas recusas de token ou de login
  ([observabilidade](../OBSERVABILITY.md)).

## Validação em runtime

O registro abaixo é o daquela data. Desde então, o token aceito em `/api/v1/smoke`, que respondia
`404`, responde `403 auth.access_denied` (`IAM-03`), e `/` passou a ser uma página pública (`WEB-01`).

Executado em 2026-12-20, entre 12:50 e 12:58 UTC, no Compose local (imagem construída do commit
`79603d2`, Keycloak 26.8.3). Onde o texto mostra `--build`, a execução usou `--no-build` sobre
imagem construída antes, porque o build neste sandbox exige argumentos de proxy.

| Caso | Como foi injetado | Resposta observada |
|---|---|---|
| Sem token | Requisição sem `Authorization` | `401` `auth.authentication_required`, `Bearer` |
| Esquema `Basic` | `Authorization: Basic ...` | `401` `auth.authentication_required`, `Bearer` |
| Token na query string | `?access_token=<token válido>` | `401` `auth.authentication_required`, `Bearer` |
| Bearer vazio | `Authorization: Bearer ` | `401` `auth.invalid_token` |
| Malformado | `Authorization: Bearer not-a-jwt` | `401` `auth.invalid_token` |
| Assinatura adulterada | Token real com sufixo acrescentado | `401` `auth.invalid_token` |
| Chave não confiável | JWT assinado com chave RSA descartável (`openssl`), emissor e audiência corretos | `401` `auth.invalid_token` |
| Chave rotacionada | Token emitido antes de reiniciar o Keycloak | `401` `auth.invalid_token` |
| Outro realm | Token de administração do realm `master` | `401` `auth.invalid_token` |
| Audiência errada | Client temporário sem mapper de audiência, criado pela API de administração do Keycloak (em memória; desapareceu no reinício seguinte) | `401` `auth.invalid_token` |
| Emissor errado | Aplicação recriada com `NEXUS_OIDC_ISSUER_URI` diferente, por override fora do repositório | `401` `auth.invalid_token` |
| Expirado | Token real envelhecido: sondado 1 s antes de `exp` e 25, 55 e 65 s depois | `404` (aceito) nas três primeiras; `401` `auth.invalid_token` aos 65 s |
| Provedor fora do ar | Keycloak parado e aplicação reiniciada | `503` `platform.dependency_unavailable`, sem desafio |
| Token válido fora de `/api/v1/**` | `/`, `/actuator/env`, `/actuator/health/db`, `/app/api/v1/organizations` | `401` `auth.authentication_required`, sem desafio |

Acrescentado em 2026-12-30, com o Keycloak real e os clients de laboratório do realm:

| Caso | Como foi injetado | Resposta observada | Log |
|---|---|---|---|
| Sem o scope da operação | Token aceito em `/api/v1/smoke` | `403` `auth.access_denied`, `Bearer error="insufficient_scope"` | 1 linha `WARN`, `route=-` |
| Client sem vínculo | Token com `projects:read` na rota de projetos de uma organização | `404` `tenant.not_found` | 1 linha `INFO`, com o padrão da rota |
| Página fora da API, sem sessão | `/console` | `401` `auth.authentication_required` | Nenhuma linha |

Override de log: aplicado em 6,0 s e desfeito em 6,2 s (tempo de `up --wait` para recriar a
aplicação).

Achado registrado, não corrigido: **no nível padrão, um `401` não deixa nenhuma entrada de log**
(0 linhas para o `correlationId` do `401`; 1 linha para o de um `404`). O `correlationId` que o
cliente informa só é útil para `403`, demais `4xx` e `5xx`.

## Não validado em runtime

- A mensagem de log de um token **expirado** com o override ativo: a expiração foi observada pela
  resposta HTTP, sem o override.
- Autenticação por sessão do BFF (`/app/api/v1`), CSRF e logout: entregues no `IAM-02` e
  validados contra o Keycloak real pelo smoke test; o diagnóstico de falha de login do navegador
  (`auth.login_failed`, `auth.csrf_rejected`) ainda não foi exercitado como runbook (`OBS-06`).
- Vínculo do service principal com o tenant (`IAM-05`): tem runbook próprio,
  [vínculo de service principal](service-principal-link.md).
- Relógios dessincronizados entre aplicação e Keycloak (os dois containers usam o relógio do
  mesmo host).
- Qualquer ambiente que não seja o Compose local.
