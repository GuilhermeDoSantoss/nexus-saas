#!/usr/bin/env bash
# Restaura um backup feito por backup-postgres.sh em um banco NOVO, provisionado e vazio (VAL-03).
#
# Uso:
#   PGPASSWORD=... scripts/operations/restore-postgres.sh \
#     --backup /secure/backups/nexus-20261221T090000Z.dump \
#     --host 127.0.0.1 --port 5433 --database nexus --user postgres \
#     --confirm-target nexus@127.0.0.1:5433
#
# O destino já precisa estar provisionado exatamente como um ambiente novo
# (infra/postgres/init/10-provision-roles.sh): roles nexus_migrator, nexus_app e nexus_lookup, e os
# schemas lookup e public pertencendo a nexus_migrator. Roles são objetos do cluster e nunca vêm de
# um dump; isso mantém os atributos delas (sem superusuário, sem BYPASSRLS) sob o controle do script
# de provisionamento. A restauração então recria cada objeto com o dono e os privilégios originais
# (sem --no-owner nem --no-privileges, que descartariam em silêncio a propriedade e os grants de que
# o isolamento depende, ADR-013).
#
# Quem roda: o administrador do cluster. A role de migrations não consegue: transferir uma função de
# lookup para nexus_lookup exige CREATE no schema lookup, que nenhuma role da aplicação tem fora da
# própria migration (ADR-013). Nenhuma role da aplicação recebe superusuário, BYPASSRLS ou um
# privilégio permanente a mais para uma restauração.
#
# Recusa, antes de gravar qualquer coisa:
#   - um backup que não existe, cujo checksum não confere ou cujo índice não pode ser lido;
#   - um destino que é o cluster de origem (mesmo identificador do sistema), em qualquer endereço;
#   - um destino diferente do informado em --confirm-target (digitado pelo operador);
#   - um destino que já tem objetos da aplicação (nunca sobrescreve);
#   - um destino que não está provisionado (roles, atributos delas, donos dos schemas);
#   - um servidor de destino mais antigo que o de origem.
# A restauração roda em UMA transação (--single-transaction --exit-on-error): ou termina, ou deixa o
# destino exatamente como estava. Não há restauração parcial para limpar.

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

# --- O backup ---------------------------------------------------------------------------------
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

# --- O destino --------------------------------------------------------------------------------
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

# --- Restauração, em uma transação ------------------------------------------------------------
# Os três schemas já existem, criados pelo provisionamento com o dono deles: as entradas CREATE
# SCHEMA ficam fora da lista. Todo o resto, com propriedade e grants, é restaurado como está no
# dump.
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
