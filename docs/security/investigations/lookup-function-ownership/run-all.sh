#!/usr/bin/env bash
# Reproduces every experiment behind ADR-013 (ownership of the pre-context lookup functions)
# against a FRESH PostgreSQL container and writes evidence/NN-<name>.out next to each
# evidence/NN-<name>.sql.
#
#   ./run-all.sh                    run everything, remove the container at the end
#   KEEP_CONTAINER=1 ./run-all.sh   leave the container running for manual inspection
#
# The container is provisioned exactly like the project's local environment: same pinned image,
# same environment variables, the project's own init directory mounted read-only, the project's
# baseline changeset applied as nexus_migrator. No port is published and the passwords are
# random values generated for the run and never printed.
#
# Side effects: rewrites evidence/*.out and RUN-SUMMARY.txt next to this script. The outputs carry
# the container address and backend process ids of the run, so a re-run changes those lines.
# Requires Docker and the pinned image already present locally; the script never pulls.
# The exit status is 0 only when every assertion printed by the scripts holds.
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
EVIDENCE="$HERE/evidence"
REPO=${NEXUS_REPO:-$(cd "$HERE/../../../.." && pwd)}
# The image is read from compose.yaml, so the experiments always run on the version and digest the
# project pins (and that InfrastructureImagePinningTest guards) instead of a copy that could drift.
IMAGE=$(sed -n 's/^ *image: \(postgres:[^ ]*\) *$/\1/p' "$REPO/compose.yaml" | head -n 1)
[ -n "$IMAGE" ] || { echo "could not read the PostgreSQL image from $REPO/compose.yaml" >&2; exit 1; }
NAME=${LOOKUP_EXPERIMENT_CONTAINER:-nexus-lookup-ownership-pg}
LABEL='nexus.experiment=lookup-function-ownership'
INIT_DIR="$REPO/infra/postgres/init"
BASELINE="$REPO/backend/src/main/resources/db/changelog/platform/schema-privileges-baseline.sql"

log() { printf '%s\n' "$*" >&2; }

random_secret() { head -c 18 /dev/urandom | od -An -tx1 | tr -d ' \n'; }

remove_own_container() {
  local existing
  existing=$(docker ps -a --filter "name=^/${NAME}\$" --format '{{.Label "nexus.experiment"}}|{{.Names}}')
  [ -z "$existing" ] && return 0
  if [ "${existing%%|*}" != "lookup-function-ownership" ]; then
    log "A container named $NAME exists and was not created by this script; refusing to touch it."
    exit 1
  fi
  docker rm --force --volumes "$NAME" >/dev/null
}

cleanup() {
  if [ "${KEEP_CONTAINER:-0}" != "1" ]; then remove_own_container || true; fi
}
trap cleanup EXIT

# psql inside the container. stderr is merged INSIDE the container so that every error stays right
# after the statement that caused it. Connections use the Unix socket of the official image
# (local trust authentication); password authentication over TCP is exercised separately below.
run_sql() {
  local script=$1 out="$EVIDENCE/${1%.sql}.out"
  docker exec "$NAME" sh -c "cd /experiment/evidence && psql -X -U postgres -d nexus \
    -v ON_ERROR_STOP=0 -v VERBOSITY=verbose --echo-all -f '$script' 2>&1" >"$out"
  log "  $script -> ${out#"$HERE"/}"
}

test -f "$INIT_DIR/10-provision-roles.sh"
test -f "$BASELINE"
docker image inspect "$IMAGE" >/dev/null   # must already be cached: this script never pulls

