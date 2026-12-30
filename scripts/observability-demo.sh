#!/usr/bin/env bash
#
# Laboratory demonstration of the observability profile (OBS-01 to OBS-07) against the running
# Compose environment: real requests go through the application, and each signal is then read
# where an operator would read it.
#
#   metrics: Prometheus has the RED, pool, JVM and application meters, with bounded labels only;
#   traces:  a request is found in Tempo by the correlation id its client received, even a 401,
#            which is logged at DEBUG and so not in the default logs (OBS-07, item a);
#   logs:    the same request's structured log line is in Loki, joined by correlation and trace id;
#            no credential, JWT or e-mail address appears in any line Loki holds (OBS-01);
#   Grafana: the four dashboards and the three data sources are provisioned, as code;
#   alerts:  the twelve rules are loaded, each with its runbook, and the stack scrapes its own five
#            components. That each alert really fires, and when, is measured by
#            scripts/observability-alerts-demo.sh.
#
# It prepares everything it reads: a person created for this run signs in and uses the product, so
# the result does not depend on another laboratory having run before.
#
# Usage, with the observability profile running and NEXUS_OTLP_ENABLED=true in .env:
#   docker compose --profile observability up --detach --wait
#   scripts/observability-demo.sh
#
# Evidence, labelled in the output: HTTP (the application), PROM (Prometheus), TEMPO, LOKI,
# GRAFANA. Nothing secret is printed. Exit status 1 if any check fails.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
PROM="http://localhost:${PROMETHEUS_PORT:-9090}"
GRAFANA="http://localhost:${GRAFANA_PORT:-3000}"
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

