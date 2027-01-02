#!/usr/bin/env bash
#
# Demonstração em laboratório do profile de observabilidade (OBS-01 a OBS-07) contra o ambiente do
# Compose em execução: requisições reais atravessam a aplicação, e cada sinal é lido onde um
# operador o leria.
#
#   métricas: o Prometheus tem os medidores RED, do pool, da JVM e da aplicação, só com rótulos
#             limitados;
#   traces:   uma requisição é achada no Tempo pelo identificador de correlação que o cliente
#             recebeu, até um 401, que é registrado em DEBUG e por isso não está nos logs (OBS-07,
#             item a);
#   logs:     a linha estruturada da mesma requisição está no Loki, ligada pela correlação e pelo
#             trace;
#   dados:    nenhuma credencial, dado pessoal ou código que paga aparece no que o Prometheus, o
#             Loki e o Tempo guardam (OBS-01, OBS-03);
#   Grafana:  os cinco painéis e as três fontes de dados são provisionados como código, e toda série
#             própria que eles e os alertas consultam existe no Prometheus com aquele nome;
#   alertas:  as dezessete regras estão carregadas, cada uma com o runbook, e a pilha coleta os
#             próprios cinco componentes. Que cada alerta dispara de verdade, e em quanto tempo, é
#             medido por scripts/observability-alerts-demo.sh.
#
# Ele prepara tudo o que lê: uma pessoa criada para esta execução entra e usa o produto, então o
# resultado não depende de outro laboratório ter rodado antes.
#
# Uso, com o profile observability no ar e NEXUS_OTLP_ENABLED=true no .env:
#   docker compose --profile observability up --detach --wait
#   scripts/observability-demo.sh
#
# Evidência, com a origem em cada linha: HTTP (a aplicação), PROM (Prometheus), TEMPO, LOKI,
# GRAFANA. Nada secreto é impresso. Código de saída 1 se alguma conferência falhar.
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

check() { # check <rótulo> <esperado> <recebido>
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
browser() { # browser <pessoa> <args do curl...>: um pote de cookies por pessoa
  local person=$1
  shift
  get -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <pessoa> <usuário>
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
# Num formato que o mascaramento de logs (OBS-01) deixa como está, como faz com os identificadores
# de verdade: sem sequência de 13 dígitos ou mais (uma em dez passa no dígito verificador de um
# cartão) e sem 43 caracteres (um token de convite). Qualquer um esconderia a linha que este script
# procura.
letters() { od -An -N12 -tu1 /dev/urandom | tr -s ' \n' '\n' | awk 'NF { printf "%c", 97 + $1 % 26 }'; }
unauthenticated="obs-demo-anonymous-$(letters)"
logged="obs-demo-forbidden-$(letters)"
check "HTTP  an anonymous read of the session answers 401" 401 \
  "$(get -o /dev/null -w '%{http_code}' -H "X-Correlation-Id: $unauthenticated" "$APP/app/api/v1/session")"
# Um 403 é registrado em WARN, então tem uma linha de log para achar (um 401, só em DEBUG).
check "HTTP  a logout without the CSRF token answers 403" 403 \
  "$(get -o /dev/null -w '%{http_code}' -X POST -H "X-Correlation-Id: $logged" "$APP/app/logout")"
for _ in $(seq 20); do get -o /dev/null "$APP/actuator/health/liveness"; done

echo "== HTTP  a person of this run signs in and creates an organization"
create_laboratory_identities ana
sign_in ana "$(username_of ana)"
# Os modelos de rota só existem nas métricas para requisições que chegaram a um controller: um 401
# para antes. Estas duas dão às conferências abaixo os próprios dados.
check "HTTP  the session of a signed-in person answers 200" 200 \
  "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/session")"
check "HTTP  an organization is created" 201 \
  "$(browser ana -o "$jars/organization" -w '%{http_code}' -X POST "$APP/app/api/v1/organizations" \
    -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"Observabilidade\",\"slug\":\"observabilidade-$laboratory_run\"}")"

