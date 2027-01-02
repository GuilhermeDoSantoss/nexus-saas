#!/usr/bin/env bash
# Medição de desempenho em laboratório da API do navegador (VAL-02): prepara um conjunto de dados
# sintético pela API pública, roda a carga do k6 (scripts/performance/browser-api-mix.js) a uma taxa
# constante de chegada, amostra a CPU e a memória dos contêineres e, quando o profile de
# observabilidade está em execução, lê do Prometheus a latência no servidor e o pool de conexões.
#
# Uso (com o ambiente do Compose em execução; o profile de observabilidade é opcional):
#   scripts/performance/load-test.sh [diretório de saída]
#   RATE=50 DURATION=10m scripts/performance/load-test.sh
#
# Os números medem esta máquina e estes dados, e nunca são um SLA de produção: o relatório registra
# o hardware, o commit, os dados, o aquecimento e a configuração, como exige a guideline de testes
# (.junie/guidelines_testing.md, seção 11).
#
# Dados: quatro pessoas sintéticas, criadas no realm local para esta execução e apagadas no fim
# (scripts/lib/laboratory-identities.sh), recebem cada uma uma organização nova com 4 projetos de 25
# tarefas, e a carga acrescenta tarefas. Sessões e tokens CSRF vão para um arquivo de dados dentro
# de um diretório temporário privado, apagado no fim. Nada secreto é impresso nem gravado no
# diretório de saída.
#
# O que a contagem de requisições inclui: só o que o k6 envia, no aquecimento e na fase medida,
# relatados à parte. A entrada das pessoas e a criação dos dados acontecem antes, com curl, e não
# estão em nenhum número do k6.
set -euo pipefail
cd "$(dirname "$0")/../.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
PROMETHEUS="http://127.0.0.1:${PROMETHEUS_PORT:-9090}"
# Fixada por tag e digest, como toda imagem do projeto. Consta do versions.lock, e o
# InfrastructureImagePinningTest mantém os dois iguais.
K6_IMAGE=grafana/k6:2.4.0@sha256:d41bb79cd8de5a7ad619b53570e3712633e8bff0937010a5c6c57a4747e7a276
RATE=${RATE:-50}
DURATION=${DURATION:-10m}
output=${1:-$(mktemp -d)}
mkdir -p "$output"
work=$(mktemp -d)
chmod 700 "$work"
sampler=""
cleanup() {
  if [ -n "$sampler" ]; then kill "$sampler" 2> /dev/null || true; fi
  remove_laboratory_identities
  rm -rf "$work"
}
trap cleanup EXIT

