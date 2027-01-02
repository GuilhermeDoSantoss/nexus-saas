#!/usr/bin/env bash
# Simulação da memória da máquina de desenvolvimento de referência (FND-10): roda o ciclo de
# trabalho do notebook de 4 GB (o ambiente core do Compose a partir do zero, o smoke test e
# ./gradlew :backend:test, ao mesmo tempo) dentro de um único cgroup de memória do Linux com limite
# rígido, e registra o pico, a pressão de recuperação de memória e qualquer encerramento por falta
# dela.
#
# Uso (Linux, como root, Docker com o driver cgroupfs; nada mais pode estar usando o projeto do
# Compose, porque o ambiente é recriado com o volume apagado):
#   scripts/performance/memory-budget-simulation.sh [limite, padrão 4G] [diretório de saída]
#
# O que faz disto uma simulação, e não o notebook: o limite é imposto pelo kernel, então o ambiente
# tem mesmo só aquela memória, mas a CPU, o disco e o sistema operacional são os desta máquina. O
# daemon do Docker, o containerd e os processos auxiliares dos contêineres rodam fora do cgroup, e
# não há sessão gráfica, IDE nem navegador em execução. Para reservar memória para eles, informe um
# limite menor (o relatório usa 4G e 2,75G; o segundo reserva 1,25G, como suposição). A medição no
# próprio notebook continua com o responsável pelo projeto.
#
# Como os contêineres entram no limite: um override temporário do Compose põe o cgroup_parent de
# cada serviço do core no cgroup da simulação. O limite de memória de cada contêiner continua
# valendo, e a soma deles também é contida. O daemon do Gradle é iniciado por um shell que já está
# no cgroup.
set -euo pipefail
cd "$(dirname "$0")/../.."

budget=${1:-4G}
output=${2:-$(mktemp -d)}
mkdir -p "$output"
name="nexus-budget-$(date +%s)"
override=$(mktemp --suffix=.yaml)
sampler=""

to_bytes() { numfmt --from=iec "$1"; }

if [ -d /sys/fs/cgroup/memory ]; then
  version=1
  group="/sys/fs/cgroup/memory/$name"
  mkdir "$group"
  to_bytes "$budget" > "$group/memory.limit_in_bytes"
  usage_file="$group/memory.usage_in_bytes"
  peak_file="$group/memory.max_usage_in_bytes"
else
  version=2
  group="/sys/fs/cgroup/$name"
  mkdir "$group"
  to_bytes "$budget" > "$group/memory.max"
  usage_file="$group/memory.current"
  peak_file="$group/memory.peak"
fi

cleanup() {
  if [ -n "$sampler" ]; then kill "$sampler" 2> /dev/null || true; fi
  docker compose -f compose.yaml -f "$override" down --volumes --remove-orphans > /dev/null 2>&1 || true
  rm -f "$override"
  rmdir "$group" 2> /dev/null || true
}
trap cleanup EXIT

cat > "$override" << EOF
services:
  postgres: { cgroup_parent: /$name }
  keycloak: { cgroup_parent: /$name }
  migrate: { cgroup_parent: /$name }
  app: { cgroup_parent: /$name }
EOF

anonymous_memory() { # memória residente do grupo, sem o cache de páginas que o kernel recupera
  if [ "$version" = 1 ]; then
    awk '$1 == "total_rss" { r = $2 } $1 == "total_mapped_file" { m = $2 } END { print r + m }' \
      "$group/memory.stat"
  else
    awk '$1 == "anon" { a = $2 } $1 == "file_mapped" { m = $2 } END { print a + m }' "$group/memory.stat"
  fi
}

echo "== budget $budget (cgroup v$version), output $output"
(
  while true; do
    printf '%s,%s,%s\n' "$(date -u +%H:%M:%S)" "$(cat "$usage_file")" "$(anonymous_memory)"
    sleep 2
  done
) > "$output/memory-samples.csv" &
sampler=$!

./gradlew --stop > /dev/null 2>&1 || true
docker compose down --volumes --remove-orphans > /dev/null 2>&1 || true

step() { # step <rótulo> <comando...>: roda o comando, registra o código de saída e a duração
  local label=$1 started status
  shift
  started=$(date +%s)
  set +e
  "$@" > "$output/$label.log" 2>&1
  status=$?
  set -e
  printf '%s exit=%s seconds=%s\n' "$label" "$status" "$(($(date +%s) - started))" \
    | tee -a "$output/steps.txt"
}

step compose-up docker compose -f compose.yaml -f "$override" up --detach --no-build --wait \
  --wait-timeout 600
step smoke-test scripts/smoke-test.sh
# Os testes de unidade e de arquitetura, com o ambiente ainda em execução, a partir de um shell que
# entra antes no cgroup, para o daemon do Gradle e os processos de teste dele contarem no limite.
# Toda tarefa roda de novo, compilação incluída: o pior caso do ciclo de trabalho, não um
# aproveitado do cache.
step backend-test bash -c "echo \$\$ > '$group/cgroup.procs' && exec ./gradlew :backend:test --no-build-cache --rerun-tasks"
step smoke-test-after-tests scripts/smoke-test.sh

kill "$sampler" 2> /dev/null || true
sampler=""
./gradlew --stop > /dev/null 2>&1 || true

{
  echo "budget: $budget ($(to_bytes "$budget") bytes), cgroup v$version"
  echo "peak usage, page cache included (bytes): $(cat "$peak_file")"
  echo "peak resident memory, sampled every 2 s (bytes): $(cut -d, -f3 "$output/memory-samples.csv" | sort -n | tail -1)"
  if [ "$version" = 1 ]; then
    echo "times the limit was hit and memory had to be reclaimed: $(cat "$group/memory.failcnt")"
    echo "out-of-memory kills in the group: $(awk '$1 == "oom_kill" { print $2 }' "$group/memory.oom_control")"
  else
    echo "limit events: $(awk '$1 == "max" { print $2 }' "$group/memory.events")"
    echo "out-of-memory kills in the group: $(awk '$1 == "oom_kill" { print $2 }' "$group/memory.events")"
  fi
  for service in postgres keycloak app; do
    container=$(docker compose -f compose.yaml -f "$override" ps -q "$service")
    echo "$service: $(docker inspect -f 'OOMKilled={{.State.OOMKilled}} restarts={{.RestartCount}} status={{.State.Status}}' "$container") $(docker stats --no-stream --format 'now={{.MemUsage}}' "$container")"
  done
  cat "$output/steps.txt"
} | tee "$output/summary.txt"
