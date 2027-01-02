#!/usr/bin/env bash
# Demonstração em laboratório das leituras da API de integração (API-07) contra o ambiente do
# Compose em execução, com o provedor de identidade real. Ana cria as organizações A e B, com
# projetos e tarefas, pela API do navegador; o operador vincula o cliente de integração de exemplo à
# A com o SQL do runbook (docs/operations/runbooks/service-principal-link.md); e o cliente, com
# tokens emitidos pelo fluxo de Client Credentials do Keycloak, lê os projetos e as tarefas da A e
# nada mais.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/integration-api-demo.sh
#
# Evidência, identificada na saída:
#   HTTP  o que a API do navegador e a de integração responderam;
#   DB    o que o PostgreSQL respondeu ao runbook (como administrador).
#
# Os dados são sintéticos. Nada secreto é impresso: nem token, segredo do cliente, cookie ou
# subject. O script revoga o vínculo que cria, então pode rodar de novo. O status de saída é 1 se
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
REALM_URL="http://localhost:${KEYCLOAK_PORT:-8081}/realms/nexus"
RUNBOOK=docs/operations/runbooks/service-principal-link.md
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
  curl -sS --noproxy '*' --max-time 30 -c "$jars/$person" -b "$jars/$person" "$@"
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
  browser "$1" -o /dev/null "$APP/app/api/v1/session"
}

