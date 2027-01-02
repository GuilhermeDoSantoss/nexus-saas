#!/usr/bin/env bash
# Campanha adversarial contra o ambiente do Compose em execução (SEC-03): ataques de caixa-preta ao
# provedor de identidade, à API de integração, à sessão do navegador, ao isolamento entre
# organizações, ao tratamento da entrada e ao transporte HTTP, cada um com o desfecho seguro que
# precisa ter. Confere também o endurecimento do realm (L3) e a decisão sobre os metadados de
# recurso protegido (SEC-05). Os achados que ela trouxe, com a classificação e a correção de cada
# um, estão em docs/security/ADVERSARIAL_CAMPAIGN.md; cada verificação leva o identificador (ADV-nn)
# usado lá.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/adversarial-campaign.sh
#
# O que ela altera: cria organizações e projetos para três pessoas sintéticas (ana, bruno, carla) e
# um usuário que ela bloqueia de propósito, todos criados no realm local para esta execução e
# apagados no fim. Para isso, e para ler as configurações do realm, precisa do administrador do
# Keycloak que está no .env. Rode só em ambiente de laboratório.
#
# Evidência, identificada na saída: HTTP, o que a aplicação ou o provedor de identidade respondeu.
# Nada secreto é impresso: nem cookie, token, senha ou segredo de cliente. O status de saída é 1 se
# alguma verificação falhar.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
KEYCLOAK="http://localhost:${KEYCLOAK_PORT:-8081}"
REALM_URL="$KEYCLOAK/realms/nexus"
CALLBACK="http://localhost:${NEXUS_HTTP_PORT:-8080}/login/oauth2/code/keycloak"
work=$(mktemp -d)
probe_user_id=""
admin_token=""
failures=0

cleanup() {
  if [ -n "$probe_user_id" ] && [ -n "$admin_token" ]; then
    curl -sS --noproxy '*' --max-time 10 -o /dev/null -X DELETE \
      -H "Authorization: Bearer $admin_token" "$KEYCLOAK/admin/realms/nexus/users/$probe_user_id" \
      || true
  fi
  remove_laboratory_identities
  rm -rf "$work"
}
trap cleanup EXIT

