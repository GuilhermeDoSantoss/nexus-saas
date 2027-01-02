#!/usr/bin/env bash
#
# Laboratory demonstration of member administration (ACC-02) and display names (GOV-27): two
# synthetic people sign in through the real identity provider; Ana creates an organization and
# administers her team through the real browser API (session and CSRF), up to handing the
# organization over to Bruno. The database is then inspected to show what was stored.
#
# Usage (with the Compose environment running: docker compose up --detach --wait):
#   scripts/member-administration-demo.sh
#
# Evidence, labelled in the output:
#   SETUP what the laboratory writes directly: Bruno joins as MEMBER through the container's
#         administrator, because invitations do not exist yet (ACC-03, ACC-04);
#   HTTP  what the browser API answered (status and problem code), through real endpoints only;
#   DB    what PostgreSQL holds, read by the container's administrator.
#
# Data is synthetic: Ana and Bruno are created in the local realm for this run and deleted at the
# end (scripts/lib/laboratory-identities.sh). Nothing secret is printed: no cookie, token or password.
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

identity_of() { # identity_of <person>: the platform identity of the session
  browser "$1" "$APP/app/api/v1/session" | sed -n 's/.*"identityId":"\([^"]*\)".*/\1/p'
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
items_of() { printf '%s' "${1% *}" | grep -o '"identityId"' | wc -l | tr -d ' '; }
admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }

echo "== HTTP  Ana and Bruno sign in; Ana creates an organization"
create_laboratory_identities ana bruno
sign_in ana "$(username_of ana)"
sign_in bruno "$(username_of bruno)"
ana=$(identity_of ana)
bruno=$(identity_of bruno)
# Creating an organization requires an Idempotency-Key (ORG-02).
created=$(browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations" \
  -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
  -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
  --data "{\"name\":\"Equipe Demo\",\"slug\":\"equipe-$(date +%s)\"}")
check "HTTP  organization created" 201 "$(status_of "$created")"
org=$(printf '%s' "${created% *}" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')
members="/app/api/v1/organizations/$org/members"
collaborators="/app/api/v1/organizations/$org/collaborators"
audit="/app/api/v1/organizations/$org/audit"

echo "== SETUP Bruno joins as MEMBER (invitations have a laboratory of their own)"
admin "insert into memberships (tenant_id, identity_id, role) values ('$org', '$bruno', 'MEMBER')" >/dev/null

echo "== HTTP  each role sees its own view"
list=$(call ana GET "$members")
check "HTTP  OWNER lists members" 200 "$(status_of "$list")"
check "HTTP  two members listed" 2 "$(items_of "$list")"
check "HTTP  MEMBER cannot read the administrative list" 403 "$(status_of "$(call bruno GET "$members")")"
view=$(call bruno GET "$collaborators")
check "HTTP  MEMBER reads the collaboration view" 200 "$(status_of "$view")"
check "HTTP  collaboration view shows the name from the identity provider (GOV-27)" true \
  "$(printf '%s' "${view% *}" | grep -q '"displayName":"Ana Synthetic"' && echo true || echo false)"
check "HTTP  collaboration view carries no role" 0 \
  "$(printf '%s' "${view% *}" | grep -c '"role"' || true)"

echo "== HTTP  roles change under the matrix and the last-OWNER rule"
check "HTTP  OWNER makes Bruno ADMIN" 200 "$(status_of "$(call ana PATCH "$members/$bruno" '{"role":"ADMIN"}')")"
denied=$(call bruno PATCH "$members/$ana" '{"role":"MEMBER"}')
check "HTTP  ADMIN cannot demote the OWNER" 403 "$(status_of "$denied")"
check "HTTP  problem code" authorization.permission_denied "$(code_of "$denied")"
last=$(call ana DELETE "$members/$ana")
check "HTTP  the only OWNER cannot leave" 409 "$(status_of "$last")"
check "HTTP  problem code" organization.last_owner "$(code_of "$last")"
check "HTTP  OWNER makes Bruno OWNER" 200 "$(status_of "$(call ana PATCH "$members/$bruno" '{"role":"OWNER"}')")"
check "HTTP  Bruno removes Ana" 204 "$(status_of "$(call bruno DELETE "$members/$ana")")"
gone=$(call ana GET "$collaborators")
check "HTTP  Ana's next request to the organization" 404 "$(status_of "$gone")"
check "HTTP  problem code" tenant.not_found "$(code_of "$gone")"
check "HTTP  Ana's session is still valid" 200 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/session")"
check "HTTP  Bruno, now the only OWNER, cannot leave" 409 \
  "$(status_of "$(call bruno DELETE "$members/$bruno")")"

echo "== HTTP  the audit trail (AUD-03)"
# Bruno is the OWNER now and reads the trail; the role changes come with both roles, newest
# first. Ana left: her events keep her identifier and show no current name (decision D5).
changes=$(call bruno GET "$audit?action=membership.role_changed")
check "HTTP  OWNER reads the trail" 200 "$(status_of "$changes")"
check "HTTP  role changes, newest first, with both roles" "ADMIN>OWNER,MEMBER>ADMIN" \
  "$(printf '%s' "${changes% *}" | grep -o '"previousRole":"[A-Z]*","newRole":"[A-Z]*"' \
     | sed 's/"previousRole":"\([A-Z]*\)","newRole":"\([A-Z]*\)"/\1>\2/' | paste -sd, -)"
check "HTTP  Ana left: identifier kept, no current name" 1 \
  "$(printf '%s' "${changes% *}" | grep -o "\"identityId\":\"$ana\",\"currentDisplayName\":null" | sort -u | wc -l | tr -d ' ')"
removal=$(call bruno GET "$audit?action=membership.removed")
check "HTTP  the removal names Bruno by his current name" 1 \
  "$(printf '%s' "${removal% *}" | grep -c '"currentDisplayName":"Bruno Synthetic"')"
check "HTTP  no e-mail and no correlation id in the trail" 0 \
  "$(printf '%s' "${changes% *}${removal% *}" | grep -c -e '@' -e 'correlation')"
bad=$(call bruno GET "$audit?resourceId=ana%40example.com")
check "HTTP  a malformed filter is refused, not an empty page" 400 "$(status_of "$bad")"
check "HTTP  problem code" audit.invalid_filter "$(code_of "$bad")"

echo "== DB    what was stored"
check "DB    one active OWNER: Bruno" "$bruno" \
  "$(admin "select identity_id from memberships where tenant_id = '$org' and role = 'OWNER' and status = 'ACTIVE'")"
check "DB    Ana revoked, end stamped by the database" "REVOKED true" \
  "$(admin "select status || ' ' || (revoked_at >= created_at) from memberships where tenant_id = '$org' and identity_id = '$ana'")"
check "DB    Ana's global identity is kept" 1 "$(admin "select count(*) from identities where id = '$ana'")"
check "DB    display names stored from the realm" "Ana Synthetic|Bruno Synthetic" \
  "$(admin "select string_agg(display_name, '|' order by display_name) from identities where id in ('$ana', '$bruno')")"
check "DB    role changes audited with both roles" "MEMBER>ADMIN,ADMIN>OWNER" \
  "$(admin "select string_agg(previous_role || '>' || new_role, ',' order by occurred_at) from audit_events where tenant_id = '$org' and action = 'membership.role_changed'")"
check "DB    removal audited once, by Bruno" "$bruno" \
  "$(admin "select actor_identity_id from audit_events where tenant_id = '$org' and action = 'membership.removed'")"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
