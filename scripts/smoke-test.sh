#!/bin/sh
# HTTP smoke test of the running local environment (compose.yaml): backend probes, deny-by-default
# routes and the end-to-end token flow against the real Keycloak (client credentials grant).
#
# Reads ports and the sample service principal secret from `.env`. It never prints a secret or a
# token. Exit status is non-zero when any check fails.
set -eu

cd "$(dirname "$0")/.."

if [ -f .env ]; then
  set -a
  . ./.env
  set +a
fi

APP_URL="http://127.0.0.1:${NEXUS_HTTP_PORT:-8080}"
IDP_URL="http://localhost:${KEYCLOAK_PORT:-8081}"
REALM_URL="$IDP_URL/realms/nexus"
failures=0

report() { # report <ok|fail> <description> <detail>
  if [ "$1" = ok ]; then
    printf 'PASS  %s (%s)\n' "$2" "$3"
  else
    printf 'FAIL  %s (%s)\n' "$2" "$3"
    failures=$((failures + 1))
  fi
}

expect_status() { # expect_status <description> <expected> <curl args...>
  description=$1
  expected=$2
  shift 2
  actual=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -w '%{http_code}' "$@" || true)
  if [ "$actual" = "$expected" ]; then
    report ok "$description" "HTTP $actual"
  else
    report fail "$description" "expected HTTP $expected, got HTTP $actual"
  fi
}

echo "== Backend probes"
expect_status "aggregate health is public" 200 "$APP_URL/actuator/health"
expect_status "liveness probe is up" 200 "$APP_URL/actuator/health/liveness"
expect_status "readiness probe is up (database reachable)" 200 "$APP_URL/actuator/health/readiness"

echo "== Deny by default"
expect_status "unknown route is denied to anonymous callers" 401 "$APP_URL/"
expect_status "sensitive actuator endpoint is denied" 401 "$APP_URL/actuator/env"
expect_status "integration API rejects a request without token" 401 "$APP_URL/api/v1/smoke"
expect_status "anonymous POST is denied" 401 -X POST "$APP_URL/app/api/v1/organizations"

echo "== Identity provider"
expect_status "realm discovery document is served" 200 "$REALM_URL/.well-known/openid-configuration"
issuer=$(curl -sS --noproxy '*' --max-time 10 "$REALM_URL/.well-known/openid-configuration" \
  | sed -n 's/.*"issuer":"\([^"]*\)".*/\1/p')
if [ "$issuer" = "$REALM_URL" ]; then
  report ok "issuer is the fixed public URL" "$issuer"
else
  report fail "issuer is the fixed public URL" "expected $REALM_URL, got ${issuer:-<none>}"
fi

echo "== Token flow (client credentials -> integration API)"
token=$(curl -sS --noproxy '*' --max-time 10 \
  --data-urlencode "grant_type=client_credentials" \
  --data-urlencode "client_id=nexus-integration-sample" \
  --data-urlencode "client_secret=${NEXUS_M2M_CLIENT_SECRET:-}" \
  "$REALM_URL/protocol/openid-connect/token" \
  | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')

if [ -z "$token" ]; then
  report fail "service principal obtains an access token" "no access_token in the response"
else
  report ok "service principal obtains an access token" "token received, not printed"
  # 404 (not 401): the token was accepted and the request reached the dispatcher; no business
  # route exists yet.
  expect_status "valid token is accepted by the integration API" 404 \
    -H "Authorization: Bearer $token" "$APP_URL/api/v1/smoke"
  expect_status "token with a tampered signature is rejected" 401 \
    -H "Authorization: Bearer ${token}tampered" "$APP_URL/api/v1/smoke"
fi

echo
if [ "$failures" -gt 0 ]; then
  echo "smoke test FAILED: $failures check(s) failed"
  exit 1
fi
echo "smoke test passed"
