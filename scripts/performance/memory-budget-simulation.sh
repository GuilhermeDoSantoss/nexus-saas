#!/usr/bin/env bash
#
# Simulation of the reference development machine's memory (FND-10): runs the developer loop of the
# 4 GB notebook (the core Compose environment from zero, the smoke test and ./gradlew :backend:test,
# at the same time) inside one Linux memory cgroup with a hard limit, and records the peak, the
# reclaim pressure and any out-of-memory kill.
#
# Usage (Linux, as root, Docker with the cgroupfs driver; nothing else may be using the Compose
# project, because the environment is recreated with its volume deleted):
#   scripts/performance/memory-budget-simulation.sh [budget, default 4G] [output directory]
#
# What makes it a simulation and not the notebook: the limit is enforced by the kernel, so the
# environment really has only that much memory, but the CPU, the disk and the operating system
# are this machine's. The Docker daemon, containerd and the container shims run outside the cgroup,
# and a desktop session, an IDE and a browser are not running at all; pass a smaller budget to
# reserve memory for them (the report runs 4G and 2.75G, the latter reserving 1.25G as an
# assumption). The measurement on the notebook itself stays with the project owner.
#
# How the containers join the budget: a temporary Compose override sets cgroup_parent of every core
# service to the simulation cgroup, so each container's own memory limit still applies and their
# sum is also capped by the budget. The Gradle daemon is started from a shell inside the cgroup.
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

anonymous_memory() { # resident memory of the group, without the page cache the kernel can reclaim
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

step() { # step <label> <command...>: runs the command, records its exit status and duration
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
# The unit and architecture tests, with the environment still running, from a shell that joins
# the cgroup first, so the Gradle daemon and its test workers are counted in the budget. Every task
# runs again (compilation included): the worst case of the developer loop, not a cached one.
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