check() { # check <rótulo> <esperado> <recebido>
  if [ "$2" = "$3" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

anon() { curl -sS --noproxy '*' --max-time 15 "$@"; }

browser() { # browser <pessoa> <args do curl...>: cookies por pessoa, sem seguir redirecionamentos
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -c "$work/$person" -b "$work/$person" "$@"
}

form_action() { # a ação do formulário de login, na página do provedor lida da entrada padrão
  tr -d '\n' | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' \
    | sed 's/&amp;/\&/g'
}

sign_in() { # sign_in <pessoa> <usuário>
  local authorization action callback
  authorization=$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")
  action=$(browser "$1" "$authorization" | form_action)
  callback=$(browser "$1" -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
    "$action")
  browser "$1" -o /dev/null "$callback"
}

cookie_of() { awk -v n="$2" '$6 == n { v = $7 } END { print v }' "$work/$1"; }
csrf_of() { cookie_of "$1" XSRF-TOKEN; }
uuid() { cat /proc/sys/kernel/random/uuid; }
status_of() { printf '%s' "${1##* }"; }
code_of() { printf '%s' "${1% *}" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p'; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p"; }
header_of() { # header_of <cabeçalho> <args do curl...>: o valor de um cabeçalho da resposta
  local name=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -o /dev/null -D - "$@" | tr -d '\r' \
    | awk -v n="$(printf '%s' "$name" | tr 'A-Z' 'a-z')" -F': ' 'tolower($1) == n { print $2 }'
}

send() { # send <pessoa> <método> <caminho> [json] [cabeçalho]: imprime "<corpo> <status>"
  local args=(-w ' %{http_code}' -X "$2" "$APP$3" -H "X-XSRF-TOKEN: $(csrf_of "$1")")
  if [ $# -ge 4 ]; then args+=(-H "Content-Type: application/json" --data "$4"); fi
  if [ $# -ge 5 ]; then args+=(-H "$5"); fi
  browser "$1" "${args[@]}"
}

create_organization() { # create_organization <pessoa> <nome>: imprime o id da organização nova
  field_of "$(send "$1" POST /app/api/v1/organizations \
    "{\"name\":\"$2\",\"slug\":\"adv-$1-$(date +%s%N | cut -c10-16)\"}" \
    "Idempotency-Key: $(uuid)")" id
}

base64url() { base64 -w0 | tr '+/' '-_' | tr -d '='; }

token_for() { # token_for <scope>: um token de Client Credentials do cliente de exemplo
  anon --data-urlencode "grant_type=client_credentials" \
    --data-urlencode "client_id=nexus-integration-sample" \
    --data-urlencode "client_secret=$NEXUS_M2M_CLIENT_SECRET" \
    --data-urlencode "scope=$1" \
    "$REALM_URL/protocol/openid-connect/token" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

admin_api() { # admin_api <método> <caminho sob /admin/realms/nexus> [json]: "<corpo> <status>"
  local args=(-w ' %{http_code}' -X "$1" -H "Authorization: Bearer $admin_token")
  if [ $# -ge 3 ]; then args+=(-H "Content-Type: application/json" --data "$3"); fi
  anon "${args[@]}" "$KEYCLOAK/admin/realms/nexus$2"
}

authorization_url() { # authorization_url [challenge]: a requisição de autorização do BFF ao realm
  local url="$REALM_URL/protocol/openid-connect/auth?client_id=nexus-bff&response_type=code"
  url+="&scope=openid&state=adv&redirect_uri=$CALLBACK"
  if [ $# -ge 1 ]; then url+="&code_challenge=$1&code_challenge_method=S256"; fi
  printf '%s' "$url"
}

pkce_pair() { # imprime "<verifier> <challenge>" para uma requisição de autorização S256
  local verifier
  verifier=$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')
  printf '%s %s' "$verifier" "$(printf '%s' "$verifier" | openssl dgst -sha256 -binary | base64url)"
}

direct_login_page() { # direct_login_page <pote> <challenge>: o formulário de login do BFF no realm
  curl -sS --noproxy '*' --max-time 15 -c "$work/$1" -b "$work/$1" "$(authorization_url "$2")"
}

echo "== HTTP  identity provider: realm hardening (L3)"
admin_token=$(anon --data-urlencode grant_type=password --data-urlencode client_id=admin-cli \
  --data-urlencode "username=${KEYCLOAK_ADMIN_USERNAME:-admin}" \
  --data-urlencode "password=$KEYCLOAK_ADMIN_PASSWORD" \
  "$KEYCLOAK/realms/master/protocol/openid-connect/token" \
  | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')
realm=$(admin_api GET "")
check "HTTP  ADV-01 password policy: 12 to 128 characters, not the username or e-mail, last 5 kept" \
  1 "$(printf '%s' "$realm" | grep -c '"passwordPolicy":"length(12) and maxLength(128) and notUsername and notEmail and passwordHistory(5)"')"
check "HTTP  ADV-01 brute-force detection: temporary lockout after 10 failures" 1 \
  "$(printf '%s' "$realm" | grep -o '"bruteForceProtected":true\|"permanentLockout":false\|"failureFactor":10' | sort -u | wc -l | awk '{print ($1 == 3)}')"
check "HTTP  ADV-01 a refresh token is single use (rotation)" 1 \
  "$(printf '%s' "$realm" | grep -o '"revokeRefreshToken":true\|"refreshTokenMaxReuse":0' | sort -u | wc -l | awk '{print ($1 == 2)}')"
check "HTTP  ADV-01 login and admin events are recorded" 1 \
  "$(printf '%s' "$realm" | grep -o '"eventsEnabled":true\|"adminEventsEnabled":true' | sort -u | wc -l | awk '{print ($1 == 2)}')"

probe="adv-probe-$(date +%s)"
created=$(anon -o /dev/null -D - -X POST -H "Authorization: Bearer $admin_token" \
  -H "Content-Type: application/json" \
  --data "{\"username\":\"$probe\",\"enabled\":true,\"email\":\"$probe@example.invalid\",\"emailVerified\":true,\"firstName\":\"Probe\",\"lastName\":\"Synthetic\"}" \
  "$KEYCLOAK/admin/realms/nexus/users" | tr -d '\r' | sed -n 's/^[Ll]ocation: //p')
probe_user_id=${created##*/}
probe_password="Adv-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
reset() { status_of "$(admin_api PUT "/users/$probe_user_id/reset-password" "{\"type\":\"password\",\"value\":\"$1\",\"temporary\":false}")"; }
check "HTTP  ADV-02 a password under 12 characters is refused" 400 "$(reset 'Short-123')"
check "HTTP  ADV-03 a password equal to the username is refused" 400 "$(reset "$probe")"
check "HTTP  ADV-04 a compliant password is accepted" 204 "$(reset "$probe_password")"

read -r _ challenge <<< "$(pkce_pair)"
action=$(direct_login_page probe "$challenge" | form_action)
for _ in $(seq 10); do
  action=$(curl -sS --noproxy '*' --max-time 15 -c "$work/probe" -b "$work/probe" \
    --data-urlencode "username=$probe" --data-urlencode "password=wrong-$(uuid)" \
    --data-urlencode "credentialId=" "$action" | form_action)
done
after=$(curl -sS --noproxy '*' --max-time 15 -c "$work/probe" -b "$work/probe" -o /dev/null \
  -w '%{redirect_url}' --data-urlencode "username=$probe" \
  --data-urlencode "password=$probe_password" --data-urlencode "credentialId=" "$action")
check "HTTP  ADV-05 after 10 wrong passwords the right one does not sign in" 0 \
  "$(printf '%s' "$after" | grep -c 'code=' || true)"
check "HTTP  ADV-06 the identity provider reports the account as locked" 1 \
  "$(admin_api GET "/attack-detection/brute-force/users/$probe_user_id" | grep -c '"disabled":true' || true)"

check "HTTP  ADV-07 an authorization request without PKCE is refused" 1 \
  "$(anon -o /dev/null -w '%{redirect_url}' "$(authorization_url)" \
    | grep -c 'error=invalid_request.*code_challenge_method' || true)"
read -r verifier challenge <<< "$(pkce_pair)"
create_laboratory_identities ana bruno carla
action=$(direct_login_page ana-direct "$challenge" | form_action)
code=$(curl -sS --noproxy '*' --max-time 15 -c "$work/ana-direct" -b "$work/ana-direct" -o /dev/null \
  -w '%{redirect_url}' --data-urlencode "username=$(username_of ana)" \
  --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
  "$action" | sed -n 's/.*[?&]code=\([^&]*\).*/\1/p')
tokens=$(anon --data-urlencode grant_type=authorization_code --data-urlencode client_id=nexus-bff \
  --data-urlencode "client_secret=$NEXUS_BFF_CLIENT_SECRET" --data-urlencode "code=$code" \
  --data-urlencode "redirect_uri=$CALLBACK" --data-urlencode "code_verifier=$verifier" \
  "$REALM_URL/protocol/openid-connect/token")
check "HTTP  ADV-07 the BFF's code exchange returns an access token" 1 \
  "$(printf '%s' "$tokens" | grep -c '"access_token"' || true)"
check "HTTP  ADV-07 and no refresh token (the BFF never refreshes)" 0 \
  "$(printf '%s' "$tokens" | grep -c '"refresh_token"' || true)"
check "HTTP  ADV-08 an unregistered redirect URI is refused" 400 \
  "$(anon -o /dev/null -w '%{http_code}' "$REALM_URL/protocol/openid-connect/auth?client_id=nexus-bff&response_type=code&scope=openid&redirect_uri=https://evil.example/cb")"
check "HTTP  ADV-09 the implicit flow is refused" 1 \
  "$(anon -o /dev/null -w '%{redirect_url}' "$REALM_URL/protocol/openid-connect/auth?client_id=nexus-bff&response_type=token&scope=openid&redirect_uri=$CALLBACK" | grep -c 'error=unauthorized_client' || true)"
check "HTTP  ADV-10 the password grant is refused for the BFF" 1 \
  "$(anon --data-urlencode grant_type=password --data-urlencode client_id=nexus-bff \
    --data-urlencode "client_secret=$NEXUS_BFF_CLIENT_SECRET" --data-urlencode "username=$(username_of ana)" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" \
    "$REALM_URL/protocol/openid-connect/token" | grep -c '"unauthorized_client"' || true)"

echo "== HTTP  integration API (bearer tokens) and protected-resource metadata (SEC-05)"
nowhere=$(uuid)
projects="/api/v1/organizations/$nowhere/projects"
check "HTTP  ADV-11 no token: 401 with a bare Bearer challenge" "Bearer" \
  "$(header_of WWW-Authenticate "$APP$projects")"
none="$(printf '{"alg":"none","typ":"JWT"}' | base64url).$(printf '{"sub":"x","scope":"projects:read"}' | base64url)."
check "HTTP  ADV-12 an unsigned token (alg none) is refused" 'Bearer error="invalid_token"' \
  "$(header_of WWW-Authenticate -H "Authorization: Bearer $none" "$APP$projects")"
token=$(token_for projects:read)
IFS=. read -r head _ signature <<< "$token"
forged="$head.$(printf '{"sub":"attacker","scope":"projects:read tasks:read"}' | base64url).$signature"
check "HTTP  ADV-13 a real signature over another payload is refused" 'Bearer error="invalid_token"' \
  "$(header_of WWW-Authenticate -H "Authorization: Bearer $forged" "$APP$projects")"
check "HTTP  ADV-14 a token in the query string is not accepted" 401 \
  "$(anon -o /dev/null -w '%{http_code}' "$APP$projects?access_token=$token")"
check "HTTP  ADV-15 a token without the operation's scope gets insufficient_scope" \
  'Bearer error="insufficient_scope"' \
  "$(header_of WWW-Authenticate -H "Authorization: Bearer $(token_for tasks:read)" "$APP$projects")"
check "HTTP  ADV-17 a hostile Host header is not reflected in the challenge (SEC-05)" "Bearer" \
  "$(header_of WWW-Authenticate -H 'Host: evil.example' -H 'X-Forwarded-Host: evil.example' "$APP$projects")"
metadata=$(anon -w ' %{http_code}' "$APP/.well-known/oauth-protected-resource")
check "HTTP  ADV-18 no protected-resource metadata document is published (SEC-05)" \
  "401 auth.authentication_required" "$(status_of "$metadata") $(code_of "$metadata")"

echo "== HTTP  browser session and CSRF"
pre_login=$(anon -o /dev/null -D - "$APP/oauth2/authorization/keycloak" | tr -d '\r' \
  | grep -i '^set-cookie: NEXUS_SESSION=')
check "HTTP  ADV-22 the session cookie is HttpOnly, Secure and SameSite=Lax" 1 \
  "$(printf '%s' "$pre_login" | grep -c 'Secure; HttpOnly; SameSite=Lax' || true)"
browser ana -o /dev/null "$APP/oauth2/authorization/keycloak"
before=$(cookie_of ana NEXUS_SESSION)
sign_in ana "$(username_of ana)"
check "HTTP  ADV-23 the session id changes at sign-in (no fixation)" 1 \
  "$( [ -n "$before" ] && [ "$before" != "$(cookie_of ana NEXUS_SESSION)" ] && echo 1 || echo 0)"
check "HTTP  ADV-21 the login redirect ignores a caller's redirect and uses PKCE" 1 \
  "$(anon -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak?redirect_uri=https://evil.example" \
    | grep -c "redirect_uri=$CALLBACK&.*code_challenge_method=S256\|code_challenge_method=S256.*redirect_uri=$CALLBACK" || true)"
check "HTTP  ADV-19 a browser session does not authenticate the integration API" 401 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP$projects")"
check "HTTP  ADV-20 a bearer token does not authenticate the browser API" 401 \
  "$(anon -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $token" "$APP/app/api/v1/session")"
sign_in bruno "$(username_of bruno)"
sign_in carla "$(username_of carla)"
a=$(create_organization ana "Adversarial A")
b=$(create_organization bruno "Adversarial B")
no_csrf=$(browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations/$a/projects" \
  -H "Content-Type: application/json" --data '{"name":"Sem CSRF"}')
check "HTTP  ADV-24 a mutation without the CSRF token is refused" "403 auth.csrf_rejected" \
  "$(status_of "$no_csrf") $(code_of "$no_csrf")"
other_csrf=$(browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations/$a/projects" \
  -H "X-XSRF-TOKEN: $(csrf_of bruno)" -H "Content-Type: application/json" --data '{"name":"Outro"}')
check "HTTP  ADV-25 the CSRF token of another session is refused" "403 auth.csrf_rejected" \
  "$(status_of "$other_csrf") $(code_of "$other_csrf")"
check "HTTP  ADV-26 a cross-origin preflight gets no Access-Control-Allow-Origin" "" \
  "$(header_of Access-Control-Allow-Origin -X OPTIONS -H 'Origin: https://evil.example' \
    -H 'Access-Control-Request-Method: POST' "$APP/app/api/v1/organizations")"

echo "== HTTP  tenant isolation"
nowhere_read=$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$nowhere")
other_read=$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$b")
check "HTTP  ADV-28 another organization reads exactly like one that does not exist" \
  "$(status_of "$nowhere_read") $(code_of "$nowhere_read")" "$(status_of "$other_read") $(code_of "$other_read")"
check "HTTP  ADV-28 (that answer is 404 tenant.not_found)" "404 tenant.not_found" \
  "$(status_of "$other_read") $(code_of "$other_read")"
check "HTTP  ADV-29 renaming another organization is refused" 404 \
  "$(status_of "$(send ana PATCH "/app/api/v1/organizations/$b" '{"name":"Tomada"}' 'If-Match: "0"')")"
check "HTTP  ADV-29 and its name is unchanged" "Adversarial B" \
  "$(field_of "$(browser bruno -w ' %{http_code}' "$APP/app/api/v1/organizations/$b")" name)"
check "HTTP  ADV-30 another organization's projects are not listed" 404 \
  "$(status_of "$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$b/projects")")"
project_b=$(field_of "$(send bruno POST "/app/api/v1/organizations/$b/projects" '{"name":"Projeto de B"}')" id)
check "HTTP  ADV-31 a project of B addressed under A is not found" "404 project.not_found" \
  "$(r=$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$a/projects/$project_b"); echo "$(status_of "$r") $(code_of "$r")")"
check "HTTP  ADV-16 a service principal not linked to an organization reads it like a missing one" \
  "$(r=$(anon -w ' %{http_code}' -H "Authorization: Bearer $token" "$APP$projects"); echo "$(status_of "$r") $(code_of "$r")")" \
  "$(r=$(anon -w ' %{http_code}' -H "Authorization: Bearer $token" "$APP/api/v1/organizations/$a/projects"); echo "$(status_of "$r") $(code_of "$r")")"

echo "== HTTP  input handling"
check "HTTP  ADV-32 SQL in a slug is a validation error" 400 \
  "$(status_of "$(send carla POST /app/api/v1/organizations "{\"name\":\"x\",\"slug\":\"a'; drop table tenants;--\"}" "Idempotency-Key: $(uuid)")")"
check "HTTP  ADV-32 and organizations are intact" 200 \
  "$(status_of "$(browser bruno -w ' %{http_code}' "$APP/app/api/v1/organizations/$b")")"
literal="x' OR '1'='1"
check "HTTP  ADV-33 SQL in a name is stored as plain text" "$literal" \
  "$(field_of "$(send ana POST "/app/api/v1/organizations/$a/projects" "{\"name\":\"$literal\"}")" name)"
markup=$(send ana POST "/app/api/v1/organizations/$a/projects" '{"name":"<img src=x onerror=alert(1)>"}')
check "HTTP  ADV-34 markup is returned as JSON text, with nosniff and a script-free CSP" \
  "application/json nosniff default-src 'none'" \
  "$(header_of Content-Type -b "$work/ana" "$APP/app/api/v1/organizations/$a/projects/$(field_of "$markup" id)" | cut -d';' -f1) $(header_of X-Content-Type-Options -b "$work/ana" "$APP/app/api/v1/organizations/$a/projects/$(field_of "$markup" id)") $(header_of Content-Security-Policy -b "$work/ana" "$APP/app/api/v1/organizations/$a/projects/$(field_of "$markup" id)" | cut -d';' -f1)"
supplied=$(uuid)
assigned=$(send carla POST "/app/api/v1/organizations/$(create_organization carla "Adversarial C")/projects" \
  "{\"name\":\"Atribuicao\",\"id\":\"$supplied\",\"tenantId\":\"$b\",\"createdBy\":\"$supplied\",\"status\":\"ARCHIVED\",\"version\":99}")
check "HTTP  ADV-35 fields the client may not set are ignored (id, organization, author, status)" \
  "201 ACTIVE different-id" \
  "$(status_of "$assigned") $(field_of "$assigned" status) $( [ "$(field_of "$assigned" id)" != "$supplied" ] && echo different-id || echo same-id)"
duplicate=$(send ana POST "/app/api/v1/organizations/$a/projects" '{"name":"first","name":"second"}')
check "HTTP  ADV-36 a body that repeats a member is refused" "400 request.malformed_body" \
  "$(status_of "$duplicate") $(code_of "$duplicate")"
deep=$(printf '{"name":%s%s}' "$(printf '[%.0s' $(seq 3000))" "$(printf ']%.0s' $(seq 3000))")
nested=$(send ana POST "/app/api/v1/organizations/$a/projects" "$deep")
check "HTTP  ADV-37 a deeply nested body is a client error, not a server error" \
  "400 request.malformed_body" "$(status_of "$nested") $(code_of "$nested")"
check "HTTP  ADV-38 a JSON body sent as text/plain is refused" 415 \
  "$(status_of "$(browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations/$a/projects" \
    -H "X-XSRF-TOKEN: $(csrf_of ana)" -H 'Content-Type: text/plain' --data '{"name":"x"}')")"
check "HTTP  ADV-39 a forged cursor is refused" 400 \
  "$(status_of "$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$a/projects?cursor=%27%20OR%201%3D1--")")"
check "HTTP  ADV-40 a page size out of range is refused" "400 400" \
  "$(status_of "$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$a/projects?limit=-1")") $(status_of "$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$a/projects?limit=100000")")"
check "HTTP  ADV-41 a forged If-Match is refused" 412 \
  "$(status_of "$(send ana PATCH "/app/api/v1/organizations/$a" '{"name":"Y"}' 'If-Match: "999"')")"
guess=$(send carla POST /app/api/v1/invitations/accept "{\"token\":\"$(head -c 32 /dev/urandom | base64url)\"}")
malformed=$(send carla POST /app/api/v1/invitations/accept '{"token":"x"}')
check "HTTP  ADV-42 a guessed and a malformed invitation token get the same answer" \
  "$(status_of "$guess") $(code_of "$guess")" "$(status_of "$malformed") $(code_of "$malformed")"

echo "== HTTP  transport and error contract"
encoded=$(anon -w ' %{http_code}' "$APP/api/v1/organizations/a%2Fb/projects")
check "HTTP  ADV-43 an encoded slash is refused with the error contract" "400 request.rejected" \
  "$(status_of "$encoded") $(code_of "$encoded")"
check "HTTP  ADV-43 and with the API security headers" "default-src 'none'" \
  "$(header_of Content-Security-Policy "$APP/api/v1/organizations/a%2Fb/projects" | cut -d';' -f1)"
padding=$(head -c 20000 /dev/zero | tr '\0' a)
oversized=$(anon -w ' %{http_code}' -H "X-Padding: $padding" "$APP/app/api/v1/session")
check "HTTP  ADV-44 a header block above the limit is refused with the error contract" \
  "400 request.rejected" "$(status_of "$oversized") $(code_of "$oversized")"
check "HTTP  ADV-45 dot segments in the path are refused" "400 request.rejected" \
  "$(r=$(anon --path-as-is -w ' %{http_code}' "$APP/app/api/v1/../../actuator/env"); echo "$(status_of "$r") $(code_of "$r")")"
check "HTTP  ADV-46 a path parameter (session id in the URL) is refused" "400 request.rejected" \
  "$(r=$(anon -w ' %{http_code}' "$APP/app/api/v1/session;jsessionid=x"); echo "$(status_of "$r") $(code_of "$r")")"
check "HTTP  ADV-47 TRACE is not allowed" 405 \
  "$(browser ana -o /dev/null -w '%{http_code}' -X TRACE "$APP/app/api/v1/session")"
check "HTTP  ADV-47 a method-override header is ignored" 405 \
  "$(status_of "$(send ana POST "/app/api/v1/organizations/$a" '{}' 'X-HTTP-Method-Override: DELETE')")"
unknown=$(anon -w ' %{http_code}' "$APP/does-not-exist")
for endpoint in env heapdump prometheus loggers; do
  r=$(anon -w ' %{http_code}' "$APP/actuator/$endpoint")
  check "HTTP  ADV-48 /actuator/$endpoint answers like an unknown path" \
    "$(status_of "$unknown") $(code_of "$unknown")" "$(status_of "$r") $(code_of "$r")"
done
check "HTTP  ADV-49 no Server header reveals the software" "" \
  "$(header_of Server "$APP/actuator/health")"
check "HTTP  ADV-49 no error above carried a stack trace or class name" 0 \
  "$(printf '%s\n' "$encoded" "$oversized" "$nested" "$duplicate" "$unknown" \
    | grep -ciE 'exception|org\.apache|org\.springframework|tomcat|\bat [a-z]+\.' || true)"

echo "== HTTP  sign-out"
browser ana -o /dev/null -X POST -H "X-XSRF-TOKEN: $(csrf_of ana)" "$APP/app/logout"
check "HTTP  ADV-27 the cookie of a closed session no longer authenticates" 401 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/session")"

if [ "$failures" -gt 0 ]; then
  echo "adversarial campaign: $failures check(s) failed"
  exit 1
fi
echo "adversarial campaign passed"
