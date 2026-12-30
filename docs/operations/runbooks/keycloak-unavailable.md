# Runbook: Keycloak indisponível

> **Summary (EN):** What happens when the identity provider is down, hung or restarted, and how to
> recover. The backend stays ready (readiness does not include Keycloak). Tokens signed with a key
> the application already holds keep being accepted; a token with an unknown key id is refused with
> `401` and never makes a request wait for Keycloak. Only when the application holds no usable key
> (cold start during the outage) are tokens answered with `503` `platform.dependency_unavailable`.
> The application contacts Keycloak at most once every 30 s, each attempt bounded to 5 s, and
> recovers by itself within 30 s of Keycloak's return. In the local environment every Keycloak
> start generates new signing keys, so tokens issued before a restart stop being accepted. Every
> step below was executed on 2026-12-20. In the records of that date an accepted token shows as `404`;
> since `IAM-03` the same request answers `403` `auth.access_denied`.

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

Observado com o Keycloak parado (`docker compose stop keycloak`). As linhas marcadas com **SEC-06**
mudaram com os limites na busca de chaves e foram observadas de novo com a imagem corrigida
(seção Validação em runtime):

| O que | Comportamento observado |
|---|---|
| `/actuator/health`, `/liveness`, `/readiness` | `200`, `UP`. O Keycloak não faz parte da readiness |
| Requisição sem token em `/api/v1/**` | `401` `auth.authentication_required`, `WWW-Authenticate: Bearer` (não depende do Keycloak) |
| Token que não é um JWT | `401` `auth.invalid_token` (recusado antes de qualquer consulta de chave) |
| Token válido, chave de assinatura **já em cache** na aplicação | Aceito normalmente: `403 auth.access_denied` em `/api/v1/smoke`, que não é uma operação da API (em 2026-12-20, antes do `IAM-03`, a resposta era `404`) |
| Token cujo `kid` a aplicação não conhece (**SEC-06**) | `401` `auth.invalid_token` em poucos milissegundos. A aplicação não espera pelo Keycloak: tenta buscar as chaves no máximo uma vez a cada 30 s, e essa tentativa dura no máximo 5 s (2 s de conexão e 3 s de leitura) |
| Qualquer JWT bem formado, aplicação **reiniciada durante a queda** (sem chave em cache) | `503` `platform.dependency_unavailable`, inclusive para um token válido. Uma única tentativa de busca a cada 30 s; as demais requisições recebem `503` em milissegundos (**SEC-06**) |
| Queda mais longa que 1 h com chaves em cache (**SEC-06**, não observado em runtime) | As chaves deixam de ser usadas depois de 1 h sem confirmação do Keycloak (`maximum-staleness`); a partir daí todo token recebe `503` |
| Emissão de token | Indisponível: `curl: (7) Failed to connect to localhost port 8081` |

Consequência prática: durante a queda, quem já tem token continua operando até o token expirar
(300 s no realm de desenvolvimento, mais a tolerância descrita em
[diagnóstico de autenticação](authentication-diagnosis.md)); ninguém obtém token novo. Reiniciar a
aplicação durante a queda piora o quadro: ela perde as chaves em cache e passa a responder `503`
a todo token.

Login de navegador (BFF): com o Keycloak fora, ninguém entra. Se o provedor cair no meio de um login, o
retorno responde `503` `platform.dependency_unavailable`, com a página "Não foi possível concluir a
entrada". Quem já tem sessão continua trabalhando: as requisições não consultam o Keycloak
([sessão do navegador](../../security/BROWSER_SESSION.md)). Observado em 2026-12-30 (seção Validação
em runtime).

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

Campos da entrada observada com a imagem corrigida (a entrada completa tem um stack trace de 105
linhas):

```text
level:        ERROR
logger:       com.guilhermedosantoss.nexus.bootstrap.error.ProblemLogger
message:      HTTP problem status=503 code=platform.dependency_unavailable method=GET route=-
correlationId: 3f39a7a7-f7d2-4954-a788-4cf20c335325
error.type:   org.springframework.security.authentication.AuthenticationServiceException
error.message: An error occurred while attempting to decode the Jwt: Identity provider key set
              unavailable: the previous attempt failed less than the minimum refresh interval ago
```

A mensagem descreve só o tipo de falha. O texto que o Keycloak devolve (corpo de erro, página de
proxy) nunca entra no log.

