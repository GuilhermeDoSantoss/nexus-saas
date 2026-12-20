# Runbook: Keycloak indisponível

> **Summary (EN):** What happens when the identity provider is down, hung or restarted, and how to
> recover. The backend stays ready (readiness does not include Keycloak). Tokens whose signing key
> is already cached keep being accepted; a token that forces a key fetch is answered with `503`
> `platform.dependency_unavailable`, without `WWW-Authenticate`, and one `ERROR` log entry carrying
> the correlation id. In the local environment every Keycloak start generates new signing keys, so
> tokens issued before a restart stop being accepted. Every step below was executed on 2026-12-20.

Contrato de erro citado aqui: [catálogo de erros](../../api/ERROR_CATALOG.md), seção 3.
Para decidir entre `401`, `403` e `503` em uma requisição isolada, use
[diagnóstico de autenticação](authentication-diagnosis.md).

## Sintoma

- Clientes da API de integração (`/api/v1/**`) recebem `503` com `code`
  `platform.dependency_unavailable` e **sem** cabeçalho `WWW-Authenticate`.
- Não é possível obter token: o endpoint de token não responde ou recusa a conexão.
- `docker compose ps --all` mostra `nexus-saas-keycloak-1` como `exited`, `paused`, `restarting`
  ou `unhealthy`.
- No log da aplicação aparece `HTTP problem status=503 code=platform.dependency_unavailable`.

## Impacto

Observado com o Keycloak parado (`docker compose stop keycloak`):

| O que | Comportamento observado |
|---|---|
| `/actuator/health`, `/liveness`, `/readiness` | `200`, `UP`. O Keycloak não faz parte da readiness |
| Requisição sem token em `/api/v1/**` | `401` `auth.authentication_required`, `WWW-Authenticate: Bearer` (não depende do Keycloak) |
| Token que não é um JWT | `401` `auth.invalid_token` (recusado antes de qualquer consulta de chave) |
| Token válido, chave de assinatura **já em cache** na aplicação | Aceito normalmente (`404 request.route_not_found`, porque ainda não há rota de negócio) |
| Token cujo `kid` a aplicação não conhece | `503` `platform.dependency_unavailable`, sem `WWW-Authenticate` |
| Qualquer JWT bem formado, aplicação **reiniciada durante a queda** (sem chave em cache) | `503` `platform.dependency_unavailable`, inclusive para um token válido |
| Emissão de token | Indisponível: `curl: (7) Failed to connect to localhost port 8081` |

Consequência prática: durante a queda, quem já tem token continua operando até o token expirar
(300 s no realm de desenvolvimento, mais a tolerância descrita em
[diagnóstico de autenticação](authentication-diagnosis.md)); ninguém obtém token novo. Reiniciar a
aplicação durante a queda piora o quadro: ela perde as chaves em cache e passa a responder `503`
a todo token.

O login de navegador (BFF) ainda não existe; o efeito sobre ele não pôde ser observado.

## Diagnóstico

1. Estado dos containers:

```bash
docker compose ps --all
```

Saída observada com o Keycloak parado:

```text
NAME                    STATE     STATUS
nexus-saas-app-1        running   Up 31 minutes (healthy)
nexus-saas-keycloak-1   exited    Exited (143) Less than a second ago
nexus-saas-postgres-1   running   Up About a minute (healthy)
```

2. O Keycloak responde no host?

```bash
curl -sS --max-time 8 -o /dev/null -w 'http_code=%{http_code}\n' \
  http://localhost:8081/realms/nexus/.well-known/openid-configuration
```

| Resultado observado | Significado |
|---|---|
| `http_code=200` | Keycloak no ar |
| `curl: (7) Failed to connect ... Couldn't connect to server` | Container parado |
| `curl: (28) Operation timed out after 8002 milliseconds` | Processo travado (container pausado): a porta aceita a conexão e nada responde |

3. A aplicação continua pronta? (Deve continuar; se não estiver, o problema é outro: veja
   [falha de readiness](readiness-failure.md).)

```bash
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
```

4. Entrada de log do `503`. Use o `correlationId` do corpo da resposta ou do cabeçalho
   `X-Correlation-Id`:

```bash
docker compose logs --no-log-prefix --since 15m app | grep '"correlationId":"<correlation-id>"'
```

