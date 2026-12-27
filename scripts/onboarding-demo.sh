#!/usr/bin/env bash
#
# Laboratory demonstration of the first business flow (ORG-02): two synthetic people sign in
# through the real identity provider and each creates an organization through the real browser API,
# with session, CSRF and Idempotency-Key. Then the database is inspected to show what was stored and
# that each organization is isolated from the other.
#
# Usage (with the Compose environment running: docker compose up --detach --wait):
#   scripts/onboarding-demo.sh
#
# Two kinds of evidence, labelled in the output:
#   HTTP  what the browser API answered (status and problem code), through real endpoints only;
#   DB    what PostgreSQL holds, read by the container's administrator, and what the runtime role
#         (nexus_app) sees inside each organization's context. No production endpoint reads an
#         organization yet (ORG-03), so cross-organization access is shown at the database, where
#         Row-Level Security enforces it.
#
# Data is synthetic: Ana and Bruno are created in the local realm for this run and deleted at the
# end (scripts/lib/laboratory-identities.sh). Nothing secret is printed: no cookie, token, password or idempotency key.
# Exit status 1 if any check fails.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
REALM="http://localhost:${KEYCLOAK_PORT:-8081}/realms/nexus"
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

browser() { # browser <person> <curl args...>: one cookie jar per person, redirects not followed
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <person> <username>
  local authorization page action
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

create() { # create <person> <key> <name> <slug>: prints "<status> <body>"
  local csrf
  csrf=$(awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1")
  browser "$1" -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations" \
    -H "Content-Type: application/json" -H "X-XSRF-TOKEN: $csrf" -H "Idempotency-Key: $2" \
    --data "{\"name\":\"$3\",\"slug\":\"$4\"}"
}

status_of() { printf '%s' "${1##* }"; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p"; }

admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }
as_runtime() { # as_runtime <organization> <sql>: as nexus_app, inside that organization's context;
  # never fails itself: several probes EXPECT a refusal, which the caller compares
  printf "begin;\nselect set_config('app.tenant_id', '%s', true) \\gset\n%s;\nrollback;\n" "$1" "$2" \
    | docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
      psql -h localhost -U nexus_app -d nexus -At -q -v ON_ERROR_STOP=1 2>&1 | tail -n 1 || true
}

suffix=$(date +%s)
key_a=$(cat /proc/sys/kernel/random/uuid)
key_b=$(cat /proc/sys/kernel/random/uuid)

echo "== HTTP  Ana signs in and creates Empresa A"
create_laboratory_identities ana bruno
sign_in ana "$(username_of ana)"
first=$(create ana "$key_a" "Empresa A" "empresa-a-$suffix")
check "HTTP  Empresa A created" 201 "$(status_of "$first")"
org_a=$(field_of "$first" id)

echo "== HTTP  Ana repeats the same request (lost response, double click)"
again=$(create ana "$key_a" "Empresa A" "empresa-a-$suffix")
check "HTTP  repeat answered 201" 201 "$(status_of "$again")"
check "HTTP  repeat returns the same organization" "$org_a" "$(field_of "$again" id)"

echo "== HTTP  Ana reuses the key for something else"
reused=$(create ana "$key_a" "Outra Empresa" "outra-$suffix")
check "HTTP  key reused with another body is 409" 409 "$(status_of "$reused")"
check "HTTP  problem code" provisioning.idempotency_key_reused "$(field_of "$reused" code)"

echo "== HTTP  Bruno signs in and creates Empresa B"
sign_in bruno "$(username_of bruno)"
second=$(create bruno "$key_b" "Empresa B" "empresa-b-$suffix")
check "HTTP  Empresa B created" 201 "$(status_of "$second")"
org_b=$(field_of "$second" id)
taken=$(create bruno "$(cat /proc/sys/kernel/random/uuid)" "Cópia" "empresa-a-$suffix")
check "HTTP  Bruno cannot take Empresa A's slug" 409 "$(status_of "$taken")"

echo "== DB    what was stored for each organization (administrator, outside Row-Level Security)"
for org in "$org_a" "$org_b"; do
  label=$([ "$org" = "$org_a" ] && echo A || echo B)
  check "DB    $label: one organization" 1 "$(admin "select count(*) from tenants where id = '$org'")"
  check "DB    $label: one OWNER, the creator" 1 \
    "$(admin "select count(*) from memberships where tenant_id = '$org' and role = 'OWNER'")"
  check "DB    $label: FREE baseline" 1 \
    "$(admin "select count(*) from subscriptions where tenant_id = '$org' and plan_code = 'FREE' and ends_at is null")"
  check "DB    $label: usage counter at zero" 0 \
    "$(admin "select active_projects from usage where tenant_id = '$org'")"
  check "DB    $label: one audit event" 1 \
    "$(admin "select count(*) from audit_events where tenant_id = '$org' and action = 'organization.provisioned'")"
  check "DB    $label: one idempotency record" 1 \
    "$(admin "select count(*) from provisioning_requests where organization_id = '$org'")"
done
check "DB    Ana's repeat created nothing: one record for her key" 1 \
  "$(admin "select count(*) from provisioning_requests where idempotency_key = '$key_a'")"

echo "== DB    isolation, as the runtime role inside each organization's context"
check "DB    in A, B's organization is invisible" 0 \
  "$(as_runtime "$org_a" "select count(*) from tenants where id = '$org_b'")"
check "DB    in B, A's memberships are invisible" 0 \
  "$(as_runtime "$org_b" "select count(*) from memberships where tenant_id = '$org_a'")"
denied=$(as_runtime "$org_a" "insert into memberships (tenant_id, identity_id, role) select '$org_b', identity_id, 'OWNER' from memberships limit 1")
check "DB    from A, writing a membership into B is refused" refused \
  "$(case "$denied" in *row-level\ security*) echo refused ;; *) echo "$denied" ;; esac)"
check "DB    without a context nothing is visible" 0 \
  "$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres psql -h localhost -U nexus_app -d nexus -At -c "select count(*) from tenants")"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