5. A última linha `Caused by` do stack trace diz qual é a falha (requer `jq` no host):

```bash
docker compose logs --no-log-prefix --since 15m app | grep '"correlationId":"<correlation-id>"' \
  | jq -r 'select(.error.stack_trace != null) | .error.stack_trace' | grep -E '^Caused by'
```

Todas as causas têm a forma `Caused by: com.nimbusds.jose.RemoteKeySourceException: Identity
provider key set unavailable: <motivo>`:

| Motivo observado | Falha injetada |
|---|---|
| `could not resolve the identity provider host` | Container do Keycloak parado: o nome do serviço deixa de resolver na rede do Compose |
| `the identity provider did not answer within the timeout` | Keycloak travado (container pausado). A requisição que fez a tentativa esperou 3,06 s; as seguintes, milissegundos |
| `no key set at the configured location (HTTP 404 or 410)` | Keycloak no ar, mas `NEXUS_OIDC_JWK_SET_URI` aponta para um realm que não existe |
| `the previous attempt failed less than the minimum refresh interval ago` | Qualquer uma das anteriores, nas requisições seguintes à tentativa falha: a aplicação não contatou o Keycloak. Procure a causa na primeira entrada da sequência |

Com chaves em cache, uma tentativa falha não gera `503`: gera uma entrada `WARN` do logger
`BoundedKeySetSource` (`Identity provider key set refresh failed; keeping keys fetched <n> s ago:
...`), e os tokens continuam sendo verificados com as chaves em mãos.

## Causas prováveis

| Causa | Como confirmar |
|---|---|
| Container parado manualmente (`docker compose stop`) | `docker compose ps --all` mostra `exited`. A política `unless-stopped` **não** o religa |
| Processo do Keycloak encerrado (falha, falta de memória) | `docker inspect nexus-saas-keycloak-1 --format '{{.RestartCount}}'` maior que zero. O Docker religa sozinho |
| Processo travado | `STATE` `paused`, ou `running` com o `curl` do item 2 em timeout |
| URL das chaves errada na aplicação | Motivo `no key set at the configured location` no log; o Keycloak responde normalmente no host |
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
estiver fora isso elimina as chaves em cache (seção Impacto). Depois que o Keycloak volta, a
aplicação busca as chaves sozinha na primeira requisição após o intervalo mínimo de 30 s contado
da última tentativa falha: em 2026-12-20, o token voltou a ser aceito 21 s depois de o Keycloak ficar
`healthy`, sem reiniciar a aplicação.

Depois de qualquer reinício do Keycloak local, **todos os tokens emitidos antes deixam de valer**:
o realm de desenvolvimento usa armazenamento em memória (`KC_DB: dev-mem` em
[`compose.yaml`](../../../compose.yaml)) e gera chaves de assinatura novas a cada início. Os
clientes precisam pedir um token novo. A aplicação busca o novo conjunto de chaves sozinha, na
primeira requisição que trouxer um `kid` desconhecido, desde que a última busca tenha ocorrido há
mais de 30 s; caso contrário, o token novo recebe `401` até completar esse intervalo. As chaves
também são relidas a cada 5 minutos (`time-to-live`).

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

`HTTP 403` significa token aceito: o comando pede um token sem scope, e `/api/v1/smoke` não é uma
operação da API. `401` ou `503` significam que a recuperação não terminou.

## Prevenção

- Não usar `docker compose stop keycloak` para "liberar memória" com clientes ativos: a política
  de reinício não o traz de volta.
- Clientes devem tratar `503` como "repetir depois" e **não** descartar o token; é para isso que a
  resposta não traz `WWW-Authenticate`.
- Não há alerta dedicado a este `503`. A métrica `nexus_http_problems_total` o conta por `status` e
  `code`, e `NexusServerErrors` dispara quando as respostas `5xx`, de qualquer causa, passam de 5% por
  cinco minutos ([observabilidade](../OBSERVABILITY.md)).

## Validação em runtime

O registro abaixo é o daquela data: onde ele mostra `404` para um token aceito, a resposta de hoje é
`403 auth.access_denied`.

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

As linhas "Keycloak travado" e "URL das chaves errada" acima descrevem a imagem **anterior** a
`SEC-06`; foram mantidas como registro do defeito. Comportamentos que essa validação encontrou,
corrigidos em `SEC-06`:

