#!/usr/bin/env bash
# Demonstração em laboratório da proteção contra abuso HTTP (SEC-02, ADR-019), contra o ambiente do
# Compose em execução, com os limites de produção de application.yaml e o provedor de identidade
# real: cabeçalhos de segurança em toda superfície, o limite do corpo da requisição (413) e os
# limites de frequência (429 com Retry-After) por pessoa, por service principal, por endereço do
# cliente, para chamadores anônimos, para inícios de entrada e para a criação de organizações.
#
# Cada rajada vai em um ritmo controlado (curl --rate), escolhido para só o limite em teste poder
# recusar: a de uma pessoa, com 60 requisições por segundo, fica abaixo do limite por endereço (100
# por segundo), então todo 429 que ela recebe vem do limite da própria pessoa (20 por segundo depois
# de uma rajada de 300). Sem o controle do ritmo, o limite por endereço, contado primeiro, recusaria
# antes, e a verificação passaria pelo motivo errado (achado pela métrica de recusas por limite,
# OBS-02).
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/http-abuse-protection-demo.sh
#
# Rode este por último, ou espere um minuto antes de outro laboratório: ele gasta de propósito os
# limites de entrada e de anônimos do endereço desta máquina, que se recuperam em um minuto.
#
# Evidência, com rótulo na saída: HTTP, o que a aplicação respondeu. Os dados são sintéticos (Ana e
# Bruno, criados no realm local para esta execução e apagados no fim, e o cliente de integração de
# exemplo). Nada secreto é impresso: nem cookie, nem token, nem senha. O script sai com 1 se alguma
# verificação falhar.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
REALM_URL="http://localhost:${NEXUS_KEYCLOAK_PORT:-8081}/realms/nexus"
jars=$(mktemp -d)
trap 'remove_laboratory_identities; rm -rf "$jars"' EXIT
failures=0