Campos da entrada observada (a entrada completa tem um stack trace de 132 linhas):

```text
level:        ERROR
logger:       com.guilhermedosantoss.nexus.bootstrap.error.ProblemLogger
message:      HTTP problem status=503 code=platform.dependency_unavailable method=GET route=-
correlationId: 54f2559d-d2c6-4bf3-8958-ee8a0f87a5a3
error.type:   org.springframework.security.authentication.AuthenticationServiceException
error.message: An error occurred while attempting to decode the Jwt: I/O error on GET request for
              "http://keycloak:8080/realms/nexus/protocol/openid-connect/certs": keycloak
```

5. A última linha `Caused by` do stack trace diz qual é a falha (requer `jq` no host):

```bash
docker compose logs --no-log-prefix --since 15m app | grep '"correlationId":"<correlation-id>"' \
  | jq -r 'select(.error.stack_trace != null) | .error.stack_trace' | grep -E '^Caused by'
```

| Última causa observada | Falha injetada |
|---|---|
| `java.net.UnknownHostException: keycloak` | Container do Keycloak parado: o nome do serviço deixa de resolver na rede do Compose |
| `java.net.SocketTimeoutException: Read timed out` | Keycloak travado (container pausado). A requisição do cliente esperou **30 s** antes do `503` |
| `HttpClientErrorException$NotFound: 404 Not Found on GET request for ".../realms/does-not-exist/..."` | Keycloak no ar, mas `NEXUS_OIDC_JWK_SET_URI` aponta para um caminho que não existe |

## Causas prováveis

| Causa | Como confirmar |
|---|---|
| Container parado manualmente (`docker compose stop`) | `docker compose ps --all` mostra `exited`. A política `unless-stopped` **não** o religa |
| Processo do Keycloak encerrado (falha, falta de memória) | `docker inspect nexus-saas-keycloak-1 --format '{{.RestartCount}}'` maior que zero. O Docker religa sozinho |
| Processo travado | `STATE` `paused`, ou `running` com o `curl` do item 2 em timeout |
| URL das chaves errada na aplicação | Causa `404 Not Found` no log; o Keycloak responde normalmente no host |
| Limite de memória do container (768 MiB) | Não observado nesta validação; risco `R-05` do [checklist](../../PROJECT_CHECKLIST.md) |

## Recuperação

Container parado:

```bash
docker compose up --detach --build --wait
```

Container pausado:

```bash
docker compose unpause keycloak
```

Processo encerrado: nenhuma ação. O Docker reinicia o container; acompanhe com
`docker compose ps --all` até `healthy`.

Não reinicie a aplicação como parte da recuperação: não é necessário, e enquanto o Keycloak
estiver fora isso elimina as chaves em cache (seção Impacto).

Depois de qualquer reinício do Keycloak local, **todos os tokens emitidos antes deixam de valer**:
o realm de desenvolvimento usa armazenamento em memória (`KC_DB: dev-mem` em
[`compose.yaml`](../../../compose.yaml)) e gera chaves de assinatura novas a cada início. Os
clientes precisam pedir um token novo. A aplicação busca o novo conjunto de chaves sozinha, na
primeira requisição que trouxer um `kid` desconhecido.

## Verificação

```bash
docker compose ps --all
scripts/smoke-test.sh
```

O smoke test cobre o fluxo completo (descoberta do realm, emissão de token por client credentials
e aceitação do token pela API). Resultado esperado: `smoke test passed`.

Para conferir apenas o fluxo de token, sem imprimir o token:

```bash
set -a; . ./.env; set +a
TOKEN=$(curl -sS --max-time 10 \
  --data-urlencode "grant_type=client_credentials" \
  --data-urlencode "client_id=nexus-integration-sample" \
  --data-urlencode "client_secret=$NEXUS_M2M_CLIENT_SECRET" \
  "http://localhost:${KEYCLOAK_PORT:-8081}/realms/nexus/protocol/openid-connect/token" \
  | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')
curl -sS -o /dev/null -w 'HTTP %{http_code}\n' -H "Authorization: Bearer $TOKEN" \
  http://127.0.0.1:8080/api/v1/smoke
```

`HTTP 404` significa token aceito (ainda não existe rota de negócio). `401` ou `503` significam
que a recuperação não terminou.

## Prevenção

