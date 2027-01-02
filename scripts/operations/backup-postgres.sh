#!/usr/bin/env bash
# Backup lógico do banco da aplicação do Nexus (VAL-03).
#
# Uso:
#   PGPASSWORD=... scripts/operations/backup-postgres.sh \
#     --host 127.0.0.1 --port 5432 --database nexus --user postgres --output-dir /secure/backups
#
# O que ele produz, em um diretório FORA do repositório (dentro dele, recusa):
#   nexus-<UTC>.dump        formato custom do pg_dump: comprimido, restaurável em partes e em uma
#                           transação só. É o banco inteiro da aplicação: os schemas public e lookup
#                           E os privilégios padrão da role de migrations, que não pertencem a
#                           schema nenhum (limitar o dump aos dois schemas perde o padrão "sem
#                           EXECUTE para PUBLIC em funções novas"; a verificação pegou exatamente
#                           isso na primeira execução em laboratório). As roles e os grants do
#                           próprio banco são objetos do cluster, recriados pelo script de
#                           provisionamento no destino, e nunca copiados de um dump.
#   nexus-<UTC>.sha256      checksum do dump; a restauração recusa um arquivo que não confere.
#   nexus-<UTC>.manifest    identidade da origem (identificador do sistema, versão, banco), duração
#                           e tamanho.
#   nexus-<UTC>.catalog     impressão digital do catálogo (donos, grants, RLS, políticas...).
#   nexus-<UTC>.data        contagem e checksum de cada tabela, com o histórico do Liquibase.
# Os arquivos são criados com modo 0600 e só aparecem com o nome final depois de completos, para um
# backup parcial nunca passar por um bom.
#
# Quem roda: o administrador do cluster (a role que provisiona o banco). A role de execução não
# consegue: a Row-Level Security esconderia dela as linhas de outros tenants, e o dump ficaria
# incompleto sem avisar.
#
# Consistência: o pg_dump lê um snapshot só, então o backup é o banco como estava quando o dump
# começou; o que foi gravado durante o dump não está nele. Esse instante é o ponto de recuperação
# registrado no manifesto.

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
# O ideal seria tirar as impressões digitais no mesmo instante do dump. Elas são tiradas logo antes,
# e a verificação só as compara com uma restauração deste mesmo dump: uma gravação no intervalo
# apareceria como diferença, e nunca passaria despercebida.
psql_file "$host" "$port" "$database" "$user" catalog-fingerprint.sql >"$output_dir/$base.catalog"
psql_file "$host" "$port" "$database" "$user" data-fingerprint.sql >"$output_dir/$base.data"
pg_tool "$output_dir" pg_dump -h "$host" -p "$port" -U "$user" -d "$database" \
  --format=custom --no-password \
  --file="/work/.$base.dump.partial"
finished=$(date +%s)

# Um dump cujo índice não pode ser lido não é um backup.
pg_tool "$output_dir" pg_restore --list "/work/.$base.dump.partial" >/dev/null \
  || die "the dump just written cannot be read back; nothing was kept"
# O pg_dump grava dentro do container, cujo umask não é o deste shell: restringe o próprio dump.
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