echo "== HTTP  payments that carry what no signal may keep"
# O código Pix é o que a aplicação devolve a quem compra. O resto é o que chega de fora: uma página
# adulterada com um cartão, e um aviso do provedor com os dados de quem pagou. O documento chega
# pelos dois caminhos, porque a compra o exige (PAY-07). Tudo sintético.
payments="$APP/app/api/v1/organizations/$(sed 's/.*"id":"\([^"]*\)".*/\1/' "$jars/organization")/payments"
buy() { # buy <arquivo da resposta> <corpo>
  browser ana -o "$1" -w '%{http_code}' -X POST "$payments" -H "X-XSRF-TOKEN: $(csrf_of ana)" \
    -H "Content-Type: application/json" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "$2"
}
canary_card=4111111111111111
canary_document=12345678909
canary_payer=pagadora-canario
canary_line="00190.00009 01234.567890 12345.678901 1 23450000004990"
canary_token="canary-$(letters)"
check "HTTP  a Pix is created, with the code that pays it" 201 \
  "$(buy "$jars/pix" "{\"plan\":\"PRO\",\"method\":\"PIX\",\"payerDocument\":\"$canary_document\"}")"
canary_pix=$(sed 's/.*"pixCode":"\([^"]*\)".*/\1/' "$jars/pix")
check "HTTP  a request with the number of a card answers 400" 400 \
  "$(buy /dev/null "{\"plan\":\"PRO\",\"method\":\"CREDIT_CARD\",\"payerDocument\":\"$canary_document\",
      \"card\":{\"number\":\"$canary_card\"}}")"
check "HTTP  a notification that proves nothing answers 401" 401 \
  "$(get -o /dev/null -w '%{http_code}' -X POST "$APP/webhooks/payments/pagbank" \
    -H "Content-Type: application/json" -H "x-authenticity-token: $canary_token" --data "{
      \"id\":\"ORDE_OBS_DEMO\",\"customer\":{\"name\":\"$canary_payer\",\"tax_id\":\"$canary_document\"},
      \"charges\":[{\"payment_method\":{\"boleto\":{\"formatted_barcode\":\"$canary_line\"}}}]}")"
# Quantas linhas da entrada citam algum deles. O código Pix é procurado inteiro.
leaks() {
  grep -cF -e "$canary_pix" -e "$canary_card" -e "$canary_document" -e "$canary_payer" \
    -e "$canary_line" -e "$canary_token" || true
}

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
check "PROM  a refusal counter for each of the ten limits, from zero" 10 \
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

check "PROM  the refused notification is counted" true \
  "$([ "$(series 'nexus_payments_notifications_total{result="refused"} > 0')" -gt 0 ] && echo true || echo false)"
check "PROM  no label of any series carries what the payments carried" 0 \
  "$(prom '{__name__=~".+"}' | leaks)"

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

# O caminho das três requisições acima, inteiro: atributos, eventos e exceções de cada span.
now=$(date +%s)
proxy tempo/api/search --data-urlencode 'q={ span.uri =~ ".*payments.*" }' \
  --data-urlencode "start=$((now - 900))" --data-urlencode "end=$now" --data-urlencode limit=50 \
  | python3 -c 'import json,sys
for t in json.load(sys.stdin).get("traces",[]): print(t["traceID"])' > "$jars/traces"
while read -r trace; do proxy "tempo/api/traces/$trace"; echo; done < "$jars/traces" > "$jars/spans"
check "TEMPO the three requests about payments have their traces" true \
  "$([ "$(wc -l < "$jars/traces")" -ge 3 ] && echo true || echo false)"
check "TEMPO no span carries what the payments carried" 0 "$(leaks < "$jars/spans")"

echo "== LOKI the logged request is in Loki, joined by correlation id and trace id"
lines=0
# Até 80 s: a linha passa pelo arquivo, pela fila do coletor e pelo recebimento do Loki.
for _ in 1 2 3 4 5 6 7 8; do
  lines=$(proxy loki/loki/api/v1/query_range --data-urlencode "query={service_name=\"nexus-backend\"} | correlationId=\"$logged\"" \
    --data-urlencode 'limit=10' | python3 -c 'import json,sys; print(sum(len(s["values"]) for s in json.load(sys.stdin)["data"]["result"]))')
  [ "$lines" != 0 ] && break
  sleep 10
done
check "LOKI  the request's log line is found by its correlation id" true \
  "$([ "$lines" -gt 0 ] && echo true || echo false)"
check "LOKI  the refused notification has its log line" true \
  "$([ "$(proxy loki/loki/api/v1/query_range --data-urlencode 'query={service_name="nexus-backend"} |= "notification"' \
    --data-urlencode "start=$(( $(date +%s) - 900 ))000000000" --data-urlencode 'limit=100' \
    | grep -c PagBankNotificationController)" -gt 0 ] && echo true || echo false)"
check "LOKI  no line of this run carries what the payments carried" 0 \
  "$(proxy loki/loki/api/v1/query_range --data-urlencode 'query={service_name="nexus-backend"}' \
    --data-urlencode "start=$(( $(date +%s) - 900 ))000000000" --data-urlencode 'limit=5000' | leaks)"
check "LOKI  no credential, token or e-mail address in the last hour of logs" 0 \
  "$(proxy loki/loki/api/v1/query_range --data-urlencode 'query={service_name="nexus-backend"} |~ "(?i)(bearer [a-z0-9]|eyJ[A-Za-z0-9_-]{8,}\\.|password=[^\\[]|[a-z0-9._%+-]{2,}@[a-z0-9-]+\\.)"' \
    --data-urlencode "start=$(( $(date +%s) - 3600 ))000000000" --data-urlencode 'limit=100' \
    | python3 -c 'import json,sys; print(sum(len(s["values"]) for s in json.load(sys.stdin)["data"]["result"]))')"

echo "== GRAFANA dashboards and data sources, provisioned as code"
check "GRAFANA five Nexus dashboards" 5 \
  "$(get "$GRAFANA/api/search?tag=nexus&type=dash-db" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)))')"
check "GRAFANA Prometheus, Tempo and Loki data sources" "loki prometheus tempo" \
  "$(get "$GRAFANA/api/datasources" | python3 -c 'import json,sys; print(" ".join(sorted(d["uid"] for d in json.load(sys.stdin))))')"

# O nome final de cada série é o collector que dá, e não a aplicação: um painel que pergunta por
# outro fica vazio sem erro nenhum. Só aqui os dois lados se encontram. Vale também para as métricas
# do framework; as do próprio collector ficam de fora, porque só existem depois de uma perda. Os
# comentários das regras ficam de fora, porque também citam nomes.
grep -hv '^ *#' infra/observability/grafana/dashboards/*.json infra/observability/prometheus/alerts.yml \
  | grep -oE '\b(nexus|http|hikaricp|jvm|process|system)_[a-z_]+' | sort -u > "$jars/asked"
get "$PROM/api/v1/label/__name__/values" \
  | python3 -c 'import json,sys; print("\n".join(json.load(sys.stdin)["data"]))' \
  | sort -u > "$jars/stored"
check "PROM  the dashboards and the rules ask for series of the application" true \
  "$([ "$(wc -l < "$jars/asked")" -gt 5 ] && echo true || echo false)"
check "PROM  every one of them exists under that name" "" \
  "$(comm -23 "$jars/asked" "$jars/stored" | paste -sd ' ')"
# Um tempo publicado sem faixas chega só com a última (+Inf), e o percentil dele nunca tem valor. O
# on (__name__) é obrigatório: sem ele o PromQL ignora o nome da série ao comparar, e nada sobraria.
percentiles=$(grep '_bucket$' "$jars/asked" | paste -sd '|')
check "PROM  every percentile has ranges to be calculated from" "" \
  "$(prom "count by (__name__) ({__name__=~\"$percentiles\"})
      unless on (__name__) count by (__name__) ({__name__=~\"$percentiles\", le!=\"+Inf\"})" \
    | python3 -c 'import json,sys; print(" ".join(r["metric"]["__name__"] for r in json.load(sys.stdin)["data"]["result"]))')"

echo "== PROM  alert rules loaded, each with its runbook"
check "PROM  seventeen alert rules" 17 \
  "$(get "$PROM/api/v1/rules" | python3 -c 'import json,sys; print(sum(len(g["rules"]) for g in json.load(sys.stdin)["data"]["groups"]))')"
check "PROM  every rule names a runbook" 0 \
  "$(get "$PROM/api/v1/rules" | python3 -c '
import json,sys
print(sum(1 for g in json.load(sys.stdin)["data"]["groups"] for r in g["rules"] if not r.get("annotations",{}).get("runbook_url")))')"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
