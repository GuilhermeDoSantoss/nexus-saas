#!/bin/sh
# HTTP smoke test of the running local environment (compose.yaml): backend probes, deny-by-default
# routes, the pages of the interface as the packaged image serves them, the error contract (RFC
# 9457 problem details with a correlation id), the end-to-end token flow against the real Keycloak
# (client credentials grant) and the browser login through the backend-for-frontend (authorization
# code with PKCE, session, CSRF, logout), signing in as the synthetic person of the local realm.
#
# Reads ports, the sample service principal secret and the synthetic person's password from `.env`.
# It never prints a secret, a token or a cookie value. Exit status is non-zero when any check fails.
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
expect_status "unknown route is denied to anonymous callers" 401 "$APP_URL/console"
expect_status "sensitive actuator endpoint is denied" 401 "$APP_URL/actuator/env"
expect_status "integration API rejects a request without token" 401 "$APP_URL/api/v1/smoke"
expect_status "anonymous POST is denied" 401 -X POST "$APP_URL/console/api/v1/organizations"

echo "== Error contract (RFC 9457)"
expect_problem "anonymous request is answered with a problem document" 401 \
  "auth.authentication_required" "$APP_URL/api/v1/smoke"
# The address of the payment provider (PAY-05) is open to anyone and believes nobody: without the
# provider's proof over the body there is no notification.
expect_problem "a payment notification without the provider's proof is refused" 401 \
  "auth.authentication_required" -X POST -H "Content-Type: application/json" \
  --data '{"id":"ORDE_SMOKE","reference_id":"smoke"}' "$APP_URL/webhooks/payments/pagbank"
expect_problem "catch-all denial is answered with a problem document" 401 \
  "auth.authentication_required" "$APP_URL/console"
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

echo "== Interface (pages and their files, served by the application)"
# What the integration tests prove with a fixture, checked here on the packaged image with the real
# build output: the pages are there, every file they load is there, and the content security
# policy of documents is the one the pages were written and tested under.
header_of() { # header_of <name> <curl args...>: first value of a response header
  name=$1
  shift
  curl -sS --noproxy '*' --max-time 10 -o /dev/null -D - "$@" \
    | tr -d '\r' | grep -i "^$name:" | head -n 1 | sed 's/^[^:]*: *//'
}
# Every address of the page catalog (StaticPage in the backend, PAGES in the Vite configuration).
# The documents are public and carry no data: what a page shows comes from the API, which asks for
# the session. A page added to the catalog is added here, so that the packaged image is proven to
# serve it: an image built from an older tree answers 401 for an address its catalog does not
# have, as it does for any address outside the catalog.
pages="/ /home /organizations /new-organization /overview /projects /project /members /plan /audit /settings /invitation"
for page in $pages; do
  expect_status "page $page is served" 200 "$APP_URL$page"
done
expect_status "a build file name is not an address" 401 "$APP_URL/index.html"
expect_status "the pages are read-only" 401 -X POST "$APP_URL/"
# The same text the frontend's development server sends; the build fails when the application's
# differs from it (PageContentSecurityPolicyTest), so this compares the image with both.
expected_policy=$(sed -n 's/^export const DOCUMENT_CONTENT_SECURITY_POLICY = "\(.*\)";$/\1/p' \
  frontend/content-security-policy.js)
for page in $pages; do
  policy=$(header_of 'Content-Security-Policy' "$APP_URL$page")
  if [ -n "$expected_policy" ] && [ "$policy" = "$expected_policy" ]; then
    report ok "page $page carries the content security policy of documents" "script-src 'self', no inline"
  else
    report fail "page $page carries the content security policy of documents" "got '${policy:-<none>}'"
  fi
done
page_cache=$(header_of 'Cache-Control' "$APP_URL/")
if [ "$page_cache" = "no-cache" ] && [ -n "$(header_of 'ETag' "$APP_URL/")" ]; then
  report ok "a page is revalidated before reuse" "no-cache with an entity tag"