browser() { # browser <pessoa> <args do curl...>
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -c "$work/$person.jar" -b "$work/$person.jar" "$@"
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

cookie_of() { awk -v n="$2" '$6 == n { v = $7 } END { print v }' "$work/$1.jar"; }
id_of() { sed -n 's/.*"id":"\([^"]*\)".*/\1/p'; }

post() { # post <pessoa> <caminho> <json> [cabeçalho a mais]: imprime o corpo da resposta
  local args=(-X POST "$APP$2" -H "X-XSRF-TOKEN: $(cookie_of "$1" XSRF-TOKEN)"
    -H "Content-Type: application/json" --data "$3")
  if [ $# -ge 4 ]; then args+=(-H "$4"); fi
  browser "$1" "${args[@]}"
}

echo "== preparing the dataset (4 people x 1 organization x 4 projects x 25 tasks)"
people_json=""
create_laboratory_identities ana bruno carla davi
for person in ana bruno carla davi; do
  sign_in "$person" "$(username_of "$person")"
  tenant=$(post "$person" /app/api/v1/organizations \
    "{\"name\":\"Carga $person\",\"slug\":\"carga-$person-$(date +%s%N | cut -c10-16)\"}" \
    "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" | id_of)
  projects_json=""
  for p in 1 2 3 4; do
    project=$(post "$person" "/app/api/v1/organizations/$tenant/projects" \
      "{\"name\":\"Projeto de carga $p\"}" | id_of)
    tasks=""
    for t in $(seq 25); do
      task=$(post "$person" "/app/api/v1/organizations/$tenant/projects/$project/tasks" \
        "{\"title\":\"Tarefa $t\"}" | id_of)
      tasks+="${tasks:+,}\"$task\""
    done
    projects_json+="${projects_json:+,}{\"id\":\"$project\",\"tasks\":[$tasks]}"
  done
  people_json+="${people_json:+,}{\"session\":\"$(cookie_of "$person" NEXUS_SESSION)\",\"csrf\":\"$(cookie_of "$person" XSRF-TOKEN)\",\"tenantId\":\"$tenant\",\"projects\":[$projects_json]}"
done
printf '{"base":"%s","people":[%s]}' "$APP" "$people_json" > "$work/dataset.json"
cp scripts/performance/browser-api-mix.js "$work/"
chmod 644 "$work/dataset.json" "$work/browser-api-mix.js"
chmod 755 "$work"

echo "== sampling container CPU and memory every 5 s"
(
  while true; do
    docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' \
      | sed "s/^/$(date -u +%H:%M:%S),/"
    sleep 5
  done
) > "$output/container-stats.csv" &
sampler=$!

echo "== running k6: warm-up 1m at 20/s, then $DURATION at $RATE/s"
started=$(date -u +%s)
set +e
docker run --rm --network host --user "$(id -u):$(id -g)" -v "$work:/work" -v "$output:/output" \
  -e RATE="$RATE" -e DURATION="$DURATION" "$K6_IMAGE" run --quiet \
  --summary-export /output/k6-summary.json /work/browser-api-mix.js > "$output/k6-output.txt" 2>&1
k6_status=$?
set -e
finished=$(date -u +%s)
kill "$sampler" 2> /dev/null || true
sampler=""

if curl -sS --noproxy '*' --max-time 5 -o /dev/null "$PROMETHEUS/-/ready" 2> /dev/null; then
  window="$((finished - started - 60))s"
  query() {
    curl -sS --noproxy '*' --max-time 10 --data-urlencode "query=$1" \
      --data-urlencode "time=$finished" "$PROMETHEUS/api/v1/query" \
      | sed -n 's/.*"value":\[[^,]*,"\([^"]*\)"\].*/\1/p'
  }
  {
    echo "measured window: $window ending at $finished (epoch)"
    for q in 0.5 0.95 0.99; do
      echo "server GET p$(awk "BEGIN{print $q*100}") (s): $(query "histogram_quantile($q, sum by (le) (rate(http_server_requests_seconds_bucket{method=\"GET\",uri=~\"/app/.*\"}[$window])))")"
    done
    echo "server write p95 (s): $(query "histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{method=~\"POST|PATCH\",uri=~\"/app/.*\"}[$window])))")"
    echo "server requests per second: $(query "sum(rate(http_server_requests_seconds_count{uri=~\"/app/.*\"}[$window]))")"
    echo "server 5xx per second: $(query "sum(rate(http_server_requests_seconds_count{uri=~\"/app/.*\",status=~\"5..\"}[$window])) or vector(0)")"
    echo "rate-limit refusals in the window: $(query "sum(increase(nexus_rate_limit_refused_total[$window])) or vector(0)")"
    echo "pool active connections, max: $(query "max_over_time(hikaricp_connections_active[$window])")"
    echo "pool pending threads, max: $(query "max_over_time(hikaricp_connections_pending[$window])")"
    echo "pool connection acquire, slowest (s): $(query "max_over_time(hikaricp_connections_acquire_max_seconds[$window])")"
    echo "pool connection held, longest (s): $(query "max_over_time(hikaricp_connections_usage_max_seconds[$window])")"
    echo "process CPU, average (0-1 of all cores): $(query "avg_over_time(process_cpu_usage[$window])")"
    echo "longest garbage-collection pause (s): $(query "max_over_time(jvm_gc_pause_max_seconds[$window])")"
    echo "JVM memory used, max (bytes): $(query "max_over_time(sum(jvm_memory_used_bytes)[$window:15s])")"
  } > "$output/server-side.txt"
fi

echo "== done: k6 exit status $k6_status (99 means a threshold failed), results in $output"
python3 -I - "$output/k6-summary.json" << 'PY' | tee "$output/requests-by-phase.txt"
import json, sys
metrics = json.load(open(sys.argv[1]))["metrics"]
count = lambda name: int(metrics.get(name, {}).get("count", 0))
print("phase     iterations  requests")
for phase in ("warmup", "measured"):
    print(f"{phase:9} {count('iterations{phase:%s}' % phase):10}  {count('http_reqs{phase:%s}' % phase):8}")
print(f"{'total':9} {count('iterations'):10}  {count('http_reqs'):8}")
# O k6 só cria este contador na primeira iteração descartada: ausente quer dizer nenhuma.
print("dropped iterations:", count("dropped_iterations"))
PY
grep -E "http_req_duration|http_req_failed|http_reqs|iterations|checks|✓|✗" "$output/k6-output.txt" | head -40 || true
exit 0
