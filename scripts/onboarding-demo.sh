#!/usr/bin/env bash
# Demonstração em laboratório do primeiro fluxo de negócio (ORG-02). Duas pessoas sintéticas entram
# pelo provedor de identidade real, e cada uma cria uma organização pela API real do navegador, com
# sessão, CSRF e Idempotency-Key. Depois, o banco é inspecionado para mostrar o que ficou gravado e
# que uma organização está isolada da outra.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/onboarding-demo.sh
#
# Dois tipos de evidência, identificados na saída:
#   HTTP  o que a API do navegador respondeu (status e código do problema), só por endpoints reais;
#   DB    o que o PostgreSQL guarda, lido pelo administrador do contêiner, e o que a role de
#         execução (nexus_app) vê no contexto de cada organização. O acesso cruzado é mostrado
#         aqui no banco, onde o Row-Level Security o barra; pela API, quem o mostra é
#         scripts/adversarial-campaign.sh.
#
# Os dados são sintéticos: Ana e Bruno são criados no realm local para esta execução e apagados no
# fim (scripts/lib/laboratory-identities.sh). Nada secreto é impresso: nem cookie, token, senha ou
# chave de idempotência. O status de saída é 1 se alguma verificação falhar.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
REALM="http://localhost:${KEYCLOAK_PORT:-8081}/realms/nexus"
jars=$(mktemp -d)
trap 'remove_laboratory_identities; rm -rf "$jars"' EXIT
failures=0

check() { # check <rótulo> <esperado> <recebido>
  if [ "$2" = "$3" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

browser() { # browser <pessoa> <args do curl...>: cookies por pessoa, sem seguir redirecionamentos
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 15 -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <pessoa> <usuário>
  local authorization page action
  authorization=$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")
  page=$(browser "$1" "$authorization")
  action=$(printf '%s' "$page" | tr -d '\n' \
    | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
  callback=$(browser "$1" -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
    "$action")
  browser "$1" -o /dev/null "$callback"
  browser "$1" -o /dev/null "$APP/app/api/v1/session"
}

create() { # create <pessoa> <chave> <nome> <slug>: imprime "<status> <corpo>"
  local csrf
  csrf=$(awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1")
  browser "$1" -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations" \
    -H "Content-Type: application/json" -H "X-XSRF-TOKEN: $csrf" -H "Idempotency-Key: $2" \
    --data "{\"name\":\"$3\",\"slug\":\"$4\"}"
}

status_of() { printf '%s' "${1##* }"; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p"; }

admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }
as_runtime() { # as_runtime <organização> <sql>: como nexus_app, no contexto dessa organização;
  # nunca falha por si: várias sondas ESPERAM uma recusa, que quem chama compara
  printf "begin;\nselect set_config('app.tenant_id', '%s', true) \\gset\n%s;\nrollback;\n" "$1" "$2" \
    | docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
      psql -h localhost -U nexus_app -d nexus -At -q -v ON_ERROR_STOP=1 2>&1 | tail -n 1 || true
}

suffix=$(date +%s)
key_a=$(cat /proc/sys/kernel/random/uuid)
key_b=$(cat /proc/sys/kernel/random/uuid)

echo "== HTTP  Ana signs in and creates Empresa A"
create_laboratory_identities ana bruno
sign_in ana "$(username_of ana)"
first=$(create ana "$key_a" "Empresa A" "empresa-a-$suffix")
check "HTTP  Empresa A created" 201 "$(status_of "$first")"
org_a=$(field_of "$first" id)

echo "== HTTP  Ana repeats the same request (lost response, double click)"
again=$(create ana "$key_a" "Empresa A" "empresa-a-$suffix")
check "HTTP  repeat answered 201" 201 "$(status_of "$again")"
check "HTTP  repeat returns the same organization" "$org_a" "$(field_of "$again" id)"

echo "== HTTP  Ana reuses the key for something else"
reused=$(create ana "$key_a" "Outra Empresa" "outra-$suffix")
check "HTTP  key reused with another body is 409" 409 "$(status_of "$reused")"
check "HTTP  problem code" provisioning.idempotency_key_reused "$(field_of "$reused" code)"

echo "== HTTP  Bruno signs in and creates Empresa B"
sign_in bruno "$(username_of bruno)"
second=$(create bruno "$key_b" "Empresa B" "empresa-b-$suffix")
check "HTTP  Empresa B created" 201 "$(status_of "$second")"
org_b=$(field_of "$second" id)
taken=$(create bruno "$(cat /proc/sys/kernel/random/uuid)" "Cópia" "empresa-a-$suffix")
check "HTTP  Bruno cannot take Empresa A's slug" 409 "$(status_of "$taken")"

echo "== DB    what was stored for each organization (administrator, outside Row-Level Security)"
for org in "$org_a" "$org_b"; do
  label=$([ "$org" = "$org_a" ] && echo A || echo B)
  check "DB    $label: one organization" 1 "$(admin "select count(*) from tenants where id = '$org'")"
  check "DB    $label: one OWNER, the creator" 1 \
    "$(admin "select count(*) from memberships where tenant_id = '$org' and role = 'OWNER'")"
  check "DB    $label: FREE baseline" 1 \
    "$(admin "select count(*) from subscriptions where tenant_id = '$org' and plan_code = 'FREE' and ends_at is null")"
  check "DB    $label: usage counter at zero" 0 \
    "$(admin "select active_projects from usage where tenant_id = '$org'")"
  check "DB    $label: one audit event" 1 \
    "$(admin "select count(*) from audit_events where tenant_id = '$org' and action = 'organization.provisioned'")"
  check "DB    $label: one idempotency record" 1 \
    "$(admin "select count(*) from provisioning_requests where organization_id = '$org'")"
done
check "DB    Ana's repeat created nothing: one record for her key" 1 \
  "$(admin "select count(*) from provisioning_requests where idempotency_key = '$key_a'")"

echo "== DB    isolation, as the runtime role inside each organization's context"
check "DB    in A, B's organization is invisible" 0 \
  "$(as_runtime "$org_a" "select count(*) from tenants where id = '$org_b'")"
check "DB    in B, A's memberships are invisible" 0 \
  "$(as_runtime "$org_b" "select count(*) from memberships where tenant_id = '$org_a'")"
denied=$(as_runtime "$org_a" "insert into memberships (tenant_id, identity_id, role) select '$org_b', identity_id, 'OWNER' from memberships limit 1")
check "DB    from A, writing a membership into B is refused" refused \
  "$(case "$denied" in *row-level\ security*) echo refused ;; *) echo "$denied" ;; esac)"
check "DB    without a context nothing is visible" 0 \
  "$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres psql -h localhost -U nexus_app -d nexus -At -c "select count(*) from tenants")"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