check() { # check <rótulo> <esperado> <recebido>
  if [ "$2" = "$3" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

browser() { # browser <pessoa> <args do curl...>: cookies por pessoa, sem seguir redirecionamentos
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <pessoa> <usuário>
  local authorization page action callback
  authorization=$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")
  page=$(browser "$1" "$authorization")
  action=$(printf '%s' "$page" | tr -d '\n' \
    | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
  callback=$(browser "$1" -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
    "$action")
  browser "$1" -o /dev/null "$callback"
}

header_of() { # header_of <cabeçalho> <args do curl...>: o valor de um cabeçalho da resposta
  local name=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -o /dev/null -D - "$@" | tr -d '\r' \
    | awk -v n="$(printf '%s' "$name" | tr 'A-Z' 'a-z')" -F': ' 'tolower($1) == n { print $2 }'
}

flood() { # flood <quantidade> <paralelismo> <args do curl...>: imprime "<n200> <n429> <outros>"
  local count=$1 parallel=$2
  shift 2
  seq "$count" | xargs -P "$parallel" -I{} curl -sS --noproxy '*' --max-time 30 -o /dev/null \
    -w '%{http_code}\n' "$@" > "$jars/flood"
  counts
}

paced() { # paced <quantidade> <por segundo> <url> <args do curl...>: um curl, uma requisição após a
  # outra em uma conexão reaproveitada, iniciadas no ritmo informado; imprime "<n200> <n429>
  # <outros>". Em sequência de propósito: o curl ignora --rate junto com --parallel.
  local count=$1 rate=$2 url=$3
  shift 3
  curl -sS --noproxy '*' --max-time 120 --rate "$rate/s" \
    -o /dev/null -w '%{http_code}\n' "$@" "$url?n=[1-$count]" > "$jars/flood"
  counts
}

counts() {
  printf '%s %s %s' "$(grep -c '^200$' "$jars/flood" || true)" \
    "$(grep -c '^429$' "$jars/flood" || true)" \
    "$(grep -vc '^200$\|^429$' "$jars/flood" || true)"
}

token_for() { # token_for <scope>: um token de Client Credentials do cliente de exemplo
  curl -sS --noproxy '*' --max-time 10 \
    --data-urlencode "grant_type=client_credentials" \
    --data-urlencode "client_id=nexus-integration-sample" \
    --data-urlencode "client_secret=$NEXUS_M2M_CLIENT_SECRET" \
    --data-urlencode "scope=$1" \
    "$REALM_URL/protocol/openid-connect/token" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

echo "== HTTP  security headers of a JSON API on every surface"
for path in /actuator/health /api/v1/organizations /app/api/v1/session /index.html; do
  check "HTTP  $path Content-Security-Policy" \
    "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'" \
    "$(header_of Content-Security-Policy "$APP$path")"
  check "HTTP  $path Referrer-Policy" no-referrer "$(header_of Referrer-Policy "$APP$path")"
  check "HTTP  $path Cross-Origin-Resource-Policy" same-origin \
    "$(header_of Cross-Origin-Resource-Policy "$APP$path")"
done

echo "== HTTP  a body above 64 KB is refused before authentication"
head -c 70000 /dev/zero | tr '\0' 'x' > "$jars/large-body"
large=$(curl -sS --noproxy '*' --max-time 15 -w ' %{http_code}' -X POST \
  -H "Content-Type: application/json" --data-binary @"$jars/large-body" \
  "$APP/app/api/v1/organizations")
check "HTTP  413 for an anonymous caller (not 401)" 413 "${large##* }"
check "HTTP  problem code" request.body_too_large \
  "$(printf '%s' "${large% *}" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p')"

create_organization() { # create_organization <pessoa>: imprime "<status> <Retry-After, se houver>"
  browser "$1" -o /dev/null -D - -X POST "$APP/app/api/v1/organizations" \
    -H "X-XSRF-TOKEN: $(awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1")" \
    -H "Content-Type: application/json" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"Limite\",\"slug\":\"limite-$(od -An -N6 -tx1 /dev/urandom | tr -d ' ')\"}" \
    | tr -d '\r' | awk 'NR == 1 { status = $2 } tolower($1) == "retry-after:" { wait = $2 } END { print status, wait }'
}

create_laboratory_identities ana bruno
sign_in ana "$(username_of ana)"
sign_in bruno "$(username_of bruno)"

echo "== HTTP  a person creates five organizations at once, then one every six minutes"
created=0
for _ in 1 2 3 4 5; do
  read -r status _ <<< "$(create_organization ana)"
  if [ "$status" = 201 ]; then created=$((created + 1)); fi
done
check "HTTP  Ana's first five organizations are created" 5 "$created"
read -r status wait <<< "$(create_organization ana)"
check "HTTP  the sixth is refused" 429 "$status"
# Um crédito leva 360 s; os segundos que os cinco primeiros levaram já estão descontados.
check "HTTP  Retry-After is the wait for one token, about six minutes" true \
  "$([ "${wait:-0}" -gt 330 ] && [ "${wait:-0}" -le 360 ] && echo true || echo false)"
read -r status _ <<< "$(create_organization bruno)"
check "HTTP  Bruno still creates his" 201 "$status"
check "HTTP  Ana keeps using the product" 200 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/organizations")"

echo "== HTTP  a person is limited by identity: Ana floods, Bruno is unaffected"
cp "$jars/ana" "$jars/ana-flood"
# 600 requisições a 60 por segundo: abaixo do limite por endereço e acima dos 20 por segundo da
# pessoa.
read -r admitted refused other <<< "$(paced 600 60 "$APP/app/api/v1/session" -b "$jars/ana-flood")"
check "HTTP  Ana's flood: some refused with 429 (by her own limit)" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
check "HTTP  Ana's flood: at least the burst (300) admitted" true \
  "$([ "$admitted" -ge 300 ] && echo true || echo false)"
check "HTTP  Ana's flood: nothing but 200 or 429" 0 "$other"
echo "      (600 requests at 60/s: $admitted admitted, $refused refused)"
# Os cabeçalhos conferidos são os de uma requisição recusada: uma sondagem depois da rajada pode
# encontrar o balde cheio de novo (20 créditos por segundo) e não provar nada, então as requisições
# saem uma atrás da outra, sem ritmo, até uma ser recusada (no máximo 40). Antes deste laço, as duas
# verificações abaixo eram puladas sempre que a sondagem chegava depois da recuperação, o que
# escondia a garantia em vez de falhar.
refusal=""
for _ in $(seq 40); do
  answer=$(curl -sS --noproxy '*' --max-time 15 -D - -b "$jars/ana-flood" "$APP/app/api/v1/session" \
    | tr -d '\r')
  if printf '%s' "$answer" | grep -q '^HTTP/1.1 429'; then
    refusal=$answer
    break
  fi
done
check "HTTP  a refusal was observed for the header checks" true \
  "$([ -n "$refusal" ] && echo true || echo false)"
check "HTTP  the refusal says how long to wait" true \
  "$(printf '%s' "$refusal" | grep -qi '^retry-after: [1-9]' && echo true || echo false)"
check "HTTP  and carries the problem code" true \
  "$(printf '%s' "$refusal" | grep -q '"code":"request.rate_limited"' && echo true || echo false)"
check "HTTP  Bruno, in the same instant, is admitted" 200 \
  "$(browser bruno -o /dev/null -w '%{http_code}' "$APP/app/api/v1/session")"
sleep 2
check "HTTP  Ana is admitted again after the wait" 200 \
  "$(curl -sS --noproxy '*' --max-time 15 -o /dev/null -w '%{http_code}' -b "$jars/ana-flood" "$APP/app/api/v1/session")"

echo "== HTTP  a service principal is limited by identity"
token=$(token_for projects:read)
# 1.200 requisições a 90 por segundo: abaixo do limite por endereço (100/s), acima dos 50/s do
# cliente.
read -r admitted refused other <<< "$(paced 1200 90 \
  "$APP/api/v1/organizations/$(cat /proc/sys/kernel/random/uuid)/projects" \
  -H "Authorization: Bearer $token")"
check "HTTP  the client's flood: some refused with 429 (by its own limit)" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
echo "      (1200 requests at 90/s: $refused refused; the others answered by the API, here 404 for an unlinked organization)"

echo "== HTTP  anonymous callers are limited per address"
# 150 requisições a 50 por segundo: bem abaixo do limite por endereço, acima dos 2/s de anônimos
# depois das 60 primeiras.
read -r admitted refused other <<< "$(paced 150 50 "$APP/actuator/health/liveness")"
check "HTTP  probe flood from one address: some refused with 429 (anonymous limit)" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
echo "      (150 requests at 50/s: $admitted admitted, $refused refused)"

echo "== HTTP  starts of a sign-in are limited per address, and a refused start creates no session"
# Cada início também conta no limite de anônimos, que a rajada de sondagem acima esvaziou; esperar
# ele se recuperar (60, a 2 por segundo) deixa o limite de entrada (30) como o único que pode
# recusar.
sleep 35
# Os cabeçalhos guardados são os do próprio início recusado: conferir uma requisição posterior
# disputaria com a recuperação do limite.
refused_start=""
for _ in $(seq 40); do
  curl -sS --noproxy '*' --max-time 15 -o /dev/null -D "$jars/start" "$APP/oauth2/authorization/keycloak"
  if head -1 "$jars/start" | grep -q ' 429'; then
    refused_start=$(tr -d '\r' < "$jars/start")
    break
  fi
done
check "HTTP  40 starts in a row: one refused with 429" true \
  "$([ -n "$refused_start" ] && echo true || echo false)"
check "HTTP  the refused start sets no cookie (no session created)" 0 \
  "$(printf '%s\n' "$refused_start" | grep -ci '^set-cookie:' || true)"

echo "== HTTP  forged tokens are charged to the address before their signature is checked"
read -r admitted refused other <<< "$(flood 1500 100 -H "Authorization: Bearer forged" \
  "$APP/api/v1/organizations/$(cat /proc/sys/kernel/random/uuid)/projects")"
check "HTTP  forged-token flood: some refused with 429 instead of 401" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
echo "      (1500 requests: $refused refused before validation, $other refused as invalid tokens)"

echo "== HTTP  the application stays healthy"
sleep 2
check "HTTP  readiness from the orchestrator's side" healthy \
  "$(docker inspect --format '{{.State.Health.Status}}' "$(docker compose ps -q app)")"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
