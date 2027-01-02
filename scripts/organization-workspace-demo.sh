#!/usr/bin/env bash
#
# Laboratory demonstration of the person's organizations (ORG-03): two synthetic people sign in
# through the real identity provider; Ana creates two organizations and Bruno belongs to one of
# them. Through the real browser API (session and CSRF) each lists their own organizations, reads
# one by its route, and Ana renames one under optimistic concurrency (ETag / If-Match). The database
# is then inspected to show what was stored.
#
# Usage (with the Compose environment running: docker compose up --detach --wait):
#   scripts/organization-workspace-demo.sh
#
# Evidence, labelled in the output:
#   SETUP what the laboratory writes directly: Bruno joins as MEMBER through the container's
#         administrator, because invitations do not exist yet (ACC-03, ACC-04);
#   HTTP  what the browser API answered (status, problem code, ETag), through real endpoints only;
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

create_organization() { # create_organization <person> <name>: prints the new organization's id
  browser "$1" -X POST "$APP/app/api/v1/organizations" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
    -H "Content-Type: application/json" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$2\",\"slug\":\"$(printf '%s' "$2" | tr 'A-Z ' 'a-z-')-$(date +%s%N | cut -c10-16)\"}" \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

get() { # get <person> <path> [header]: prints "<body> <status>"
  if [ $# -ge 3 ]; then
    browser "$1" -w ' %{http_code}' "$APP$2" -H "$3"
  else
    browser "$1" -w ' %{http_code}' "$APP$2"
  fi
}

rename() { # rename <person> <path> <name> [If-Match value]: prints "<body> <status>"
  local args=(-w ' %{http_code}' -X PATCH "$APP$2" -H "X-XSRF-TOKEN: $(csrf_of "$1")"
    -H "Content-Type: application/json" --data "{\"name\":\"$3\"}")
  if [ $# -ge 4 ]; then args+=(-H "If-Match: $4"); fi
  browser "$1" "${args[@]}"
}

etag_of() { # etag_of <person> <path>: the ETag header of a read
  browser "$1" -o /dev/null -D - "$APP$2" | tr -d '\r' | sed -n 's/^[Ee][Tt]ag: //p'
}

status_of() { printf '%s' "${1##* }"; }
code_of() { printf '%s' "${1% *}" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p'; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p"; }
count_of() { printf '%s' "${1% *}" | grep -o '"role"' | wc -l | tr -d ' '; }
admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }

echo "== HTTP  Ana and Bruno sign in; Ana creates two organizations"
create_laboratory_identities ana bruno
sign_in ana "$(username_of ana)"
sign_in bruno "$(username_of bruno)"
bruno=$(identity_of bruno)
ana=$(identity_of ana)
alpha=$(create_organization ana "Alpha Demo")
beta=$(create_organization ana "Beta Demo")
check "HTTP  two organizations created" 2 "$(printf '%s\n%s\n' "$alpha" "$beta" | grep -c .)"

echo "== SETUP Bruno joins Alpha as MEMBER (invitations have a laboratory of their own)"
admin "insert into memberships (tenant_id, identity_id, role) values ('$alpha', '$bruno', 'MEMBER')" >/dev/null

echo "== HTTP  each person lists only their own organizations"
mine=$(get ana /app/api/v1/organizations)
check "HTTP  Ana lists her organizations" 200 "$(status_of "$mine")"
check "HTTP  Ana sees at least Alpha and Beta" true \
  "$(printf '%s' "$mine" | grep -q "$alpha" && printf '%s' "$mine" | grep -q "$beta" && echo true || echo false)"
theirs=$(get bruno /app/api/v1/organizations)
check "HTTP  Bruno sees Alpha" true "$(printf '%s' "$theirs" | grep -q "$alpha" && echo true || echo false)"
check "HTTP  Bruno does not see Beta" false "$(printf '%s' "$theirs" | grep -q "$beta" && echo true || echo false)"

echo "== HTTP  the organization is the one in the route, authorized on every request"
read_alpha=$(get bruno "/app/api/v1/organizations/$alpha")
check "HTTP  Bruno reads Alpha" 200 "$(status_of "$read_alpha")"
check "HTTP  with his role in Alpha" MEMBER "$(field_of "$read_alpha" role)"
check "HTTP  Bruno cannot read Beta" 404 "$(status_of "$(get bruno "/app/api/v1/organizations/$beta")")"
spoofed=$(get bruno "/app/api/v1/organizations/$alpha" "X-Tenant-ID: $beta")
check "HTTP  an X-Tenant-ID header changes nothing" "$alpha" "$(field_of "$spoofed" id)"

echo "== HTTP  Ana renames Alpha under optimistic concurrency"
path="/app/api/v1/organizations/$alpha"
check "HTTP  ETag names the version and Ana's role (API-04)" '"0.owner"' "$(etag_of ana "$path")"
check "HTTP  If-Match is required (API-04)" 428 "$(status_of "$(rename ana "$path" "Alpha Renomeada")")"
check "HTTP  If-Match: * names no version (API-04)" 428 "$(status_of "$(rename ana "$path" "Alpha Renomeada" '*')")"
check "HTTP  If-Match that is not valid syntax (API-04)" 400 "$(status_of "$(rename ana "$path" "Alpha Renomeada" '"0.owner" "1.owner"')")"
check "HTTP  a list without the current tag (API-04)" 412 "$(status_of "$(rename ana "$path" "Alpha Renomeada" 'W/"0.owner", "7.owner"')")"
check "HTTP  Bruno (MEMBER) cannot rename, whatever If-Match says" 403 "$(status_of "$(rename bruno "$path" "Alpha Bruno")")"
renamed=$(rename ana "$path" "Alpha Renomeada" '"7.owner", "0.owner"')
check "HTTP  Ana renames with a list holding the current tag" 200 "$(status_of "$renamed")"
check "HTTP  the new name is answered" "Alpha Renomeada" "$(field_of "$renamed" name)"
check "HTTP  ETag advanced" '"1.owner"' "$(etag_of ana "$path")"
stale=$(rename ana "$path" "Alpha Antiga" '"0.owner"')
check "HTTP  a second change from the old version" 412 "$(status_of "$stale")"
check "HTTP  problem code" organization.version_mismatch "$(code_of "$stale")"

echo "== HTTP  eight renames from the same tag at once (API-04)"
# Each request reads a copy of Ana's cookie jar and writes none, so the parallel requests cannot
# corrupt it. PostgreSQL decides: the update compares the version and writes in one statement.
cp "$jars/ana" "$jars/ana-race"
for i in 1 2 3 4 5 6 7 8; do
  curl -sS --noproxy '*' --max-time 30 -b "$jars/ana-race" -o /dev/null -w '%{http_code}' \
    -X PATCH "$APP$path" -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
    -H 'If-Match: "1.owner"' --data "{\"name\":\"Alpha Corrida $i\"}" > "$jars/race.$i" &
done
wait
race=$(cat "$jars"/race.* | fold -w3 | sort | uniq -c | awk '{ printf "%s×%s ", $1, $2 }')
check "HTTP  exactly one confirmed, seven failed preconditions" "1×200 7×412 " "$race"
check "HTTP  the next reader gets the new tag" '"2.owner"' "$(etag_of ana "$path")"
check "HTTP  without the CSRF token" 403 "$(browser ana -o /dev/null -w '%{http_code}' -X PATCH "$APP$path" \
  -H "Content-Type: application/json" -H 'If-Match: "1.owner"' --data '{"name":"Sem CSRF"}')"

echo "== DB    what was stored"
check "DB    one rename per confirmed change: version 2, a name from the race" "2 true" \
  "$(admin "select version || ' ' || (name like 'Alpha Corrida %') from tenants where id = '$alpha'")"
check "DB    slug unchanged" "alpha-demo" \
  "$(admin "select regexp_replace(slug, '-[0-9]+$', '') from tenants where id = '$alpha'")"
check "DB    two renames audited, both by Ana, none for the refused requests" "2 $ana" \
  "$(admin "select count(*) || ' ' || string_agg(distinct actor_identity_id::text, ',') from audit_events where tenant_id = '$alpha' and action = 'organization.renamed'")"
check "DB    Beta untouched" "Beta Demo 0" "$(admin "select name || ' ' || version from tenants where id = '$beta'")"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