- Não usar `docker compose stop keycloak` para "liberar memória" com clientes ativos: a política
  de reinício não o traz de volta.
- Clientes devem tratar `503` como "repetir depois" e **não** descartar o token; é para isso que a
  resposta não traz `WWW-Authenticate`.
- Alerta sobre taxa de `503` com `code` `platform.dependency_unavailable` depende das métricas e
  do pipeline de telemetria, que ainda não existem (`OBS-02`, `OBS-03`).

## Validação em runtime

Executado em 2026-12-20, entre 12:49 e 12:56 UTC, no ambiente local do Compose (imagem da
aplicação construída a partir do commit `79603d2`, Keycloak 26.8.3, Docker 29.9.3, Compose v5.7.1,
x86_64, sandbox de nuvem). O comando documentado é `docker compose up --detach --build --wait`;
aqui ele foi executado com `--no-build`, sobre uma imagem construída antes, porque o build neste
sandbox exige argumentos de proxy que o `compose.yaml` não carrega.

| Falha injetada | Como | Observado | Recuperação e tempo medido |
|---|---|---|---|
| Keycloak parado, aplicação com chave em cache | `docker compose stop keycloak` | Health `200`/`UP`; sem token `401`; token válido `404` (aceito); token com `kid` desconhecido `503`; endpoint de token `curl: (7)` | `docker compose up --detach --no-build --wait`: retornou em 10,8 s com os três containers `healthy` |
| Keycloak parado, aplicação reiniciada | `docker compose restart app` durante a queda | Aplicação subiu e ficou pronta em 3,2 s; token válido passou a receber `503`; token malformado `401` | Mesmo comando acima |
| Token anterior ao reinício | Token emitido antes da parada, usado depois da recuperação | `401` `auth.invalid_token`: o `kid` do token não existe mais no conjunto de chaves publicado | Pedir token novo: aceito (`404`) |
| Processo encerrado | `docker compose exec -T keycloak bash -c 'kill 1'` | `RestartCount` foi de 0 para 1 | Sem ação: `healthy` 12,0 s depois |
| Chave antiga ainda em cache | Token da instância anterior, usado logo após o reinício automático | Aceito (`404`) enquanto a aplicação não atualizou as chaves; `401` depois que um token novo a fez atualizar | — |
| Keycloak travado | `docker compose pause keycloak` | Token com chave em cache: `404` em 8 ms. Token com `kid` desconhecido: `503` após **30,04 s**, causa `Read timed out`. Health `200` | `docker compose unpause keycloak`: descoberta respondeu `200` em 0,1 s. O container apareceu `unhealthy` logo após o `unpause` e voltou a `healthy` no healthcheck seguinte (cerca de 10 s) |
| URL das chaves errada | Override temporário de `NEXUS_OIDC_JWK_SET_URI`, fora do repositório | `503`, causa `404 Not Found`; a mensagem do log inclui o corpo devolvido pelo Keycloak (`{"error":"Realm does not exist"}`) | `docker compose up --detach --no-build --wait` sem o override: 6,2 s |

Comportamentos observados que merecem atenção (registrados como achados, não corrigidos):

- **Uma consulta ao Keycloak por requisição com `kid` desconhecido.** Dez requisições seguidas
  com um token assinado por uma chave desconhecida geraram dez `GET` ao endpoint de chaves
  (contados no log com nível `DEBUG`). Não há limite de frequência visível. Com o Keycloak
  travado, cada uma dessas requisições segura uma thread por 30 s.
- **Durante a queda, qualquer chamador produz `503` e log `ERROR` com stack trace**: basta enviar
  um JWT bem formado com `kid` desconhecido, sem credencial válida.

## Não validado em runtime

- Por quanto tempo a aplicação mantém as chaves em cache sem nenhuma requisição com `kid`
  desconhecido. Um token dura 300 s; não foi feita uma queda mais longa que isso.
- Esgotamento de threads da aplicação com muitas requisições simultâneas presas nos 30 s.
- Efeito sobre o login de navegador (BFF) e sobre sessões: a capacidade ainda não existe.
- Keycloak com armazenamento persistente (chaves estáveis entre reinícios), Keycloak dedicado ou
  gerenciado, e qualquer ambiente que não seja o Compose local.
- Encerramento do Keycloak pelo limite de memória do container.
- A máquina de referência de 4 GB (`FND-10`) e arm64.
