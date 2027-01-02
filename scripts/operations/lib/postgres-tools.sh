# shellcheck shell=bash
#
# Funções comuns aos scripts de recuperação do PostgreSQL (VAL-03). É incluído por outro script,
# nunca executado.
#
# Por que as ferramentas de cliente do PostgreSQL rodam a partir da imagem do servidor: pg_dump e
# pg_restore precisam ser ao menos tão novos quanto o servidor que leem ou escrevem, e a máquina de
# desenvolvimento pode não ter nenhum, ou ter uma versão principal mais antiga. A imagem é lida do
# compose.yaml, então as ferramentas são sempre da versão exata, fixada por digest, que o ambiente
# roda. Não há uma segunda versão para manter em sincronia.
#
# Segredos: as senhas só são passadas como NOMES de variáveis de ambiente, em `docker run -e NOME`,
# que copia o valor do ambiente deste shell sem colocá-lo em linha de comando, em linha de log ou na
# lista de processos. Nada aqui imprime senha, texto de conexão com senha ou linhas de dados.

set -euo pipefail

OPERATIONS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPOSITORY_ROOT="$(cd "$OPERATIONS_DIR/../.." && pwd)"
SQL_DIR="$OPERATIONS_DIR/sql"

log() { printf '%s %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >&2; }
die() {
  log "ERROR: $*"
  exit 1
}

require_env() { # require_env NOME...: falha logo, citando só a variável, nunca o valor dela
  for name in "$@"; do
    [ -n "${!name:-}" ] || die "environment variable $name must be set"
  done
}

# A imagem do postgres fixada no compose.yaml (nome:tag@sha256:digest).
postgres_tools_image() {
  local image
  image=$(sed -n 's/^ *image: *\(postgres:[^ ]*@sha256:[0-9a-f]*\) *$/\1/p' \
    "$REPOSITORY_ROOT/compose.yaml" | head -n 1)
  [ -n "$image" ] || die "no digest-pinned postgres image found in compose.yaml"
  printf '%s' "$image"
}

# pg_tool <diretório da máquina a montar em /work, ou ""> <ferramenta> <argumentos...>
# Roda uma ferramenta de cliente a partir da imagem fixada, na rede da máquina (os servidores
# publicam a porta em 127.0.0.1) e como o usuário que chamou, para os arquivos que ela grava
# pertencerem a ele. PGPASSWORD é repassada só pelo nome.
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

# psql_query <host> <porta> <banco> <usuário> <sql>: um valor ou linhas, sem alinhamento nem
# cabeçalho.
psql_query() {
  pg_tool "" psql -X -v ON_ERROR_STOP=1 -At -h "$1" -p "$2" -d "$3" -U "$4" -c "$5"
}

# psql_file <host> <porta> <banco> <usuário> <arquivo em sql/>
psql_file() {
  pg_tool "" psql -X -v ON_ERROR_STOP=1 -At -h "$1" -p "$2" -d "$3" -U "$4" -f "/sql/$5"
}

# Falha se o servidor não responder ou não aceitar as credenciais.
check_connection() { # check_connection <rótulo> <host> <porta> <banco> <usuário>
  if ! psql_query "$2" "$3" "$4" "$5" "select 1" >/dev/null 2>&1; then
    die "cannot connect to the $1 database $4 at $2:$3 as $5 (server down, wrong address or wrong credentials)"
  fi
}

# O caminho absoluto de um diretório que existe, recusando qualquer lugar dentro do repositório: um
# backup contém dados de clientes e nunca pode ficar a um `git add` de ser publicado.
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

# Conferência de arquivos que roda nos dois sistemas: sha256sum no Linux, shasum no macOS. Ambos
# leem e escrevem o mesmo formato "<hash>  <arquivo>".
sha256_write() { # sha256_write <arquivo do diretório atual>
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi
}
sha256_check() { # sha256_check <arquivo de checksum do diretório atual>
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum --check --status "$1"
  else
    shasum -a 256 --check --status "$1"
  fi
}

file_bytes() { wc -c <"$1" | tr -d ' '; }

manifest_value() { # manifest_value <manifesto> <chave>: o valor, ou falha se a chave não existe
  local value
  value=$(sed -n "s/^$2=//p" "$1" | head -n 1)
  [ -n "$value" ] || die "manifest $1 has no $2"
  printf '%s' "$value"
}
