#!/usr/bin/env bash
#
# Laboratory demonstration of organization invitations (ACC-03): Ana signs in through the real
# identity provider, creates an organization and invites through the real browser API (session
# and CSRF); Bruno, who belongs to no organization, is refused. The database is then inspected to
# show that only the SHA-256 of the token was stored and that the runtime role cannot read it.
#
# Usage (with the Compose environment running: docker compose up --detach --wait):
#   scripts/invitation-demo.sh
#
# Evidence, labelled in the output:
#   HTTP  what the browser API answered (status, headers and problem code), real endpoints only;
#   DB    what PostgreSQL holds, read by the container's administrator or as the runtime role.
#
# Acceptance does not exist yet (ACC-04), so no invitation is accepted here. Data is synthetic
# (ana.synthetic and bruno.synthetic of the local realm; example.com addresses). Nothing secret is
# printed: no cookie, token, hash or password; the token is only compared with what was stored.
# Exit status 1 if any check fails.

set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
jars=$(mktemp -d)
trap 'rm -rf "$jars"' EXIT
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

call() { # call <person> <method> <path> [body]: prints "<body> <status>"
  if [ $# -ge 4 ]; then
    browser "$1" -w ' %{http_code}' -X "$2" "$APP$3" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
      -H "Content-Type: application/json" --data "$4"
  else
    browser "$1" -w ' %{http_code}' -X "$2" "$APP$3" -H "X-XSRF-TOKEN: $(csrf_of "$1")"
  fi
}

status_of() { printf '%s' "${1##* }"; }
code_of() { printf '%s' "${1% *}" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p'; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\\([^\"]*\\)\".*/\\1/p"; }
admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }

echo "== HTTP  Ana signs in and creates an organization; Bruno signs in"
sign_in ana ana.synthetic
sign_in bruno bruno.synthetic
created=$(browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations" \
  -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
  -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
  --data "{\"name\":\"Convites Demo\",\"slug\":\"convites-$(date +%s)\"}")
check "HTTP  organization created" 201 "$(status_of "$created")"
org=$(field_of "$created" id)
invitations="/app/api/v1/organizations/$org/invitations"
address="convidada-$(date +%s)@example.com"

echo "== HTTP  Ana invites; the token comes once, with no-store"
headers="$jars/headers"
invited=$(browser ana -D "$headers" -w ' %{http_code}' -X POST "$APP$invitations" \
  -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
  --data "{\"email\":\"  ${address^^} \",\"role\":\"MEMBER\"}")
check "HTTP  invitation created" 201 "$(status_of "$invited")"
check "HTTP  Cache-Control" no-store "$(tr -d '\r' <"$headers" | sed -n 's/^[Cc]ache-[Cc]ontrol: //p')"
check "HTTP  Location names the invitation" true \
  "$(grep -qi "^location: .*$invitations/$(field_of "$invited" id)" "$headers" && echo true || echo false)"
check "HTTP  address normalized" "$address" "$(field_of "$invited" email)"
check "HTTP  status" PENDING "$(field_of "$invited" status)"
id=$(field_of "$invited" id)
token=$(field_of "$invited" token)
check "HTTP  token has 43 URL-safe characters" 43 "$(printf '%s' "$token" | tr -cd 'A-Za-z0-9_-' | wc -c | tr -d ' ')"

echo "== HTTP  listing, duplicates and permissions"
listed=$(call ana GET "$invitations")
check "HTTP  OWNER lists invitations" 200 "$(status_of "$listed")"
check "HTTP  the listing never carries the token" 0 \
  "$(printf '%s' "${listed% *}" | grep -c -- "$token" || true)"
duplicate=$(call ana POST "$invitations" "{\"email\":\"$address\",\"role\":\"VIEWER\"}")
check "HTTP  second pending invitation to the address" 409 "$(status_of "$duplicate")"
check "HTTP  problem code" invitation.already_pending "$(code_of "$duplicate")"
outsider=$(call bruno GET "$invitations")
check "HTTP  a person outside the organization" 404 "$(status_of "$outsider")"
check "HTTP  problem code" tenant.not_found "$(code_of "$outsider")"
check "HTTP  outsider cannot revoke" 404 "$(status_of "$(call bruno DELETE "$invitations/$id")")"

echo "== DB    only the SHA-256 of the token is stored, and the runtime role cannot read it"
stored=$(admin "select encode(token_hash, 'hex') from invitations where id = '$id'")
check "DB    stored hash is the SHA-256 of the token" "$(printf '%s' "$token" | sha256sum | cut -d' ' -f1)" "$stored"
check "DB    no row holds the token text" 0 \
  "$(admin "select count(*) from invitations i, audit_events e where i::text like '%$token%' or e::text like '%$token%'")"
check "DB    validity is 168 hours" t "$(admin "select expires_at - created_at = interval '168 hours' from invitations where id = '$id'")"
runtime_read=$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
  psql -h localhost -U nexus_app -d nexus -At -c "select token_hash from invitations" 2>&1 || true)
check "DB    runtime role reading the hash" true \
  "$(printf '%s' "$runtime_read" | grep -q 'permission denied for table invitations' && echo true || echo false)"
# Positive control: the same login reads the other columns; without a tenant context the policy
# shows no row, so the refusal above is about the column, not about the login.
check "DB    same login reads the other columns (no context, no row)" 0 \
  "$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
    psql -h localhost -U nexus_app -d nexus -At -c "select count(id) from invitations")"

echo "== HTTP  Ana revokes; the invitation stays revoked"
check "HTTP  revoked" 204 "$(status_of "$(call ana DELETE "$invitations/$id")")"
again=$(call ana DELETE "$invitations/$id")
check "HTTP  revoking again" 409 "$(status_of "$again")"
check "HTTP  problem code" invitation.not_pending "$(code_of "$again")"
check "DB    status" REVOKED "$(admin "select status from invitations where id = '$id'")"
check "DB    audit events of the invitation" "invitation.created invitation.revoked" \
  "$(admin "select string_agg(action, ' ' order by occurred_at) from audit_events where resource_id = '$id'")"
check "DB    no membership was created by the invitation" 1 \
  "$(admin "select count(*) from memberships where tenant_id = '$org'")"

if [ "$failures" -ne 0 ]; then
  printf '%s check(s) failed\n' "$failures"
  exit 1
fi
echo "All checks passed."
