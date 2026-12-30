#!/usr/bin/env bash
#
# Laboratory measurement of the alerts (OBS-07): provokes each symptom on the running Compose
# environment and measures how long Prometheus takes to raise the alert and to clear it after
# recovery. The rules themselves are proved with synthetic series in the gate
# (AlertRulesIntegrationTest); this script proves what synthetic series cannot, that the metrics
# exist under the names the rules query and that the whole path delivers them in time.
#
# Usage, with the observability profile running and NEXUS_OTLP_ENABLED=true in .env:
#   scripts/observability-alerts-demo.sh                 # every group, about an hour
#   scripts/observability-alerts-demo.sh requests        # one group (or several)
#
# Groups, in this order because each one disturbs the environment in a different way:
#   requests     first burst of refusals after a restart, refused tokens, migration lock left taken,
#                Tempo stopped, telemetry lost: independent symptoms, provoked together;
#   database     the projects table locked by another session: pool, server errors and latency;
#   payments     a card charged at a provider that stops answering, and a reconciliation that cannot read
#                what it has to ask (PAY-06); no money exists, the provider is the simulated one;
#   treatment    two cards whose answer was lost, settled by an operator of payments with the SQL of
#                the runbooks: one charge that the application fails to apply, and one that appears
#                after the payment was closed (PAY-06);
#   application  the application stopped, then restarted repeatedly.
#
# What it does to the environment: restarts the application, stops Tempo, marks Liquibase's lock as
# taken, locks a table at a time, makes payments older than they are, has the simulated provider
# stop answering for a while and registers one operator, disabled at the end. Everything is put back,
# also when interrupted. Laboratory environment only: while it runs, the application really is
# unavailable.
#
# NexusPaymentChecksFailing looks three hours back, so it stays lit that long after "treatment", and
# this script refuses to start over a lit alert. To run it again before that, start from an empty
# Prometheus: docker compose --profile observability down --volumes.
#
# "Fired" means visible in Prometheus and Grafana. Nothing is delivered to anyone: no Alertmanager
# and no external channel exist in this project, and the script checks that this is still the case.
#
# Evidence: ALERT lines with the measured time from the symptom, next to the expected range. Nothing
# secret is printed. Exit status 1 if any check fails.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh
# shellcheck source=scripts/lib/runbook.sh
. scripts/lib/runbook.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
PROM="http://localhost:${PROMETHEUS_PORT:-9090}"
TREATMENT=docs/operations/runbooks/payment-treatment.md
SUSPENSION=docs/operations/runbooks/organization-suspension.md
work=$(mktemp -d)
failures=0
background=()
lock_taken=false
silent_provider=false
operator=""

admin() { docker compose exec -T postgres psql -U postgres -d nexus -Atqc "$1"; }