else
  report fail "a page is revalidated before reuse" "Cache-Control '${page_cache:-<none>}'"
fi
assets=$(for page in $pages; do
  curl -sS --noproxy '*' --max-time 10 "$APP_URL$page" | grep -o '"/assets/[^"]*"' | tr -d '"'
done | sort -u)
asset_count=$(printf '%s\n' "$assets" | grep -c . || true)
missing=0
for asset in $assets; do
  status=$(curl -sS --noproxy '*' --max-time 10 -o /dev/null -w '%{http_code}' "$APP_URL$asset" || true)
  cache=$(header_of 'Cache-Control' "$APP_URL$asset")
  case "$status $cache" in
    "200 "*immutable*) ;;
    *) missing=$((missing + 1)) ;;
  esac
done
if [ "$asset_count" -gt 0 ] && [ "$missing" -eq 0 ]; then
  report ok "every file the pages load is served and cached as immutable" "$asset_count files"
else
  report fail "every file the pages load is served and cached as immutable" \
    "$missing of $asset_count missing or not immutable"
fi

# The same refusal, asked for by a person who opened the address in a browser: a page of the
# interface, with the status and under the policy of the pages, and the support code filled in. The
# probes above ask for no format and are answered with JSON, which is the other half of the rule.
expect_error_page() { # expect_error_page <description> <status> <title> <address>
  description=$1
  answer=$(curl -sS --noproxy '*' --max-time 10 -i -H 'Accept: text/html,*/*;q=0.8' "$4" \
    | tr -d '\r' || true)
  status=$(printf '%s\n' "$answer" | sed -n '1s/^[^ ]* \([0-9]*\).*/\1/p')
  policies=$(printf '%s\n' "$answer" | grep -ci '^content-security-policy:' || true)
  policy=$(printf '%s\n' "$answer" | sed -n 's/^[Cc]ontent-[Ss]ecurity-[Pp]olicy: *//p' | head -n 1)
  if [ "$status" != "$2" ]; then
    report fail "$description" "expected HTTP $2, got HTTP ${status:-<none>}"
  elif ! printf '%s\n' "$answer" | grep -q "<title>$3"; then
    report fail "$description" "the page titled '$3' was not served"
  elif [ "$policies" != 1 ] || [ "$policy" != "$expected_policy" ]; then
    report fail "$description" "$policies policies, the first '${policy:-<none>}'"
  elif printf '%s\n' "$answer" | grep -q '{{'; then
    report fail "$description" "the support code was not filled in"
  else
    report ok "$description" "HTTP $status, page '$3'"
  fi
}
expect_error_page "an address that does not exist is a page for a person" 401 \
  "Página não encontrada" "$APP_URL/console"
