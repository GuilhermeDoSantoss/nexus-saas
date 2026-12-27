#!/usr/bin/env bash
#
# Laboratory demonstration of the HTTP abuse protection (SEC-02, ADR-019) against the running
# Compose environment, with the production limits of application.yaml and the real identity
# provider: security headers on every surface, the request body limit (413), and the rate limits
# (429 with Retry-After) per person, per service principal, per client address, for anonymous
# callers, for starts of a sign-in and for creating organizations.
#
# Each flood runs at a controlled rate (curl --rate) chosen so that only the limit under test can
# refuse: a person's flood at 60 requests per second stays below the client-address limit (100 per
# second), so every 429 it gets comes from the person's own limit (20 per second after a burst of
# 300). Without the rate control the address limit, charged first, would refuse first and the
# check would pass for the wrong reason (found through the per-limit refusal metric, OBS-02).
#
# Usage (with the Compose environment running: docker compose up --detach --wait):
#   scripts/http-abuse-protection-demo.sh
#
# Run it last, or wait one minute before another laboratory: it spends the sign-in and anonymous
# budgets of this machine's address on purpose, and they refill within a minute.
#
# Evidence, labelled in the output: HTTP, what the application answered. Data is synthetic (Ana and
# Bruno, created in the local realm for this run and deleted at the end, and the sample integration
# client). Nothing secret is printed: no cookie, token or password. Exit status 1 if any check fails.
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

header_of() { # header_of <header> <curl args...>: the value of one response header
  local name=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -o /dev/null -D - "$@" | tr -d '\r' \
    | awk -v n="$(printf '%s' "$name" | tr 'A-Z' 'a-z')" -F': ' 'tolower($1) == n { print $2 }'
}

flood() { # flood <count> <parallelism> <curl args...>: prints "<n200> <n429> <other>"
  local count=$1 parallel=$2
  shift 2
  seq "$count" | xargs -P "$parallel" -I{} curl -sS --noproxy '*' --max-time 30 -o /dev/null \
    -w '%{http_code}\n' "$@" > "$jars/flood"
  counts
}

paced() { # paced <count> <rate per second> <url> <curl args...>: one curl, one request after the
  # other on a reused connection, started at the given rate; prints "<n200> <n429> <other>".
  # Sequential on purpose: curl ignores --rate together with --parallel.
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

token_for() { # token_for <scope>: a Client Credentials token of the sample integration client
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

create_organization() { # create_organization <person>: prints "<status> <Retry-After, if any>"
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
# One token takes 360 s; the seconds the first five took are already discounted.
check "HTTP  Retry-After is the wait for one token, about six minutes" true \
  "$([ "${wait:-0}" -gt 330 ] && [ "${wait:-0}" -le 360 ] && echo true || echo false)"
read -r status _ <<< "$(create_organization bruno)"
check "HTTP  Bruno still creates his" 201 "$status"
check "HTTP  Ana keeps using the product" 200 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/organizations")"

echo "== HTTP  a person is limited by identity: Ana floods, Bruno is unaffected"
cp "$jars/ana" "$jars/ana-flood"
# 600 requests at 60 per second: under the address limit, over the person's sustained 20 per second.
read -r admitted refused other <<< "$(paced 600 60 "$APP/app/api/v1/session" -b "$jars/ana-flood")"
check "HTTP  Ana's flood: some refused with 429 (by her own limit)" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
check "HTTP  Ana's flood: at least the burst (300) admitted" true \
  "$([ "$admitted" -ge 300 ] && echo true || echo false)"
check "HTTP  Ana's flood: nothing but 200 or 429" 0 "$other"
echo "      (600 requests at 60/s: $admitted admitted, $refused refused)"
# The headers of a refused request itself are checked: one probe after the flood can find the
# bucket refilled (20 tokens per second) and prove nothing, so requests go out back to back, without
# pacing, until one is refused (at most 40). Before this loop the two checks below were skipped
# whenever the probe arrived after the refill, which hid the guarantee instead of failing.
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
# 1,200 requests at 90 per second: under the address limit (100/s), over the client's 50/s.
read -r admitted refused other <<< "$(paced 1200 90 \
  "$APP/api/v1/organizations/$(cat /proc/sys/kernel/random/uuid)/projects" \
  -H "Authorization: Bearer $token")"
check "HTTP  the client's flood: some refused with 429 (by its own limit)" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
echo "      (1200 requests at 90/s: $refused refused; the others answered by the API, here 404 for an unlinked organization)"

echo "== HTTP  anonymous callers are limited per address"
# 150 requests at 50 per second: far under the address limit, over the anonymous 2/s after 60.
read -r admitted refused other <<< "$(paced 150 50 "$APP/actuator/health/liveness")"
check "HTTP  probe flood from one address: some refused with 429 (anonymous limit)" true \
  "$([ "$refused" -gt 0 ] && echo true || echo false)"
echo "      (150 requests at 50/s: $admitted admitted, $refused refused)"

echo "== HTTP  starts of a sign-in are limited per address, and a refused start creates no session"
# Each start is also charged to the anonymous limit, which the probe flood above emptied; waiting
# for it to refill (60 at 2 per second) leaves the sign-in limit (30) as the only one that can refuse.
sleep 35
# The headers of the refused start itself are kept: checking a later request would race the refill.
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