remove_own_container
rm -f "$EVIDENCE"/*.out "$HERE/RUN-SUMMARY.txt"

SUPERUSER_PASSWORD=$(random_secret)
MIGRATOR_PASSWORD=$(random_secret)
APP_PASSWORD=$(random_secret)

log "Starting $NAME"
docker run --detach --pull never --name "$NAME" --label "$LABEL" \
  --memory 384m \
  --env POSTGRES_DB=nexus \
  --env POSTGRES_USER=postgres \
  --env POSTGRES_PASSWORD="$SUPERUSER_PASSWORD" \
  --env NEXUS_DB_MIGRATOR_PASSWORD="$MIGRATOR_PASSWORD" \
  --env NEXUS_DB_APP_PASSWORD="$APP_PASSWORD" \
  --volume "$INIT_DIR:/docker-entrypoint-initdb.d:ro" \
  "$IMAGE" postgres -c shared_buffers=96MB -c max_connections=40 >/dev/null

# Same probe as the compose healthcheck: TCP, so the temporary init server is not taken for ready.
ready=0
for _ in $(seq 1 60); do
  if docker exec "$NAME" pg_isready --host 127.0.0.1 --username postgres --dbname nexus >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 1
done
[ "$ready" = 1 ] || { log "PostgreSQL did not become ready"; docker logs "$NAME" >&2; exit 1; }

docker exec "$NAME" mkdir -p /experiment
(cd "$HERE" && find evidence -name '*.sql' -print0 | tar --null -cf - -T -) | docker exec -i "$NAME" tar -C /experiment -xf -

# ---- environment evidence -------------------------------------------------------------------
{
  echo "==== environment"
  echo "image requested : $IMAGE"
  echo "image id        : $(docker inspect --format '{{.Image}}' "$NAME")"
  echo "repo digests    : $(docker image inspect --format '{{join .RepoDigests " "}}' "$IMAGE")"
  echo "published ports : '$(docker port "$NAME")' (empty = none)"
  echo "server command  : $(docker inspect --format '{{join .Config.Cmd " "}}' "$NAME")"
  # Host paths are printed relative to the repository and the anonymous data volume without its
  # id, so the versioned evidence does not depend on where the checkout lives.
  echo "mounts          :"
  docker inspect --format '{{range .Mounts}}{{.Source}} -> {{.Destination}} (rw={{.RW}}){{"\n"}}{{end}}' "$NAME" \
    | sed -e "s#^$REPO/#<repository>/#" \
          -e 's#^/var/lib/docker/volumes/[0-9a-f]*/_data#<anonymous volume>#' \
          -e '/^$/d' -e 's/^/  /'
  echo "sha256 provisioning script : $(sha256sum "$INIT_DIR/10-provision-roles.sh" | cut -d' ' -f1)"
  echo "sha256 baseline changeset  : $(sha256sum "$BASELINE" | cut -d' ' -f1)"
  echo
  echo "==== init log of the container (role provisioning by the project script)"
  docker logs "$NAME" 2>&1 | sed -n '/running \/docker-entrypoint-initdb.d\/10-provision-roles.sh/,/^$/p'
  echo
  echo "==== pg_hba.conf of the official image (non-comment lines)"
  docker exec "$NAME" sh -c "grep -Ev '^(#|\$)' /var/lib/postgresql/data/pg_hba.conf"
  echo
  echo "==== password authentication over TCP (scram-sha-256 rule), container address, not loopback"
  for role_and_password in "nexus_migrator:$MIGRATOR_PASSWORD" "nexus_app:$APP_PASSWORD"; do
    role=${role_and_password%%:*}
    password=${role_and_password#*:}
    printf '%s with the provisioned password: ' "$role"
    docker exec --env PGPASSWORD="$password" "$NAME" sh -c \
      "psql -X -At -h \"\$(hostname -i)\" -U $role -d nexus -c \"select 'connected as ' || current_user || ', tcp=' || (inet_client_addr() is not null)\" 2>&1" || true
    printf '%s with a wrong password: ' "$role"
    docker exec --env PGPASSWORD=wrong-password "$NAME" sh -c \
      "psql -X -At -h \"\$(hostname -i)\" -U $role -d nexus -c 'select 1' 2>&1" || true
  done
  echo
  echo "==== nexus_lookup cannot open a session (NOLOGIN), even through the trusted local socket"
  docker exec "$NAME" sh -c "psql -X -At -U nexus_lookup -d nexus -c 'select 1' 2>&1" || true
} >"$EVIDENCE/00-environment.out"
log "  environment -> evidence/00-environment.out"

