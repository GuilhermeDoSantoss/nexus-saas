#!/usr/bin/env bash
#
# Laboratory demonstration of service principal links (IAM-05, ADR-016) against the running
# Compose environment: the real identity provider issues a client credentials token to the sample
# integration client; the operator links that client to one organization with the SQL blocks of the
# runbook (docs/operations/runbooks/service-principal-link.md), extracted from the file itself; the
# restricted lookup, called as the application role, answers only for that organization.
#
# Usage (with the Compose environment running: docker compose up --detach --wait):
#   scripts/service-principal-link-demo.sh
#
# Evidence, labelled in the output:
#   HTTP  what the browser API and the integration API answered;
#   DB    what PostgreSQL answered to the runbook (as administrator) and to the lookup (as the
#         application role).
#
# Data is synthetic. Nothing secret is printed: no token, client secret, cookie or subject. The
# script revokes the link it creates, so it can run again. Exit status 1 if any check fails.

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

check() { # check <label> <expected> <actual>
  if [ "$2" = "$3" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

browser() {
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <person> <username>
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

create_organization() { # create_organization <name>: prints "<body> <status>"
  browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations" \
    -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$1\",\"slug\":\"spl-$(cat /proc/sys/kernel/random/uuid | cut -c1-8)\"}"
}

id_of() { printf '%s' "${1% *}" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'; }

# The SQL block of the runbook that follows the marker <!-- runbook:<name> -->.
runbook_block() {
  awk -v marker="<!-- runbook:$1 -->" '
    $0 == marker { found = 1; next }
    found && /^```sql/ { inside = 1; next }
    inside && /^```/ { exit }
    inside { print }' "$RUNBOOK"
}

# Runs a runbook block as the database administrator, with the psql variables of the runbook.
runbook() { # runbook <block> <tenant_id>
  runbook_block "$1" | docker compose exec -T postgres psql -U postgres -d nexus -At -q \
    -v ON_ERROR_STOP=1 -v tenant_id="$2" -v issuer="$issuer" -v subject="$subject" -f - 2>&1
}

# The restricted lookup, called by the application role, as the application calls it.
lookup_as_runtime() { # lookup_as_runtime <tenant_id>
  docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
    psql -h localhost -U nexus_app -d nexus -At \
    -c "select coalesce(string_agg(tenant_status, ','), 'none') from lookup.service_principal_link('$issuer', '$subject', '$1')"
}

claims_of() {
  local payload
  payload=$(printf '%s' "$1" | cut -d. -f2 | tr '_-' '/+')
  while [ $((${#payload} % 4)) -ne 0 ]; do payload="$payload="; done
  printf '%s' "$payload" | base64 -d 2>/dev/null || true
}

echo "== HTTP  Ana creates organizations A and B"
create_laboratory_identities ana
sign_in ana "$(username_of ana)"
created_a=$(create_organization "Integra A")
created_b=$(create_organization "Integra B")
check "HTTP  organization A created" 201 "${created_a##* }"
check "HTTP  organization B created" 201 "${created_b##* }"
a=$(id_of "$created_a")
b=$(id_of "$created_b")

echo "== HTTP  the identity provider issues a client credentials token"
token=$(curl -sS --noproxy '*' --max-time 10 \
  --data-urlencode "grant_type=client_credentials" \
  --data-urlencode "client_id=nexus-integration-sample" \
  --data-urlencode "client_secret=$NEXUS_M2M_CLIENT_SECRET" \
  --data-urlencode "scope=projects:read" \
  "$REALM_URL/protocol/openid-connect/token" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')
claims=$(claims_of "$token")
issuer=$(printf '%s' "$claims" | sed -n 's/.*"iss":"\([^"]*\)".*/\1/p')
subject=$(printf '%s' "$claims" | sed -n 's/.*"sub":"\([^"]*\)".*/\1/p')
check "HTTP  token issued with an issuer and a subject" true \
  "$([ -n "$token" ] && [ -n "$issuer" ] && [ -n "$subject" ] && echo true || echo false)"
check "HTTP  the token names no tenant" 0 "$(printf '%s' "$claims" | grep -ci 'tenant' || true)"

echo "== DB    clean start: revoke a link left by an earlier run (runbook: list, revoke)"
for previous in $(runbook list "" | awk -F'|' '$4 == "ACTIVE" { print $1 }'); do
  runbook revoke "$previous" >/dev/null
done

echo "== DB    the operator links the client to A (runbook: link)"
check "DB    link inserted" "" "$(runbook link "$a")"
check "DB    lookup as the application role, organization A" ACTIVE "$(lookup_as_runtime "$a")"
check "DB    lookup as the application role, organization B" none "$(lookup_as_runtime "$b")"
second=$(runbook link "$b" || true)
check "DB    a second active link is refused" true \
  "$(printf '%s' "$second" | grep -q 'service_principal_links_one_active' && echo true || echo false)"
runtime_read=$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
  psql -h localhost -U nexus_app -d nexus -At -c "select count(*) from service_principal_links" 2>&1 || true)
check "DB    the application role cannot read the table" true \
  "$(printf '%s' "$runtime_read" | grep -q 'permission denied for table service_principal_links' && echo true || echo false)"

echo "== HTTP  the linked client reads its organization, and only it (API-07)"
status=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -w '%{http_code}' \
  -H "Authorization: Bearer $token" "$APP/api/v1/organizations/$a/projects")
check "HTTP  /api/v1 projects of A with the linked token" 200 "$status"
status=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -w '%{http_code}' \
  -H "Authorization: Bearer $token" "$APP/api/v1/organizations/$b/projects")
check "HTTP  /api/v1 projects of B with the same token" 404 "$status"

echo "== DB    revoke and relink (runbook: revoke, relink)"
runbook revoke "$a" >/dev/null
check "DB    lookup after revocation" none "$(lookup_as_runtime "$a")"
runbook relink "$a" >/dev/null
check "DB    lookup after relinking" ACTIVE "$(lookup_as_runtime "$a")"
runbook revoke "$a" >/dev/null
check "DB    one row per organization ever linked, none active after cleanup" 0 \
  "$(runbook list "" | awk -F'|' '$4 == "ACTIVE"' | wc -l | tr -d ' ')"

if [ "$failures" -ne 0 ]; then
  printf '%s check(s) failed\n' "$failures"
  exit 1
fi
echo "All checks passed."
