# shellcheck shell=bash
#
# Shared helpers of the PostgreSQL recovery scripts (VAL-03). Sourced, never executed.
#
# Why the PostgreSQL client tools run from the server image: pg_dump and pg_restore must be at
# least as new as the server they read or write, and a developer machine may have none, or an
# older major version. The image is read from compose.yaml, so the tools are always the exact,
# digest-pinned version the environment runs; there is no second version to keep in sync.
#
# Secrets: passwords are only ever passed as environment variable NAMES to `docker run -e NAME`,
# which copies the value from this shell's environment without putting it on any command line,
# in any log line or in the process list. Nothing here prints a password, a connection string with
# a password, or data rows.

set -euo pipefail

OPERATIONS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPOSITORY_ROOT="$(cd "$OPERATIONS_DIR/../.." && pwd)"
SQL_DIR="$OPERATIONS_DIR/sql"

log() { printf '%s %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >&2; }
die() {
  log "ERROR: $*"
  exit 1
}

require_env() { # require_env NAME...: fail fast, naming only the variable, never its value
  for name in "$@"; do
    [ -n "${!name:-}" ] || die "environment variable $name must be set"
  done
}

# The postgres image pinned in compose.yaml (name:tag@sha256:digest).
postgres_tools_image() {
  local image
  image=$(sed -n 's/^ *image: *\(postgres:[^ ]*@sha256:[0-9a-f]*\) *$/\1/p' \
    "$REPOSITORY_ROOT/compose.yaml" | head -n 1)
  [ -n "$image" ] || die "no digest-pinned postgres image found in compose.yaml"
  printf '%s' "$image"
}

# pg_tool <host dir to mount at /work or ""> <tool> <args...>
# Runs a client tool from the pinned image, on the host network (the servers publish their port
# on 127.0.0.1), as the calling user so that files it writes belong to them. PGPASSWORD is
# forwarded by name only.
pg_tool() {
  local work_dir=$1
  shift
  local mounts=(-v "$SQL_DIR:/sql:ro")
  if [ -n "$work_dir" ]; then
    mounts+=(-v "$work_dir:/work")
  fi
  docker run --rm -i --network host --user "$(id -u):$(id -g)" \
    -e PGPASSWORD -e PGCONNECT_TIMEOUT=5 "${mounts[@]}" \
    --entrypoint "$1" "$(postgres_tools_image)" "${@:2}"
}

# psql_query <host> <port> <database> <user> <sql>: one value or rows, unaligned, no headers.
psql_query() {
  pg_tool "" psql -X -v ON_ERROR_STOP=1 -At -h "$1" -p "$2" -d "$3" -U "$4" -c "$5"
}

# psql_file <host> <port> <database> <user> <file under sql/>
psql_file() {
  pg_tool "" psql -X -v ON_ERROR_STOP=1 -At -h "$1" -p "$2" -d "$3" -U "$4" -f "/sql/$5"
}

# Fails unless the server answers and the credentials are accepted.
check_connection() { # check_connection <label> <host> <port> <database> <user>
  if ! psql_query "$2" "$3" "$4" "$5" "select 1" >/dev/null 2>&1; then
    die "cannot connect to the $1 database $4 at $2:$3 as $5 (server down, wrong address or wrong credentials)"
  fi
}

# Absolute path of an existing directory, refusing any location inside the repository: a backup
# holds customer data and must never be one `git add` away from being published.
safe_output_dir() {
  local dir
  dir=$(cd "$1" 2>/dev/null && pwd -P) || die "directory $1 does not exist"
  local root
  root=$(cd "$REPOSITORY_ROOT" && pwd -P)
  case "$dir/" in
    "$root/"*) die "refusing to keep backups inside the repository ($dir); choose a directory outside it" ;;
  esac
  printf '%s' "$dir"
}

# Portable checksum helpers: sha256sum on Linux, shasum on macOS. Both read and write the same
# "<hash>  <file>" format.
sha256_write() { # sha256_write <file in current dir>
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi
}
sha256_check() { # sha256_check <checksum file in current dir>
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum --check --status "$1"
  else
    shasum -a 256 --check --status "$1"
  fi
}

file_bytes() { wc -c <"$1" | tr -d ' '; }

manifest_value() { # manifest_value <manifest> <key>: the value, or failure if the key is absent
  local value
  value=$(sed -n "s/^$2=//p" "$1" | head -n 1)
  [ -n "$value" ] || die "manifest $1 has no $2"
  printf '%s' "$value"
}