csrf_of() { awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1"; }

call() { # call <pessoa> <método> <caminho> <corpo>: imprime "<corpo> <status>"
  browser "$1" -w ' %{http_code}' -X "$2" "$APP$3" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
    -H "Content-Type: application/json" --data "$4"
}

field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\\([^\"]*\\)\".*/\\1/p"; }
ids_of() { printf '%s' "$1" | grep -o '"id":"[^"]*"' | sed 's/"id":"//;s/"//' | sort | tr '\n' ' ' | sed 's/ $//'; }
code_of() { printf '%s' "$1" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p'; }

create_org() { # create_org <nome>: imprime o identificador da organização
  browser ana -X POST "$APP/app/api/v1/organizations" -H "X-XSRF-TOKEN: $(csrf_of ana)" \
    -H "Content-Type: application/json" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$1\",\"slug\":\"m2m-$(cat /proc/sys/kernel/random/uuid | cut -c1-8)\"}" \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}
create_project() { field_of "$(call ana POST "/app/api/v1/organizations/$1/projects" "{\"name\":\"$2\"}")" id; }
create_task() { field_of "$(call ana POST "/app/api/v1/organizations/$1/projects/$2/tasks" "{\"title\":\"$3\"}")" id; }

token_for() { # token_for <scope>: um token de Client Credentials do cliente de exemplo
  curl -sS --noproxy '*' --max-time 10 \
    --data-urlencode "grant_type=client_credentials" \
    --data-urlencode "client_id=nexus-integration-sample" \
    --data-urlencode "client_secret=$NEXUS_M2M_CLIENT_SECRET" \
    --data-urlencode "scope=$1" \
    "$REALM_URL/protocol/openid-connect/token" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

m2m() { # m2m <token> <método> <caminho>: imprime "<corpo>|<status>"; uma escrita envia corpo JSON
  local data=()
  [ "$2" = GET ] || data=(--data '{"name":"Alterado","title":"Alterada"}')
  curl -sS --noproxy '*' --max-time 10 -w '|%{http_code}' -X "$2" \
    -H "Authorization: Bearer $1" -H "Content-Type: application/json" "${data[@]}" "$APP$3"
}
status() { printf '%s' "${1##*|}"; }
body() { printf '%s' "${1%|*}"; }

claims_of() {
  local payload
  payload=$(printf '%s' "$1" | cut -d. -f2 | tr '_-' '/+')
  while [ $((${#payload} % 4)) -ne 0 ]; do payload="$payload="; done
  printf '%s' "$payload" | base64 -d 2>/dev/null || true
}

# O bloco SQL do runbook que vem depois do marcador <!-- runbook:<nome> -->.
runbook_block() {
  awk -v marker="<!-- runbook:$1 -->" '
    $0 == marker { found = 1; next }
    found && /^```sql/ { inside = 1; next }
    inside && /^```/ { exit }
    inside { print }' "$RUNBOOK"
}

runbook() { # runbook <bloco> <tenant_id>
  runbook_block "$1" | docker compose exec -T postgres psql -U postgres -d nexus -At -q \
    -v ON_ERROR_STOP=1 -v tenant_id="$2" -v issuer="$issuer" -v subject="$subject" -f - 2>&1
}

echo "== HTTP  Ana creates A and B, each with projects and tasks (browser API)"
create_laboratory_identities ana
sign_in ana "$(username_of ana)"
a=$(create_org "Integra Leitura A")
b=$(create_org "Integra Leitura B")
check "HTTP  organizations A and B created" "36 36" "${#a} ${#b}"
site=$(create_project "$a" "Site institucional")
app=$(create_project "$a" "Aplicativo")
of_b=$(create_project "$b" "Projeto de B")
first=$(create_task "$a" "$site" "Revisar textos")
second=$(create_task "$a" "$site" "Publicar")
task_of_b=$(create_task "$b" "$of_b" "Tarefa de B")
check "HTTP  three projects and three tasks created" "36 36 36 36 36 36" \
  "${#site} ${#app} ${#of_b} ${#first} ${#second} ${#task_of_b}"

echo "== HTTP  the identity provider issues Client Credentials tokens"
projects_token=$(token_for "projects:read")
tasks_token=$(token_for "tasks:read")
both_token=$(token_for "projects:read tasks:read")
claims=$(claims_of "$both_token")
issuer=$(printf '%s' "$claims" | sed -n 's/.*"iss":"\([^"]*\)".*/\1/p')
subject=$(printf '%s' "$claims" | sed -n 's/.*"sub":"\([^"]*\)".*/\1/p')
check "HTTP  three tokens issued" true \
  "$([ -n "$projects_token" ] && [ -n "$tasks_token" ] && [ -n "$both_token" ] && echo true || echo false)"
check "HTTP  no token names a tenant" 0 "$(printf '%s' "$claims" | grep -ci 'tenant' || true)"

echo "== DB    clean start, then the operator links the client to A (runbook: list, revoke, link)"
for previous in $(runbook list "" | awk -F'|' '$4 == "ACTIVE" { print $1 }'); do
  runbook revoke "$previous" >/dev/null
done
check "DB    link to A inserted" "" "$(runbook link "$a")"

echo "== HTTP  the client reads A's projects and tasks (integration API)"
listed=$(m2m "$projects_token" GET "/api/v1/organizations/$a/projects")
check "HTTP  list A's projects" 200 "$(status "$listed")"
check "HTTP  exactly A's two projects" "$(printf '%s\n%s' "$app" "$site" | sort | tr '\n' ' ' | sed 's/ $//')" \
  "$(ids_of "$(body "$listed")")"
page=$(m2m "$projects_token" GET "/api/v1/organizations/$a/projects?limit=1")
cursor=$(body "$page" | sed -n 's/.*"nextCursor":"\([^"]*\)".*/\1/p')
check "HTTP  page of one with a cursor" true "$([ -n "$cursor" ] && echo true || echo false)"
check "HTTP  next page by cursor" 200 "$(status "$(m2m "$projects_token" GET "/api/v1/organizations/$a/projects?limit=1&cursor=$cursor")")"
check "HTTP  read a project of A" 200 "$(status "$(m2m "$projects_token" GET "/api/v1/organizations/$a/projects/$site")")"
tasks=$(m2m "$tasks_token" GET "/api/v1/organizations/$a/projects/$site/tasks")
check "HTTP  list the project's tasks" 200 "$(status "$tasks")"
check "HTTP  exactly its two tasks" "$(printf '%s\n%s' "$first" "$second" | sort | tr '\n' ' ' | sed 's/ $//')" \
  "$(body "$tasks" | grep -o '"id":"[^"]*","projectId"' | sed 's/"id":"//;s/","projectId"//' | sort | tr '\n' ' ' | sed 's/ $//')"
check "HTTP  read a task" 200 "$(status "$(m2m "$tasks_token" GET "/api/v1/organizations/$a/projects/$site/tasks/$first")")"
check "HTTP  no e-mail in any body" 0 "$(printf '%s' "$listed$tasks" | grep -c '@' || true)"

echo "== HTTP  each route needs its scope; writes do not exist"
denied=$(m2m "$projects_token" GET "/api/v1/organizations/$a/projects/$site/tasks")
check "HTTP  tasks with projects:read only" "403 auth.access_denied" "$(status "$denied") $(code_of "$(body "$denied")")"
denied=$(m2m "$tasks_token" GET "/api/v1/organizations/$a/projects")
check "HTTP  projects with tasks:read only" "403 auth.access_denied" "$(status "$denied") $(code_of "$(body "$denied")")"
for method in POST PATCH PUT DELETE; do
  written=$(m2m "$both_token" "$method" "/api/v1/organizations/$a/projects/$site")
  check "HTTP  $method on a project" 403 "$(status "$written")"
done
written=$(m2m "$both_token" POST "/api/v1/organizations/$a/projects")
check "HTTP  POST a project" 403 "$(status "$written")"
count=$(ids_of "$(body "$(m2m "$both_token" GET "/api/v1/organizations/$a/projects")")" | wc -w | tr -d ' ')
check "HTTP  nothing was created or changed" 2 "$count"

echo "== HTTP  the link decides the organization"
other=$(m2m "$both_token" GET "/api/v1/organizations/$b/projects")
check "HTTP  B's projects" "404 tenant.not_found" "$(status "$other") $(code_of "$(body "$other")")"
other=$(m2m "$both_token" GET "/api/v1/organizations/$a/projects/$of_b")
check "HTTP  B's project through A's route" "404 project.not_found" "$(status "$other") $(code_of "$(body "$other")")"
other=$(m2m "$both_token" GET "/api/v1/organizations/$a/projects/$of_b/tasks/$task_of_b")
check "HTTP  B's task through A's route" "404 project.not_found" "$(status "$other") $(code_of "$(body "$other")")"
check "HTTP  without a token" 401 "$(curl -sS --noproxy '*' -o /dev/null -w '%{http_code}' "$APP/api/v1/organizations/$a/projects")"

echo "== DB    revoke, and the same token stops at the next request (runbook: revoke)"
runbook revoke "$a" >/dev/null
revoked=$(m2m "$both_token" GET "/api/v1/organizations/$a/projects")
check "HTTP  after revocation" "404 tenant.not_found" "$(status "$revoked") $(code_of "$(body "$revoked")")"

if [ "$failures" -ne 0 ]; then
  printf '%s check(s) failed\n' "$failures"
  exit 1
fi
echo "All checks passed."
