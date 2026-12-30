#!/usr/bin/env bash
#
# Restores a backup made by backup-postgres.sh into a NEW, provisioned, empty database (VAL-03).
#
# Usage:
#   PGPASSWORD=... scripts/operations/restore-postgres.sh \
#     --backup /secure/backups/nexus-20261221T090000Z.dump \
#     --host 127.0.0.1 --port 5433 --database nexus --user postgres \
#     --confirm-target nexus@127.0.0.1:5433
#
# The target must already be provisioned exactly like a new environment
# (infra/postgres/init/10-provision-roles.sh): roles nexus_migrator, nexus_app and nexus_lookup,
# schema lookup and schema public owned by nexus_migrator. Roles are cluster objects and are never
# taken from a dump; that keeps their attributes (no superuser, no BYPASSRLS) under the
# provisioning script's control. The restore then recreates every object with its original owner
# and privileges (no --no-owner, no --no-privileges: they would silently drop the ownership and
# grants the isolation model depends on, ADR-013).
#
# Who runs it: the cluster administrator. The migration role cannot: transferring a lookup
# function to nexus_lookup needs CREATE on schema lookup, which no application role holds outside
# its own migration (ADR-013). No application role ever receives superuser, BYPASSRLS or a
# permanent extra privilege for a restore.
#
# Refuses, before writing anything:
#   - a backup that is missing, whose checksum does not match, or whose table of contents is unreadable;
#   - a target that is the source cluster (same system identifier), whatever its address;
#   - a target other than the one named in --confirm-target (typed by the operator);
#   - a target that already holds application objects (no overwrite, ever);
#   - a target that is not provisioned (roles, their attributes, schema ownership);
#   - a target server older than the source.
# The restore itself runs in ONE transaction (--single-transaction --exit-on-error): it either
# completes or leaves the target exactly as it was. There is no partial restore to clean up.

# shellcheck source-path=SCRIPTDIR
# shellcheck source=lib/postgres-tools.sh
. "$(dirname "$0")/lib/postgres-tools.sh"

backup="" host="" port="" database="" user="" confirm=""
while [ $# -gt 0 ]; do
  case "$1" in
    --backup) backup=$2; shift 2 ;;
    --host) host=$2; shift 2 ;;
    --port) port=$2; shift 2 ;;
    --database) database=$2; shift 2 ;;
    --user) user=$2; shift 2 ;;
    --confirm-target) confirm=$2; shift 2 ;;
    *) die "unknown argument: $1" ;;
  esac
done
[ -n "$backup" ] && [ -n "$host" ] && [ -n "$port" ] && [ -n "$database" ] && [ -n "$user" ] \
  || die "usage: restore-postgres.sh --backup FILE --host H --port P --database D --user U --confirm-target D@H:P"
require_env PGPASSWORD

# --- The backup -------------------------------------------------------------------------------
[ -f "$backup" ] || die "backup file $backup does not exist"
backup_dir=$(cd "$(dirname "$backup")" && pwd -P)
base=$(basename "$backup" .dump)
for companion in sha256 manifest catalog data; do
  [ -f "$backup_dir/$base.$companion" ] || die "companion file $base.$companion is missing; the backup is incomplete"
done
(cd "$backup_dir" && sha256_check "$base.sha256") \
  || die "checksum of $base.dump does not match $base.sha256: the file is corrupted or was changed"
pg_tool "$backup_dir" pg_restore --list "/work/$base.dump" >/dev/null 2>&1 \
  || die "the table of contents of $base.dump cannot be read: not a usable backup"
source_identifier=$(manifest_value "$backup_dir/$base.manifest" source_system_identifier)
source_version=$(manifest_value "$backup_dir/$base.manifest" source_server_version)

# --- The target -------------------------------------------------------------------------------
[ "$confirm" = "$database@$host:$port" ] \
  || die "--confirm-target must be exactly $database@$host:$port, to name the database that will receive the data"
check_connection target "$host" "$port" "$database" "$user"
q() { psql_query "$host" "$port" "$database" "$user" "$1"; }

[ "$(q "select rolsuper from pg_roles where rolname = current_user")" = t ] \
  || die "the restore must run as the cluster administrator"
target_identifier=$(q "select system_identifier from pg_control_system()")
[ "$target_identifier" != "$source_identifier" ] \
  || die "the target is the source cluster itself (system identifier $target_identifier); refusing to restore over it"
target_version=$(q "show server_version_num")
[ "$target_version" -ge "$source_version" ] \
  || die "the target server ($target_version) is older than the source ($source_version)"

objects=$(q "select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
              where n.nspname in ('public', 'lookup', 'identity_profile')")
functions=$(q "select count(*) from pg_proc p join pg_namespace n on n.oid = p.pronamespace
                where n.nspname in ('public', 'lookup', 'identity_profile')")
[ "$objects" = 0 ] && [ "$functions" = 0 ] \
  || die "the target already holds $objects relations and $functions functions; restore only into a new, empty database"

provisioned=$(q "select count(*) from pg_roles
                  where (rolname in ('nexus_migrator', 'nexus_app') and rolcanlogin
                         or rolname in ('nexus_lookup', 'nexus_profile_writer', 'nexus_lifecycle',
                                        'nexus_platform_operator', 'nexus_payment_operations',
                                        'nexus_payment_operator') and not rolcanlogin)
                    and not rolsuper and not rolbypassrls")
lookup_owner=$(q "select coalesce(max(pg_get_userbyid(nspowner)), '') from pg_namespace where nspname = 'lookup'")
profile_owner=$(q "select coalesce(max(pg_get_userbyid(nspowner)), '') from pg_namespace where nspname = 'identity_profile'")
public_owner=$(q "select pg_get_userbyid(nspowner) from pg_namespace where nspname = 'public'")
[ "$provisioned" = 8 ] && [ "$lookup_owner" = nexus_migrator ] && [ "$profile_owner" = nexus_migrator ] \
  && [ "$public_owner" = nexus_migrator ] \
  || die "the target is not provisioned (roles: $provisioned of 8, lookup owner: ${lookup_owner:-none}, identity_profile owner: ${profile_owner:-none}, public owner: $public_owner); run the provisioning script first"

# --- Restore, in one transaction ----------------------------------------------------------------
# The three schemas already exist, created by provisioning with their owner: their own CREATE
# SCHEMA entries are left out of the list. Everything else, including ownership and grants, is
# restored as dumped.
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
pg_tool "$backup_dir" pg_restore --list "/work/$base.dump" \
  | grep -v -E '^[0-9]+; [0-9]+ [0-9]+ SCHEMA - (public|lookup|identity_profile) ' >"$work/restore.list"
cp "$work/restore.list" "$backup_dir/.$base.restore.list"
trap 'rm -rf "$work"; rm -f "$backup_dir/.$base.restore.list"' EXIT

log "Restoring $base.dump into $database at $host:$port"
started=$(date +%s)
if ! pg_tool "$backup_dir" pg_restore --exit-on-error --single-transaction --no-password \
  --use-list "/work/.$base.restore.list" -h "$host" -p "$port" -U "$user" -d "$database" \
  "/work/$base.dump"; then
  left=$(q "select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
             where n.nspname in ('public', 'lookup', 'identity_profile')")
  die "restore failed and was rolled back; relations left in the target: $left"
fi
finished=$(date +%s)
log "Restore committed in $((finished - started)) s. Run verify-restored-database.sh before using it."