expect_error_page "a refused sign-in is a page for a person" 401 \
  "Não foi possível concluir a entrada" "$APP_URL/login/oauth2/code/keycloak?state=smoke&code=smoke"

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
# request_token <scope or empty> <client secret>: the raw token endpoint response. The secret is
# passed through --data-urlencode and never printed.
request_token() {
  if [ -n "$1" ]; then
    set -- --data-urlencode "scope=$1" --data-urlencode "client_secret=$2"
  else
    set -- --data-urlencode "client_secret=$2"
  fi
  curl -sS --noproxy '*' --max-time 10 -w '\n%{http_code}' \
    --data-urlencode "grant_type=client_credentials" \
    --data-urlencode "client_id=nexus-integration-sample" \
    "$@" "$REALM_URL/protocol/openid-connect/token" || true
}
access_token_of() { sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'; }
# Claims of a token (payload only, base64url-decoded); the signature is never shown.
claims_of() {
  payload=$(printf '%s' "$1" | cut -d. -f2 | tr '_-' '/+')
  while [ $((${#payload} % 4)) -ne 0 ]; do payload="$payload="; done
  printf '%s' "$payload" | base64 -d 2>/dev/null || true
}

token=$(request_token "" "${NEXUS_M2M_CLIENT_SECRET:-}" | access_token_of)
scoped_token=$(request_token "projects:read tasks:read" "${NEXUS_M2M_CLIENT_SECRET:-}" \
  | access_token_of)

if [ -z "$token" ] || [ -z "$scoped_token" ]; then
  report fail "service principal obtains access tokens" "no access_token in a response"
else
  report ok "service principal obtains access tokens" "with and without scopes, not printed"

  # Least privilege of the realm (IAM-01): the API audience only, no roles, no network data.
  claims=$(claims_of "$token")
  case "$claims" in
    *realm_access* | *resource_access* | *clientAddress* | *clientHost* | *email* | *account*)
      report fail "token carries only the claims the API needs" "unexpected claim present" ;;
    *'"aud":"nexus-api"'*)
      report ok "token carries only the claims the API needs" "aud nexus-api, no roles or address" ;;
    *) report fail "token carries only the claims the API needs" "audience is not nexus-api" ;;
  esac
  scoped_claims=$(claims_of "$scoped_token")
  case "$scoped_claims" in
    *'"scope":"projects:read tasks:read"'* | *'"scope":"tasks:read projects:read"'*)
      report ok "requested read scopes are issued" "projects:read and tasks:read" ;;
    *) report fail "requested read scopes are issued" "scope claim does not hold both" ;;
  esac

  # 403 (not 401): the token is accepted, but this operation of the integration API is not
  # declared (IAM-03, deny by default).
  expect_problem "valid token without scope reaches nothing" 403 \
    "auth.access_denied" -H "Authorization: Bearer $token" "$APP_URL/api/v1/smoke"
  expect_challenge "missing capability is challenged as insufficient scope" \
    'Bearer error="insufficient_scope"' -H "Authorization: Bearer $token" "$APP_URL/api/v1/smoke"
  # The project reads are declared (API-07), but the organization comes from the client's link
  # (IAM-05): a token holding every read scope reaches no organization it is not linked to.
  expect_problem "fully scoped token reaches no organization it is not linked to" 404 \
    "tenant.not_found" -H "Authorization: Bearer $scoped_token" \
    "$APP_URL/api/v1/organizations/6f1c2a43-8a8e-4d3b-9a50-3c0b9e2f4a11/projects"
  expect_problem "token with a tampered signature is rejected" 401 \
    "auth.invalid_token" -H "Authorization: Bearer ${token}tampered" "$APP_URL/api/v1/smoke"
  expect_challenge "rejected token is challenged without the reason" \
    'Bearer error="invalid_token"' \
    -H "Authorization: Bearer ${token}tampered" "$APP_URL/api/v1/smoke"
  # The browser surface authenticates with its session cookie only: a bearer token is ignored.
  expect_status "bearer token does not authenticate the browser surface" 401 \
    -H "Authorization: Bearer $scoped_token" "$APP_URL/app/api/v1/session"
fi

# The provider refuses what the realm does not grant (IAM-01).
not_granted=$(request_token "projects:write" "${NEXUS_M2M_CLIENT_SECRET:-}" | tail -n 1)
if [ "$not_granted" = 400 ]; then
  report ok "a scope the client was not granted is refused by the provider" "HTTP 400 invalid_scope"
else
  report fail "a scope the client was not granted is refused by the provider" "got $not_granted"
fi
wrong_secret=$(request_token "" "wrong-$(date +%s)" | tail -n 1)
if [ "$wrong_secret" = 401 ]; then
  report ok "a wrong client secret obtains no token" "HTTP 401"
else
  report fail "a wrong client secret obtains no token" "got $wrong_secret"
fi

echo "== Browser login (authorization code + PKCE through the backend-for-frontend)"
# Same host name as the redirect URI registered in the realm: cookies are kept per host, and the
# provider sends the browser back to localhost. Curl, like browsers, treats http://localhost as a
# secure context, so the Secure session cookie is stored and sent.
BROWSER_APP_URL="http://localhost:${NEXUS_HTTP_PORT:-8080}"
jars=$(mktemp -d)
trap 'rm -rf "$jars"' EXIT
browser() { # browser <curl args...>: one browser, cookies kept across calls, redirects not followed
  curl -sS --noproxy '*' --max-time 15 -c "$jars/cookies" -b "$jars/cookies" "$@"
}
cookie_value() { # cookie_value <name>: value from the jar, never printed by the callers
  awk -v name="$1" '$6 == name { value = $7 } END { print value }' "$jars/cookies" 2>/dev/null
}

