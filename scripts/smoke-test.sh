#!/bin/sh
# HTTP smoke test of the running local environment (compose.yaml): backend probes, deny-by-default
# routes, the error contract (RFC 9457 problem details with a correlation id) and the end-to-end
# token flow against the real Keycloak (client credentials grant).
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

# Asserts the error contract on a live response: status, media type, stable `code` and a
# correlation id that is the same in the header and in the body. The same contract is proven in
# depth by the integration tests; this check exists to catch a deployment in which the packaged
# image (not the test classpath) answers with a container-generated or empty error body.
expect_problem() { # expect_problem <description> <expected status> <expected code> <curl args...>
  description=$1
  expected_status=$2
  expected_code=$3
  shift 3
  response=$(curl -sS --noproxy '*' --max-time 10 -i "$@" | tr -d '\r' || true)
  status=$(printf '%s\n' "$response" | sed -n '1s/^HTTP\/[0-9.]* \([0-9]*\).*/\1/p')
  media_type=$(printf '%s\n' "$response" | sed -n 's/^[Cc]ontent-[Tt]ype: *\([^;]*\).*/\1/p' | head -n 1)
  header_id=$(printf '%s\n' "$response" | sed -n 's/^[Xx]-[Cc]orrelation-[Ii]d: *//p' | head -n 1)
  # First occurrence only: the entries of `details` have a `code` member of their own, after the
  # top-level one.
  code=$(printf '%s\n' "$response" | grep -o '"code":"[^"]*"' | head -n 1 | sed 's/"code":"\(.*\)"/\1/')
  body_id=$(printf '%s\n' "$response" | sed -n 's/.*"correlationId":"\([^"]*\)".*/\1/p' | head -n 1)
  if [ "$status" != "$expected_status" ]; then
    report fail "$description" "expected HTTP $expected_status, got HTTP ${status:-<none>}"
  elif [ "$media_type" != "application/problem+json" ]; then
    report fail "$description" "expected application/problem+json, got ${media_type:-<none>}"
  elif [ "$code" != "$expected_code" ]; then
    report fail "$description" "expected code $expected_code, got ${code:-<none>}"
  elif [ -z "$header_id" ] || [ "$header_id" != "$body_id" ]; then
    report fail "$description" "correlation id differs: header=${header_id:-<none>} body=${body_id:-<none>}"
  else
    report ok "$description" "HTTP $status, $code, correlation id in header and body"
  fi
}

# Asserts the exact `WWW-Authenticate` challenge. It is compared literally because the value is
# fixed by the application: any extra parameter (an error description, a metadata URL) would mean
# the framework's default challenge is back, and that one explains why a token was refused.
expect_challenge() { # expect_challenge <description> <expected value> <curl args...>
  description=$1
  expected=$2
  shift 2
  actual=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -D - "$@" \
    | tr -d '\r' | sed -n 's/^[Ww][Ww][Ww]-[Aa]uthenticate: *//p' | head -n 1)
  if [ "$actual" = "$expected" ]; then
    report ok "$description" "$actual"
  else
    report fail "$description" "expected '$expected', got '${actual:-<none>}'"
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

echo "== Error contract (RFC 9457)"
expect_problem "anonymous request is answered with a problem document" 401 \
  "auth.authentication_required" "$APP_URL/api/v1/smoke"
expect_problem "catch-all denial is answered with a problem document" 401 \
  "auth.authentication_required" "$APP_URL/"
client_id="smoke-test-0123456789"
echoed_id=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -D - \
  -H "X-Correlation-Id: $client_id" "$APP_URL/api/v1/smoke" \
  | tr -d '\r' | sed -n 's/^[Xx]-[Cc]orrelation-[Ii]d: *//p' | head -n 1)
if [ "$echoed_id" = "$client_id" ]; then
  report ok "well-formed client correlation id is preserved" "$echoed_id"
else
  report fail "well-formed client correlation id is preserved" "got ${echoed_id:-<none>}"
fi
# An identifier outside the accepted alphabet must never be reflected: it would end up in log
# lines and in the response of someone else's support ticket.
replaced_id=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -D - \
  -H 'X-Correlation-Id: <script>alert(1)</script>' "$APP_URL/api/v1/smoke" \
  | tr -d '\r' | sed -n 's/^[Xx]-[Cc]orrelation-[Ii]d: *//p' | head -n 1)
if printf '%s' "$replaced_id" \
  | grep -Eq '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'; then
  report ok "malformed client correlation id is replaced" "server generated $replaced_id"
else
  report fail "malformed client correlation id is replaced" "got ${replaced_id:-<none>}"
fi
expect_challenge "anonymous request is challenged with the bare scheme" 'Bearer' \
  "$APP_URL/api/v1/smoke"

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
  expect_problem "valid token is accepted by the integration API" 404 \
    "request.route_not_found" -H "Authorization: Bearer $token" "$APP_URL/api/v1/smoke"
  expect_problem "token with a tampered signature is rejected" 401 \
    "auth.invalid_token" -H "Authorization: Bearer ${token}tampered" "$APP_URL/api/v1/smoke"
  expect_challenge "rejected token is challenged without the reason" \
    'Bearer error="invalid_token"' \
    -H "Authorization: Bearer ${token}tampered" "$APP_URL/api/v1/smoke"
fi

echo
if [ "$failures" -gt 0 ]; then
  echo "smoke test FAILED: $failures check(s) failed"
  exit 1
fi
echo "smoke test passed"
