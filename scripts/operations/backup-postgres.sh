#!/usr/bin/env bash
#
# Logical backup of the Nexus application database (VAL-03).
#
# Usage:
#   PGPASSWORD=... scripts/operations/backup-postgres.sh \
#     --host 127.0.0.1 --port 5432 --database nexus --user postgres --output-dir /secure/backups
#
# What it produces, in a directory OUTSIDE the repository (refused otherwise):
#   nexus-<UTC>.dump        pg_dump custom format: compressed, restorable selectively and in
#                           one transaction. The whole application database: schemas public and
#                           lookup AND the default privileges of the migration role, which belong
#                           to no schema (restricting the dump to the two schemas loses the
#                           "no EXECUTE for PUBLIC on new functions" default; the verification
#                           caught exactly that in the first laboratory run). Roles and the
#                           database's own grants are cluster objects, recreated by the
#                           provisioning script on the target, never copied from a dump.
#   nexus-<UTC>.sha256      checksum of the dump; the restore refuses a file that does not match.
#   nexus-<UTC>.manifest    source identity (system identifier, version, database), timing, size.
#   nexus-<UTC>.catalog     catalog fingerprint (owners, grants, RLS, policies, functions...).
#   nexus-<UTC>.data        per-table row count and checksum, Liquibase history included.
# Files are created with mode 0600 and only appear under their final name once complete, so a
# partial backup can never be mistaken for a good one.
#
# Who runs it: the cluster administrator (the role that provisions the database). The runtime
# role cannot: Row-Level Security would hide other tenants' rows from it, and the dump would be
# silently incomplete.
#
# Consistency: pg_dump reads one snapshot, so the backup is the database as it was when the dump
# started; writes made during the dump are not in it. That instant is the recovery point recorded
# in the manifest.

# shellcheck source-path=SCRIPTDIR
# shellcheck source=lib/postgres-tools.sh
. "$(dirname "$0")/lib/postgres-tools.sh"

host="" port="" database="" user="" output_dir=""
while [ $# -gt 0 ]; do
  case "$1" in
    --host) host=$2; shift 2 ;;
    --port) port=$2; shift 2 ;;
    --database) database=$2; shift 2 ;;
    --user) user=$2; shift 2 ;;
    --output-dir) output_dir=$2; shift 2 ;;
    *) die "unknown argument: $1" ;;
  esac
done
[ -n "$host" ] && [ -n "$port" ] && [ -n "$database" ] && [ -n "$user" ] && [ -n "$output_dir" ] \
  || die "usage: backup-postgres.sh --host H --port P --database D --user U --output-dir DIR"
require_env PGPASSWORD
output_dir=$(safe_output_dir "$output_dir")
umask 077

check_connection source "$host" "$port" "$database" "$user"
is_admin=$(psql_query "$host" "$port" "$database" "$user" \
  "select rolsuper or rolbypassrls from pg_roles where rolname = current_user")
[ "$is_admin" = t ] || die "the backup must run as the cluster administrator; $user would only see the rows its policies allow"

stamp=$(date -u +%Y%m%dT%H%M%SZ)
base="$database-$stamp"
partial="$output_dir/.$base.dump.partial"
trap 'rm -f "$partial"' EXIT

log "Backing up $database at $host:$port"
started=$(date +%s)
started_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)
# The fingerprints are taken in the same moment as the dump would be ideal; they are taken right
# before it, and the verification compares them only with a restore of this very dump, so any
# write in between would show up as a difference, never pass unnoticed.
psql_file "$host" "$port" "$database" "$user" catalog-fingerprint.sql >"$output_dir/$base.catalog"
psql_file "$host" "$port" "$database" "$user" data-fingerprint.sql >"$output_dir/$base.data"
pg_tool "$output_dir" pg_dump -h "$host" -p "$port" -U "$user" -d "$database" \
  --format=custom --no-password \
  --file="/work/.$base.dump.partial"
finished=$(date +%s)

# A dump whose table of contents cannot be read is not a backup.
pg_tool "$output_dir" pg_restore --list "/work/.$base.dump.partial" >/dev/null \
  || die "the dump just written cannot be read back; nothing was kept"
# pg_dump writes inside the container, whose umask is not this shell's: restrict the dump itself.
chmod 600 "$partial"
mv "$partial" "$output_dir/$base.dump"
trap - EXIT
(cd "$output_dir" && sha256_write "$base.dump" >"$base.sha256")

{
  echo "database=$database"
  echo "source_address=$host:$port"
  echo "source_system_identifier=$(psql_query "$host" "$port" "$database" "$user" \
    "select system_identifier from pg_control_system()")"
  echo "source_server_version=$(psql_query "$host" "$port" "$database" "$user" "show server_version_num")"
  echo "pg_dump_version=$(pg_tool "" pg_dump --version)"
  echo "dump_started_utc=$started_utc"
  echo "dump_seconds=$((finished - started))"
  echo "dump_bytes=$(file_bytes "$output_dir/$base.dump")"
  echo "tables=$(wc -l <"$output_dir/$base.data")"
} >"$output_dir/$base.manifest"

log "Backup complete: $output_dir/$base.dump ($(file_bytes "$output_dir/$base.dump") bytes, $((finished - started)) s)"
printf '%s\n' "$output_dir/$base.dump"