authorization=$(browser -o /dev/null -w '%{redirect_url}' "$BROWSER_APP_URL/oauth2/authorization/keycloak" || true)
case "$authorization" in
  "$REALM_URL/protocol/openid-connect/auth?"*code_challenge_method=S256*)
    report ok "login redirects to the provider with a PKCE challenge" "S256, state and nonce" ;;
  *)
    report fail "login redirects to the provider with a PKCE challenge" "unexpected redirect" ;;
esac

login_page=$(browser "$authorization" || true)
login_action=$(printf '%s' "$login_page" | tr -d '\n' \
  | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
if [ -z "$login_action" ]; then
  report fail "provider shows its sign-in form" "form not found"
else
  report ok "provider shows its sign-in form" "kc-form-login"
fi

callback=$(browser -o /dev/null -w '%{redirect_url}' \
  --data-urlencode "username=ana.synthetic" \
  --data-urlencode "password=${NEXUS_SYNTHETIC_USER_PASSWORD:-}" \
  --data-urlencode "credentialId=" \
  "${login_action:-$REALM_URL}" || true)
case "$callback" in
  "$BROWSER_APP_URL/login/oauth2/code/keycloak?"*)
    report ok "synthetic person signs in and is sent back to the application" "code received, not printed" ;;
  *)
    report fail "synthetic person signs in and is sent back to the application" "no callback redirect" ;;
esac

session_before=$(cookie_value NEXUS_SESSION)
after_login=$(browser -o /dev/null -w '%{http_code} %{redirect_url}' "${callback:-$BROWSER_APP_URL/login/oauth2/code/keycloak}" || true)
if [ "$after_login" = "302 $BROWSER_APP_URL/home" ]; then
  report ok "callback establishes the session" "302 to the start page"
else
  report fail "callback establishes the session" "got ${after_login%% *}"
fi
session_after=$(cookie_value NEXUS_SESSION)
if [ -n "$session_after" ] && [ "$session_after" != "$session_before" ]; then
  report ok "session id changes on login" "session fixation prevented"
else
  report fail "session id changes on login" "same or missing session cookie"
fi

session_body=$(browser -w '\n%{http_code}' "$BROWSER_APP_URL/app/api/v1/session" || true)
session_status=$(printf '%s' "$session_body" | tail -n 1)
if [ "$session_status" = 200 ] \
  && printf '%s' "$session_body" | grep -Eq '"identityId":"[0-9a-f-]{36}"' \
  && ! printf '%s' "$session_body" | grep -q 'eyJ'; then
  report ok "session endpoint returns the registered identity and no token" "200"
else
  report fail "session endpoint returns the registered identity and no token" "got $session_status"
fi

expect_problem "logout without the CSRF token is refused" 403 "auth.csrf_rejected" \
  -c "$jars/cookies" -b "$jars/cookies" -X POST "$BROWSER_APP_URL/app/logout"
logout_status=$(browser -o /dev/null -w '%{http_code}' -X POST \
  -H "X-XSRF-TOKEN: $(cookie_value XSRF-TOKEN)" "$BROWSER_APP_URL/app/logout" || true)
if [ "$logout_status" = 204 ]; then
  report ok "logout with the CSRF token ends the local session" "204"
else
  report fail "logout with the CSRF token ends the local session" "got $logout_status"
fi
expect_status "the ended session no longer authenticates" 401 \
  -b "NEXUS_SESSION=$session_after" "$BROWSER_APP_URL/app/api/v1/session"

echo
if [ "$failures" -gt 0 ]; then
  echo "smoke test FAILED: $failures check(s) failed"
  exit 1
fi
echo "smoke test passed"