# ---- baseline changeset, exactly as written, as the migration role, in one transaction --------
docker exec -i "$NAME" sh -c "psql -X -U nexus_migrator -d nexus -v ON_ERROR_STOP=1 -v VERBOSITY=verbose \
  --echo-all --single-transaction -f - 2>&1" <"$BASELINE" >"$EVIDENCE/00-baseline.out"
log "  baseline changeset -> evidence/00-baseline.out"

# ---- experiments ----------------------------------------------------------------------------
for script in $(cd "$EVIDENCE" && ls [0-9][0-9]-*.sql | sort); do
  case "$script" in
    *-concurrent-writer.sql)
      # Runs together with the observer: proves what other sessions see while the transaction that
      # holds the transient grant is still open.
      observer=${script%-concurrent-writer.sql}-concurrent-observer.sql
      run_sql "$script" &
      writer_pid=$!
      run_sql "$observer"
      wait "$writer_pid"
      ;;
    *-concurrent-observer.sql) ;;  # started together with its writer
    *) run_sql "$script" ;;
  esac
done

# ---- schema-only dump: how ownership appears in a backup --------------------------------------
{
  echo "==== pg_dump --schema-only: statements that involve nexus_lookup"
  docker exec "$NAME" sh -c "pg_dump -U postgres -d nexus --schema-only 2>&1" \
    | grep -nE 'nexus_lookup|^CREATE SCHEMA|ALTER SCHEMA' || true
} >"$EVIDENCE/98-pg-dump-ownership.out"
log "  pg_dump -> evidence/98-pg-dump-ownership.out"

# ---- self-check -----------------------------------------------------------------------------
# Scripts print "CHECK [t|f] <claim>" for value assertions and
# "CHECK-SQLSTATE expected=<code> observed=<code>" after statements whose outcome matters.
# Every ERROR line in an instrumented output must be announced by a CHECK-SQLSTATE with a non-zero
# code. Only the .sql-derived outputs are instrumented; 00-environment.out deliberately contains
# FATAL lines (wrong password, NOLOGIN) and 00-baseline/98-pg-dump are not instrumented.
outs=$(cd "$EVIDENCE" && for f in *.sql; do echo "$EVIDENCE/${f%.sql}.out"; done)
total_bool=$(cat $outs | grep -cE '^CHECK \[' || true)
failed_bool=$(cat $outs | grep -cE '^CHECK \[[^t]' || true)
total_state=$(cat $outs | grep -cE '^CHECK-SQLSTATE ' || true)
failed_state=$(cat $outs | awk '/^CHECK-SQLSTATE /{split($2,e,"=");split($3,o,"=");if(e[2]!=o[2])n++} END{print n+0}')
expected_errors_nonzero=$(cat $outs | awk '/^CHECK-SQLSTATE /{split($2,e,"=");if(e[2]!="00000" && e[2] !~ /^0[12]/)n++} END{print n+0}')
observed_errors=$(cat $outs | grep -cE 'ERROR:  ' || true)
aborted=$(cat $outs | grep -c '25P02' || true)

{
  echo "run finished     : $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "server           : $(docker exec "$NAME" psql -X -At -U postgres -d nexus -c 'select version()')"
  echo "value checks     : $total_bool total, $failed_bool not true"
  echo "sqlstate checks  : $total_state total, $failed_state mismatched"
  echo "error lines      : $observed_errors observed, $expected_errors_nonzero announced by a CHECK-SQLSTATE"
  echo "aborted-transaction noise (25P02): $aborted"
  if [ "$failed_bool" = 0 ] && [ "$failed_state" = 0 ] && [ "$observed_errors" = "$expected_errors_nonzero" ] && [ "$aborted" = 0 ]; then
    echo "RESULT           : PASS"
  else
    echo "RESULT           : FAIL"
  fi
} | tee "$HERE/RUN-SUMMARY.txt"

grep -q '^RESULT           : PASS$' "$HERE/RUN-SUMMARY.txt"