get() { curl -sS --noproxy '*' --max-time 15 "$@"; }
prom() { get -G "$PROM/api/v1/query" --data-urlencode "query=$1"; }
series() { prom "$1" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["data"]["result"]))'; }
browser() { # browser <person> <curl args...>: one cookie jar per person
  local person=$1
  shift
  get -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <person> <username>
  local authorization action callback
  authorization=$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")
  action=$(browser "$1" "$authorization" | tr -d '\n' \
    | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
  callback=$(browser "$1" -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
    "$action")
  browser "$1" -o /dev/null "$callback"
}

csrf_of() { awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1"; }
proxy() { get -G "$GRAFANA/api/datasources/proxy/uid/$1" "${@:2}"; }

echo "== HTTP  real requests, each with a correlation id chosen here"
# Shaped so the log redactor (OBS-01) leaves it alone, as it does with real correlation ids: no run
# of 13 or more digits (one in ten passes the check digit of a card number) and not 43 characters
# long (an invitation token). Either would hide the line this script looks for.
letters() { od -An -N12 -tu1 /dev/urandom | tr -s ' \n' '\n' | awk 'NF { printf "%c", 97 + $1 % 26 }'; }
unauthenticated="obs-demo-anonymous-$(letters)"
logged="obs-demo-forbidden-$(letters)"
check "HTTP  an anonymous read of the session answers 401" 401 \
  "$(get -o /dev/null -w '%{http_code}' -H "X-Correlation-Id: $unauthenticated" "$APP/app/api/v1/session")"
# A 403 is logged at WARN, so it has a log line to find (a 401 is logged at DEBUG only).
check "HTTP  a logout without the CSRF token answers 403" 403 \
  "$(get -o /dev/null -w '%{http_code}' -X POST -H "X-Correlation-Id: $logged" "$APP/app/logout")"
for _ in $(seq 20); do get -o /dev/null "$APP/actuator/health/liveness"; done

echo "== HTTP  a person of this run signs in and creates an organization"
create_laboratory_identities ana
sign_in ana "$(username_of ana)"
# Route templates exist in the metrics only for requests that reached a controller: a 401 stops
# before it. These two requests give the checks below their own data.
check "HTTP  the session of a signed-in person answers 200" 200 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/session")"
check "HTTP  an organization is created" 201 \
  "$(browser ana -o /dev/null -w '%{http_code}' -X POST "$APP/app/api/v1/organizations" \
    -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"Observabilidade\",\"slug\":\"observabilidade-$laboratory_run\"}")"

echo "== PROM  metrics pushed by the application through the collector (wait for one push, 15 s)"
sleep 35
check "PROM  HTTP server timer, per route template" true \
  "$([ "$(series 'http_server_requests_seconds_count{uri="/app/api/v1/session"}')" -gt 0 ] && echo true || echo false)"
check "PROM  latency histogram for p95" true \
  "$([ "$(series 'http_server_requests_seconds_bucket')" -gt 0 ] && echo true || echo false)"
check "PROM  connection pool" true "$([ "$(series 'hikaricp_connections_active')" -gt 0 ] && echo true || echo false)"
check "PROM  JVM and process" true "$([ "$(series 'jvm_memory_used_bytes')" -gt 0 ] && echo true || echo false)"
check "PROM  problems by status and code" true \
  "$([ "$(series 'nexus_http_problems_total{code="auth.authentication_required"}')" -gt 0 ] && echo true || echo false)"
check "PROM  the organization is counted as a business event" true \
  "$([ "$(series 'nexus_audit_events_total{action="organization.provisioned"} > 0')" -gt 0 ] && echo true || echo false)"
check "PROM  a refusal counter for each of the nine limits, from zero" 9 \
  "$(series 'nexus_rate_limit_refused_total')"
check "PROM  the migration lock is reported, and free" 1 "$(series 'nexus_migration_lock_held == 0')"
check "PROM  no payment is without an outcome for too long" 1 "$(series 'nexus_payments_overdue == 0')"
check "PROM  the reconciliation of payments runs, and its rounds end well" true \
  "$([ "$(series 'tasks_scheduled_execution_seconds_count{code_namespace=~".*PaymentReconciliationJob",outcome="SUCCESS"} > 0')" -gt 0 ] && echo true || echo false)"
check "PROM  the stack scrapes the application's metrics and its own five components" 6 \
  "$(series 'up == 1')"
check "PROM  no series carries a tenant, identity or user label" 0 \
  "$(prom '{__name__=~"nexus_.*|http_server_requests_seconds_count"}' | python3 -c '
import json,re,sys
bad=[m for s in json.load(sys.stdin)["data"]["result"] for m in s["metric"] if re.match(r"(?i)(tenant|identity|user|project_?id)", m)]
print(len(bad))')"
check "PROM  no route label holds a real identifier" 0 \
  "$(prom 'http_server_requests_seconds_count' | python3 -c '
import json,re,sys
ids=[s["metric"].get("uri","") for s in json.load(sys.stdin)["data"]["result"] if re.search(r"[0-9a-f]{8}-[0-9a-f]{4}-", s["metric"].get("uri",""))]
print(len(ids))')"

echo "== TEMPO the 401 is found by the correlation id its client received (OBS-07, item a)"
found=0
for _ in 1 2 3 4; do
  now=$(date +%s)
  found=$(proxy tempo/api/search --data-urlencode "q={ span.nexus.correlation_id = \"$unauthenticated\" }" \
    --data-urlencode "start=$((now - 900))" --data-urlencode "end=$now" \
    | python3 -c 'import json,sys; print(len(json.load(sys.stdin).get("traces",[])))')
  [ "$found" != 0 ] && break
  sleep 10
done
check "TEMPO one trace for the correlation id of the 401" 1 "$found"

echo "== LOKI the logged request is in Loki, joined by correlation id and trace id"
lines=0
# Up to 80 s: the line goes through the file, the collector's queue and Loki's ingester.
for _ in 1 2 3 4 5 6 7 8; do
  lines=$(proxy loki/loki/api/v1/query_range --data-urlencode "query={service_name=\"nexus-backend\"} | correlationId=\"$logged\"" \
    --data-urlencode 'limit=10' | python3 -c 'import json,sys; print(sum(len(s["values"]) for s in json.load(sys.stdin)["data"]["result"]))')
  [ "$lines" != 0 ] && break
  sleep 10
done
check "LOKI  the request's log line is found by its correlation id" true \
  "$([ "$lines" -gt 0 ] && echo true || echo false)"
check "LOKI  no credential, token or e-mail address in the last hour of logs" 0 \
  "$(proxy loki/loki/api/v1/query_range --data-urlencode 'query={service_name="nexus-backend"} |~ "(?i)(bearer [a-z0-9]|eyJ[A-Za-z0-9_-]{8,}\\.|password=[^\\[]|[a-z0-9._%+-]{2,}@[a-z0-9-]+\\.)"' \
    --data-urlencode "start=$(( $(date +%s) - 3600 ))000000000" --data-urlencode 'limit=100' \
    | python3 -c 'import json,sys; print(sum(len(s["values"]) for s in json.load(sys.stdin)["data"]["result"]))')"

echo "== GRAFANA dashboards and data sources, provisioned as code"
check "GRAFANA four Nexus dashboards" 4 \
  "$(get "$GRAFANA/api/search?tag=nexus&type=dash-db" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)))')"
check "GRAFANA Prometheus, Tempo and Loki data sources" "loki prometheus tempo" \
  "$(get "$GRAFANA/api/datasources" | python3 -c 'import json,sys; print(" ".join(sorted(d["uid"] for d in json.load(sys.stdin))))')"

echo "== PROM  alert rules loaded, each with its runbook"
check "PROM  fourteen alert rules" 14 \
  "$(get "$PROM/api/v1/rules" | python3 -c 'import json,sys; print(sum(len(g["rules"]) for g in json.load(sys.stdin)["data"]["groups"]))')"
check "PROM  every rule names a runbook" 0 \
  "$(get "$PROM/api/v1/rules" | python3 -c '
import json,sys
print(sum(1 for g in json.load(sys.stdin)["data"]["groups"] for r in g["rules"] if not r.get("annotations",{}).get("runbook_url")))')"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