- **Uma consulta ao Keycloak por requisição com `kid` desconhecido.** Dez requisições seguidas
  com um token assinado por uma chave desconhecida geraram dez `GET` ao endpoint de chaves. Com o
  Keycloak travado, cada uma dessas requisições segurava uma thread por 30 s.
- **Durante a queda, qualquer chamador produzia `503` e log `ERROR` com stack trace**: bastava
  enviar um JWT bem formado com `kid` desconhecido, sem credencial válida.
- **O corpo da resposta do Keycloak era copiado para o log.**

### Revalidação com os limites na busca de chaves (`SEC-06`)

Executado em 2026-12-20, entre 21:39 e 21:50 UTC, no mesmo ambiente, com a imagem construída a
partir do branch de `SEC-06` (classes `BoundedKeySetSource` e `HttpKeySetFetcher` conferidas no
jar). O primeiro cenário foi executado também com a imagem anterior, logo antes da troca.

| Falha injetada | Como | Imagem anterior | Imagem corrigida |
|---|---|---|---|
| Keycloak travado, chaves em cache, `kid` forjado | `docker compose pause keycloak`; JWT com `kid` aleatório | 2 requisições: `503` em 30,05 s e 30,04 s (60,2 s no total) | 10 requisições: `401` `auth.invalid_token` entre 3,8 e 5,5 ms (0,31 s no total); token válido `404` em 9,7 ms |
| O mesmo, depois do intervalo mínimo | 35 s de espera; 5 `kid` forjados | — | 1ª requisição: `401` em 3,01 s (a única tentativa, encerrada pelo timeout de leitura); as 4 seguintes em cerca de 3 ms. Log: um `WARN` `keeping keys fetched 49 s ago` |
| Keycloak parado, aplicação reiniciada | `docker compose stop keycloak`; `docker compose restart app` | — | Token válido: `503` em 48 ms, depois em 6 a 7 ms. Motivo: `could not resolve the identity provider host`. Readiness `200` |
| Keycloak travado antes da primeira busca | `docker compose restart app`; `docker compose pause keycloak` | — | Token válido: `503` em 3,06 s, depois em 7 a 10 ms. Motivo: `did not answer within the timeout` |
| URL das chaves errada | Arquivo de override do Compose fora do repositório, apontando para um realm inexistente | `503`; o log continha o corpo `{"error":"Realm does not exist"}` (validação de 12:49 a 12:56 UTC, acima) | `503` em 64 ms; motivo `no key set at the configured location (HTTP 404 or 410)`; **0** linhas de log com o corpo do Keycloak |
| Recuperação sem reiniciar a aplicação | Keycloak de volta (`up --wait`), token novo, uma requisição a cada 5 s | — | `503` até +15 s; `404` em +21 s |
| Ambiente após a revalidação | `scripts/smoke-test.sh` | — | `smoke test passed` |

### Login de navegador com o Keycloak parado

Executado em 2026-12-30, com Chromium e o Keycloak do Compose. O container foi parado depois de o
Keycloak aceitar a senha e antes de o navegador voltar à aplicação.

| Situação | Observado |
|---|---|
| Retorno do login com o provedor parado | `503`, página HTML "Não foi possível concluir a entrada"; no log, `ERROR HTTP problem status=503 code=platform.dependency_unavailable method=GET` |
| Novo clique em "Entrar" | A aplicação responde `302` para o Keycloak, porque não o consulta antes de redirecionar: é o navegador que não consegue abrir o endereço |
| Sessão que já estava aberta | `GET /app/api/v1/organizations` continua `200` durante a queda e depois dela |
| Keycloak de volta | Pronto em cerca de 10 s, sem ação sobre a aplicação |

## Não validado em runtime

- Queda mais longa que 1 h (`maximum-staleness`): o fim do uso das chaves em cache foi provado
  apenas por teste unitário (`BoundedKeySetSourceTest`), não em runtime.
- Carga concorrente real contra o Keycloak travado. Os testes de integração provam uma única
  tentativa para quatro chamadores simultâneos; não houve teste de carga.
- Keycloak com armazenamento persistente (chaves estáveis entre reinícios), Keycloak dedicado ou
  gerenciado, e qualquer ambiente que não seja o Compose local.
- Encerramento do Keycloak pelo limite de memória do container.
- A máquina de referência de 4 GB (`FND-10`) e arm64.