create_organization() { # create_organization <person> <name> <slug prefix>: prints its identifier
  browser "$1" -X POST "$APP/app/api/v1/organizations" \
    -H "X-XSRF-TOKEN: $(csrf_of "$1")" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$2\",\"slug\":\"$3-$laboratory_run\"}" \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

# A payment never changes its date, and a trigger refuses it. Only here, only for this payment and
# only as the superuser of the laboratory, instead of waiting fifteen minutes. Prints how many.
age_payment() { # age_payment <payment>
  admin "begin;
    set local session_replication_role = replica;
    with aged as (update public.payments set created_at = created_at - interval '16 minutes'
      where id = '$1' and status = 'PROCESSING' returning 1) select count(*) from aged;
    commit;"
}

buy() { # buy <person> <organization>: a PRO by credit card, prints the identifier of the payment
  browser "$1" -X POST "$APP/app/api/v1/organizations/$2/payments" \
    -H "X-XSRF-TOKEN: $(csrf_of "$1")" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data '{"plan":"PRO","method":"CREDIT_CARD"}' | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

plan_of() { # plan_of <person> <organization>: the plan in force, as the person sees it
  browser "$1" "$APP/app/api/v1/organizations/$2/usage" | sed -n 's/.*"plan":"\([^"]*\)".*/\1/p'
}

simulate() { # simulate <scenario>: recreates the application with this answer of the provider
  NEXUS_PAYMENTS_SIMULATED_SCENARIO="$1" \
    docker compose up --detach --no-build --no-deps app > /dev/null 2>&1
  wait_for_application
}

# The block of a runbook as the administrator of the database, in one transaction, as it asks.
as_administrator() { # as_administrator <document> <block> <name=value>...
  local variables=()
  for variable in "${@:3}"; do variables+=(-v "$variable"); done
  runbook_block "$1" "$2" | docker compose exec -T postgres psql -U postgres -d nexus -Atq \
    --single-transaction -v ON_ERROR_STOP=1 "${variables[@]}" -f - 2>&1
}

# A block of the treatment runbook as the operator would run it: over TCP, with a login and a
# password of their own.
as_operator() { # as_operator <block> <name=value>...
  local variables=()
  for variable in "${@:2}"; do variables+=(-v "$variable"); done
  runbook_block "$TREATMENT" "$1" | docker compose exec -T -e PGPASSWORD="$operator_password" \
    postgres psql -h localhost -U "$operator" -d nexus -Atq -v ON_ERROR_STOP=1 \
    "${variables[@]}" -f - 2>&1
}

disable_operator() {
  if [ -n "$operator" ]; then
    as_administrator "$SUSPENSION" disable-operator handle="${operator//_/-}" > /dev/null
    operator=""
  fi
}

hold_table() { # hold_table <table>: another session keeps it locked until release_database
  docker compose exec -T -e PGAPPNAME=nexus-alerts-demo postgres psql -U postgres -d nexus -qc \
    "begin; lock table public.$1 in access exclusive mode; select pg_sleep(1200);" \
    > /dev/null 2>&1 &
  background+=("$!")
  sleep 2
}

release_database() {
  # Ends only the session this script opened, found by its application name.
  admin "select pg_terminate_backend(pid) from pg_stat_activity where application_name = 'nexus-alerts-demo'" > /dev/null
}

cleanup() {
  local pid
  for pid in "${background[@]}"; do kill "$pid" 2> /dev/null || true; done
  release_database || true
  disable_operator || true
  if [ "$lock_taken" = true ]; then
    admin "update public.databasechangeloglock set locked = false where id = 1" || true
  fi
  if [ "$silent_provider" = true ]; then
    docker compose up --detach --no-build --no-deps app > /dev/null 2>&1 || true
  fi
  docker compose --profile observability start app tempo > /dev/null 2>&1 || true
  remove_laboratory_identities
  rm -rf "$work"
}
trap cleanup EXIT

check() { # check <label> <expected> <actual>
  if [ "$2" = "$3" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

get() { curl -sS --noproxy '*' --max-time 15 "$@"; }
value_of() { # value_of <query>: number of series the query returns
  get -G "$PROM/api/v1/query" --data-urlencode "query=$1" \
    | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["data"]["result"]))'
}
firing() { # names of the alerts firing now, one per line
  get "$PROM/api/v1/alerts" | python3 -c '
import json,sys
print("\n".join(sorted({a["labels"]["alertname"] for a in json.load(sys.stdin)["data"]["alerts"] if a["state"]=="firing"})))'
}
is_firing() { grep -qx "$1" <<< "$(firing)"; }

fires() { # fires <alert> <epoch of the symptom> <expected from (s)> <expected to (s)>
  local elapsed
  while ! is_firing "$1"; do
    if [ $(($(date +%s) - $2)) -gt $(($4 + 120)) ]; then break; fi
    sleep 3
  done
  elapsed=$(($(date +%s) - $2))
  if is_firing "$1" && [ "$elapsed" -ge "$3" ] && [ "$elapsed" -le "$4" ]; then
    printf 'PASS  ALERT %s fired after %s s (expected %s to %s s)\n' "$1" "$elapsed" "$3" "$4"
  else
    printf 'FAIL  ALERT %s: firing=%s after %s s (expected %s to %s s)\n' "$1" \
      "$(is_firing "$1" && echo yes || echo no)" "$elapsed" "$3" "$4"
    failures=$((failures + 1))
  fi
}

# Asked right before each recovery. An alert that went out by itself during the symptom is a defect
# of its rule, and "cleared after 0 s" would report it as a success.
still_firing() { # still_firing <alert>...
  local alert
  for alert in "$@"; do
    check "ALERT $alert is still firing when the recovery starts" yes \
      "$(is_firing "$alert" && echo yes || echo no)"
  done
}

clears() { # clears <alert> <epoch of the recovery> <at most (s)>
  local elapsed
  while is_firing "$1" && [ $(($(date +%s) - $2)) -le $(($3 + 60)) ]; do sleep 3; done
  elapsed=$(($(date +%s) - $2))
  if ! is_firing "$1" && [ "$elapsed" -le "$3" ]; then
    printf 'PASS  ALERT %s cleared %s s after recovery (at most %s s)\n' "$1" "$elapsed" "$3"
  else
    printf 'FAIL  ALERT %s not cleared in %s s (at most %s s)\n' "$1" "$elapsed" "$3"
    failures=$((failures + 1))
  fi
}

wait_for_application() {
  local _
  for _ in $(seq 60); do
    if [ "$(get -o /dev/null -w '%{http_code}' "$APP/actuator/health/readiness" 2> /dev/null)" = 200 ]; then
      return 0
    fi
    sleep 2
  done
  echo "the application did not become ready" >&2
  return 1
}

# Waits until Prometheus holds a start time of the application later than <epoch>.
wait_for_new_process() {
  local _
  for _ in $(seq 60); do
    if [ "$(value_of "process_start_time_seconds > $1")" -gt 0 ]; then return 0; fi
    sleep 2
  done
  echo "Prometheus has no metric of the restarted application" >&2
  return 1
}

browser() {
  local person=$1
  shift
  get -c "$work/$person" -b "$work/$person" "$@"
}

sign_in() { # sign_in <person> <username>
  local authorization action callback
  # A restarted application forgot the session and the provider did not: with the same cookies it
  # would not show the form that this function fills.
  rm -f "$work/$1"
  authorization=$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")
  action=$(browser "$1" "$authorization" | tr -d '\n' \
    | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
  callback=$(browser "$1" -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
    "$action")
  browser "$1" -o /dev/null "$callback"
}

csrf_of() { awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$work/$1"; }

requests_group() {
  echo "== requests: the application restarts, so every counter starts again"
  local restarted burst locked tempo tokens
  restarted=$(date +%s)
  docker compose restart app > /dev/null 2>&1
  wait_for_application
  wait_for_new_process "$restarted"
  check "PROM  the refusal counters exist before the first refusal" 9 \
    "$(value_of 'nexus_rate_limit_refused_total == 0')"

  # Three forged tokens per second until this group ends.
  tokens=$(date +%s)
  while true; do
    get -o /dev/null -H "Authorization: Bearer forged" "$APP/api/v1/organizations?[1-3]" || true
    sleep 1
  done > /dev/null 2>&1 &
  background+=("$!")
  local token_traffic=$!

  tempo=$(date +%s)
  docker compose --profile observability stop tempo > /dev/null 2>&1

  locked=$(date +%s)
  lock_taken=true
  admin "update public.databasechangeloglock set locked = true where id = 1"

  burst=$(date +%s)
  get --parallel --parallel-max 20 -o /dev/null "$APP/actuator/health/liveness?[1-1500]" \
    > /dev/null 2>&1 || true

  # Expected ranges: the rule's `for`, plus up to 15 s each for the push, the scrape and the
  # evaluation. Refusals and tokens also need their five-minute rate to pass the threshold, and the
  # collector retries for five minutes before it gives up.
  fires NexusRateLimitRefusals "$burst" 60 135
  fires NexusObservabilityTargetDown "$tempo" 120 175
  fires NexusMigrationLockHeld "$locked" 300 350
  clears NexusRateLimitRefusals "$burst" 420
  fires NexusTelemetryDataLost "$tempo" 300 450
  fires NexusAuthenticationFailures "$tokens" 360 540

  echo "== requests: recovery"
  still_firing NexusObservabilityTargetDown NexusMigrationLockHeld NexusTelemetryDataLost \
    NexusAuthenticationFailures
  kill "$token_traffic" 2> /dev/null || true
  tokens=$(date +%s)
  admin "update public.databasechangeloglock set locked = false where id = 1"
  lock_taken=false
  locked=$(date +%s)
  docker compose --profile observability start tempo > /dev/null 2>&1
  tempo=$(date +%s)
  clears NexusMigrationLockHeld "$locked" 60
  clears NexusObservabilityTargetDown "$tempo" 90
  clears NexusAuthenticationFailures "$tokens" 330
  # The comparison looks ten minutes back, so the alert outlives the last loss by that long.
  clears NexusTelemetryDataLost "$tempo" 780
}

database_group() {
  echo "== database: another session holds an exclusive lock on the projects table"
  local organization held worker
  wait_for_application
  create_laboratory_identities ana
  sign_in ana "$(username_of ana)"
  organization=$(create_organization ana Alertas alertas)
  check "HTTP  the projects are readable before the lock" 200 \
    "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/organizations/$organization/projects")"

  hold_table projects
  held=$(date +%s)
  # Sixteen readers for a pool of eight connections, each asking again as soon as it is answered.
  # They share one person, whose limit is 20 requests per second. The lock keeps them far below it
  # (each read waits for its timeout); once the database answers, the same pace would be 70 per
  # second, and the recovery would be measured on refusals. So they slow down to 16 per second.
  for worker in $(seq 16); do
    cp "$work/ana" "$work/reader-$worker"
    while true; do
      get -b "$work/reader-$worker" -o /dev/null \
        "$APP/app/api/v1/organizations/$organization/projects" || true
      if [ -e "$work/released" ]; then sleep 1; else sleep 0.2; fi
    done > /dev/null 2>&1 &
    background+=("$!")
  done

  fires NexusConnectionPoolSaturated "$held" 120 180
  fires NexusServerErrors "$held" 300 390
  fires NexusReadLatencyHigh "$held" 600 690

  echo "== database: recovery, with the same readers"
  still_firing NexusConnectionPoolSaturated NexusServerErrors NexusReadLatencyHigh
  touch "$work/released"
  release_database
  held=$(date +%s)
  # The rule averages the last minute; the push and the scrape come on top.
  clears NexusConnectionPoolSaturated "$held" 105
  clears NexusServerErrors "$held" 360
  clears NexusReadLatencyHigh "$held" 360
  check "HTTP  the projects are readable again" 200 \
    "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/organizations/$organization/projects")"
  for worker in "${background[@]}"; do kill "$worker" 2> /dev/null || true; done
  background=()
}

payments_group() {
  echo "== payments: a card charged at a provider that stops answering"
  local organization payment late stopped recovered _
  create_laboratory_identities bia
  sign_in bia "$(username_of bia)"
  organization=$(create_organization bia Pagamentos pagamentos)
  payment=$(buy bia "$organization")
  # The first check comes a minute after the payment, and the provider is silent before that.
  silent_provider=true
  simulate timeout
  check "SQL   the payment is now sixteen minutes old" 1 "$(age_payment "$payment")"
  late=$(date +%s)

  echo "== payments: another session holds an exclusive lock on the queue of the reconciliation"
  hold_table payment_checks
  stopped=$(date +%s)

  # The second rule looks ten minutes back, and an application this young is not judged before that.
  fires NexusPaymentWithoutOutcome "$late" 300 350
  fires NexusPaymentReconciliationStopped "$stopped" 570 660

  echo "== payments: recovery, first of the reconciliation"
  still_firing NexusPaymentWithoutOutcome NexusPaymentReconciliationStopped
  release_database
  recovered=$(date +%s)
  clears NexusPaymentReconciliationStopped "$recovered" 90
  still_firing NexusPaymentWithoutOutcome

  echo "== payments: the provider answers again, and the owner opens the page of the payment"
  docker compose up --detach --no-build --no-deps app > /dev/null 2>&1
  silent_provider=false
  wait_for_application
  sign_in bia "$(username_of bia)"
  recovered=$(date +%s)
  for _ in $(seq 20); do
    if grep -q '"status":"CONFIRMED"' <<< "$(browser bia \
      "$APP/app/api/v1/organizations/$organization/payments/$payment")"; then break; fi
    sleep 3
  done
  check "HTTP  the payment is confirmed without anybody touching it" CONFIRMED \
    "$(admin "select status from public.payments where id = '$payment'")"
  clears NexusPaymentWithoutOutcome "$recovered" 120
}

treatment_group() {
  echo "== treatment: two cards whose answer was lost, and an operator with a login of their own"
  local kept closed first second operator_password refusal started divergence _
  create_laboratory_identities caio
  silent_provider=true
  simulate timeout
  sign_in caio "$(username_of caio)"
  kept=$(create_organization caio Localizada localizada)
  closed=$(create_organization caio Encerrada encerrada)
  first=$(buy caio "$kept")
  second=$(buy caio "$closed")
  check "SQL   the first payment is now sixteen minutes old" 1 "$(age_payment "$first")"
  check "SQL   the second payment is now sixteen minutes old" 1 "$(age_payment "$second")"
  simulate approved
  silent_provider=false
  sign_in caio "$(username_of caio)"

  operator="payments_demo_$laboratory_run"
  operator_password=$(tr -d - < /proc/sys/kernel/random/uuid)
  # The name of the login, with the hyphens that a handle has.
  as_administrator "$TREATMENT" register-operator handle="${operator//_/-}" login="$operator" > /dev/null
  printf "alter role %s password '%s'" "$operator" "$operator_password" \
    | docker compose exec -T postgres psql -U postgres -d nexus -q -f -
  check "SQL   the operator sees both, without an outcome" 2 \
    "$(as_operator waiting | grep -cE "($first|$second)\|\|WITHOUT_OUTCOME\|" || true)"
  refusal=$(docker compose exec -T -e PGPASSWORD="$operator_password" postgres psql -h localhost \
    -U "$operator" -d nexus -Atqc "select count(*) from public.payments" 2>&1 || true)
  check "SQL   the operator reads no table" "ERROR:  permission denied for table payments" "$refusal"

  echo "== treatment: the operator finds the first charge, and the application cannot apply the answer"
  hold_table subscriptions
  for _ in 1 2; do
    started=$(date +%s)
    as_operator locate-charge organization_id="$kept" payment_id="$first" \
      charge="SIM-PAID-4990-0-${first//-/}" reference=ALERTS-DEMO-0001 > /dev/null
    # Up to ten seconds until the next round, and five waiting for the table.
    sleep 20
  done
  fires NexusPaymentChecksFailing "$started" 5 75
  release_database
  # Nobody asks again: the next check comes by itself, at most about four minutes after the charge
  # was located.
  wait_for_payment "$first" CONFIRMED
  check "HTTP  the first organization has the PRO that it paid for" PRO "$(plan_of caio "$kept")"

  echo "== treatment: the second is closed as not charged, and its charge appears afterwards"
  as_operator close-uncharged organization_id="$closed" payment_id="$second" \
    reference=ALERTS-DEMO-0002 > /dev/null
  wait_for_payment "$second" CANCELED
  started=$(date +%s)
  as_operator locate-charge organization_id="$closed" payment_id="$second" \
    charge="SIM-PAID-4990-0-${second//-/}" reference=ALERTS-DEMO-0003 > /dev/null
  # The next round, then the push, the scrape and the evaluation. The rule itself does not wait.
  fires NexusPaymentDivergenceUntreated "$started" 0 75
  check "HTTP  money that came late starts no plan" FREE "$(plan_of caio "$closed")"
  divergence=$(admin "select id from public.payment_divergences where payment_id = '$second'")
  still_firing NexusPaymentDivergenceUntreated
  started=$(date +%s)
  as_operator treat-divergence organization_id="$closed" divergence_id="$divergence" \
    outcome=MONEY_RETURNED reference=ALERTS-DEMO-0004 > /dev/null
  clears NexusPaymentDivergenceUntreated "$started" 75

  echo "== treatment: the money of the first is returned, and its plan ends"
  as_operator record-reversal organization_id="$kept" payment_id="$first" kind=REFUND \
    reference=ALERTS-DEMO-0005 > /dev/null
  check "HTTP  the first organization is back to the FREE limit" FREE "$(plan_of caio "$kept")"
  check "SQL   nothing is left to treat" 0 "$(as_operator waiting | wc -l | tr -d ' ')"
  check "SQL   the history of the first names the operator in each act" 3 \
    "$(as_operator history organization_id="$kept" payment_id="$first" | grep -c "${operator//_/-}" || true)"
  disable_operator
}

wait_for_payment() { # wait_for_payment <payment> <status>
  local _
  for _ in $(seq 60); do
    if [ "$(admin "select status from public.payments where id = '$1'")" = "$2" ]; then break; fi
    sleep 4
  done
  check "SQL   the payment is $2" "$2" "$(admin "select status from public.payments where id = '$1'")"
}

application_group() {
  echo "== application: stopped"
  local stopped started
  docker compose stop app > /dev/null 2>&1
  stopped=$(date +%s)
  fires NexusTelemetryMissing "$stopped" 165 225
  docker compose start app > /dev/null 2>&1
  started=$(date +%s)
  wait_for_application
  wait_for_new_process "$started"
  clears NexusTelemetryMissing "$started" 120

  echo "== application: restarted twice more, three process starts in fifteen minutes"
  local _
  for _ in 1 2; do
    started=$(date +%s)
    docker compose restart app > /dev/null 2>&1
    wait_for_application
    wait_for_new_process "$started"
  done
  fires NexusRestartLoop "$started" 0 120
}

if [ "$(value_of 'process_uptime_seconds')" = 0 ] || [ "$(value_of 'up == 1')" != 6 ]; then
  echo "The observability profile must be running and receiving metrics (see the header)." >&2
  exit 1
fi
if [ "$(admin "select count(*) from public.databasechangeloglock where locked")" != 0 ]; then
  echo "The migration lock is already taken; this script does not touch a lock it did not take." >&2
  exit 1
fi
check "PROM  no alert before the symptoms" "" "$(firing)"
check "PROM  no notification channel: a fired alert is seen, not delivered" 0 \
  "$(get "$PROM/api/v1/alertmanagers" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["data"]["activeAlertmanagers"]))')"

for group in "${@:-requests database payments treatment application}"; do
  for name in $group; do "${name}_group"; done
done

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
