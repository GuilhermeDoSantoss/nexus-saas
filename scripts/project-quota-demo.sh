#!/usr/bin/env bash
# Demonstração em laboratório da criação de projetos dentro da quota do plano (PRJ-01, ENT-02,
# ENT-03) e do arquivamento, que devolve uma vaga (PRJ-04). Duas pessoas sintéticas entram pelo
# provedor de identidade real, cada uma cria uma organização (plano FREE, 5 projetos ativos) e
# depois cria projetos pela API real do navegador, com sessão e CSRF. Ana preenche as cinco vagas da
# Empresa A, tem o sexto projeto recusado, arquiva um e cria o sexto na vaga que ele liberou. A
# Empresa B, de Bruno, mantém a própria quota, não é alcançada a partir da A e resolve uma rajada de
# criações simultâneas sem passar do limite. O banco é inspecionado para mostrar o que ficou
# gravado.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/project-quota-demo.sh
#
# Dois tipos de evidência, identificados na saída:
#   HTTP  o que a API do navegador respondeu (status, código do problema, Location, ETag);
#   DB    o que o PostgreSQL guarda, lido pelo administrador do contêiner, e o que a role de
#         execução (nexus_app) vê no contexto de cada organização.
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
  curl -sS --noproxy '*' --max-time 30 -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <pessoa> <usuário>
  local authorization page action callback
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

csrf_of() { awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1"; }

organization() { # organization <pessoa> <nome> <slug>: imprime o identificador da organização nova
  browser "$1" -X POST "$APP/app/api/v1/organizations" \
    -H "Content-Type: application/json" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$2\",\"slug\":\"$3\"}" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

# project <pessoa> <organização> <nome> <arquivo de cabeçalhos>: imprime "<corpo> <status>", e os
# cabeçalhos da resposta vão para o arquivo. Lê o token CSRF uma vez, antes da chamada, para que
# chamadas simultâneas da mesma pessoa nunca escrevam os cookies ao mesmo tempo.
project() {
  local token=${5:-$(csrf_of "$1")}
  curl -sS --noproxy '*' --max-time 30 -b "$jars/$1" -D "$4" -w ' %{http_code}' \
    -X POST "$APP/app/api/v1/organizations/$2/projects" \
    -H "Content-Type: application/json" -H "X-XSRF-TOKEN: $token" \
    --data "{\"name\":\"$3\"}"
}

status_of() { printf '%s' "${1##* }"; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p"; }
header_of() { tr -d '\r' <"$1" | sed -n "s/^$2: //Ip" | head -n 1; }

admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }
as_runtime() { # as_runtime <organização> <sql>: como nexus_app, no contexto dessa organização
  printf "begin;\nselect set_config('app.tenant_id', '%s', true) \\gset\n%s;\nrollback;\n" "$1" "$2" \
    | docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
      psql -h localhost -U nexus_app -d nexus -At -q -v ON_ERROR_STOP=1 2>&1 | tail -n 1 || true
}

suffix=$(date +%s)
headers="$jars/headers"

echo "== HTTP  Ana signs in and creates Empresa A (FREE: 5 active projects)"
create_laboratory_identities ana bruno
sign_in ana "$(username_of ana)"
org_a=$(organization ana "Empresa A" "empresa-a-$suffix")
check "HTTP  Empresa A created" 36 "${#org_a}"

echo "== HTTP  Ana creates five projects"
first=$(project ana "$org_a" "Projeto 1" "$headers")
check "HTTP  project 1 created" 201 "$(status_of "$first")"
project_id=$(field_of "$first" id)
check "HTTP  Location names the new project" \
  "/app/api/v1/organizations/$org_a/projects/$project_id" "$(header_of "$headers" Location)"
check "HTTP  ETag is the first version" '"0"' "$(header_of "$headers" ETag)"
check "HTTP  status ACTIVE" ACTIVE "$(field_of "$first" status)"
for n in 2 3 4 5; do
  check "HTTP  project $n created" 201 "$(status_of "$(project ana "$org_a" "Projeto $n" "$headers")")"
done

echo "== HTTP  the sixth is refused by the plan"
sixth=$(project ana "$org_a" "Projeto 6" "$headers")
check "HTTP  sixth project is 409" 409 "$(status_of "$sixth")"
check "HTTP  problem code" entitlements.quota_exceeded "$(field_of "$sixth" code)"

echo "== DB    Empresa A after the refusal (administrator)"
check "DB    A: usage counter" 5 "$(admin "select active_projects from usage where tenant_id = '$org_a'")"
check "DB    A: active projects" 5 \
  "$(admin "select count(*) from projects where tenant_id = '$org_a' and status = 'ACTIVE'")"
check "DB    A: creator assigned to each" 5 \
  "$(admin "select count(*) from project_members where tenant_id = '$org_a'")"
check "DB    A: one project.created per project" 5 \
  "$(admin "select count(*) from audit_events where tenant_id = '$org_a' and action = 'project.created'")"
check "DB    A: nothing named Projeto 6" 0 \
  "$(admin "select count(*) from projects where tenant_id = '$org_a' and name = 'Projeto 6'")"

echo "== HTTP  Ana archives one project and the slot comes back (PRJ-04)"
archive() { # archive <pessoa> <organização> <projeto> <if-match>: imprime o status
  curl -sS --noproxy '*' --max-time 30 -b "$jars/$1" -o /dev/null -w '%{http_code}' \
    -X DELETE "$APP/app/api/v1/organizations/$2/projects/$3" \
    -H "X-XSRF-TOKEN: $(csrf_of "$1")" -H "If-Match: $4"
}
browser ana -D "$headers" -o /dev/null "$APP/app/api/v1/organizations/$org_a/projects/$project_id"
check "HTTP  the project to archive is at version 0" '"0"' "$(header_of "$headers" ETag)"
check "HTTP  archive accepted" 204 "$(archive ana "$org_a" "$project_id" '"0"')"
check "DB    A: usage counter down to 4" 4 "$(admin "select active_projects from usage where tenant_id = '$org_a'")"
check "DB    A: the archived project is kept, ARCHIVED, with its archiving time" "ARCHIVED true" \
  "$(admin "select status || ' ' || (archived_at is not null) from projects where id = '$project_id'")"
check "HTTP  the archived project stays readable" ARCHIVED \
  "$(field_of "$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$org_a/projects/$project_id")" status)"
check "HTTP  archiving again with the old tag" 412 "$(archive ana "$org_a" "$project_id" '"0"')"
check "DB    A: still 4, no slot freed twice" 4 "$(admin "select active_projects from usage where tenant_id = '$org_a'")"
check "HTTP  a new project now fits" 201 "$(status_of "$(project ana "$org_a" "Projeto 6" "$headers")")"
check "DB    A: usage counter back to 5, equal to the active projects" "5 5" \
  "$(admin "select (select active_projects from usage where tenant_id = '$org_a') || ' ' || (select count(*) from projects where tenant_id = '$org_a' and status = 'ACTIVE')")"
check "DB    A: the archived project's history" "project.created project.archived" \
  "$(admin "select string_agg(action, ' ' order by occurred_at, id) from audit_events where tenant_id = '$org_a' and resource_id = '$project_id'")"
check "HTTP  and the plan's limit still holds" 409 "$(status_of "$(project ana "$org_a" "Projeto 7" "$headers")")"

echo "== HTTP  Ana reads A's usage and subscription (ENT-05)"
usage_a=$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$org_a/usage")
check "HTTP  usage answered" 200 "$(status_of "$usage_a")"
check "HTTP  usage, limit and slots as the counter says" '"activeProjectLimit":5,"activeProjects":5,"slotsLeft":0,"overLimit":false' \
  "$(printf '%s' "${usage_a% *}" | grep -o '"activeProjectLimit":[0-9]*,"activeProjects":[0-9]*,"slotsLeft":[0-9]*,"overLimit":[a-z]*')"
subscription_a=$(browser ana -w ' %{http_code}' "$APP/app/api/v1/organizations/$org_a/subscription")
check "HTTP  subscription answered" 200 "$(status_of "$subscription_a")"
check "HTTP  A is on FREE, with no paid period" '"plan":"FREE","period":null' \
  "$(printf '%s' "${subscription_a% *}" | grep -o '"plan":"FREE","period":null')"

echo "== HTTP  Bruno signs in and creates Empresa B, with its own quota"
sign_in bruno "$(username_of bruno)"
org_b=$(organization bruno "Empresa B" "empresa-b-$suffix")
check "HTTP  Empresa B created" 36 "${#org_b}"
check "HTTP  Bruno creates in B while A is full" 201 \
  "$(status_of "$(project bruno "$org_b" "Projeto B1" "$headers")")"

echo "== HTTP  isolation between the organizations"
foreign=$(project bruno "$org_a" "Intruso" "$headers")
check "HTTP  Bruno creating in A is 404" 404 "$(status_of "$foreign")"
check "HTTP  problem code" tenant.not_found "$(field_of "$foreign" code)"
check "HTTP  Ana creating in B is 404" 404 "$(status_of "$(project ana "$org_b" "Intrusa" "$headers")")"

echo "== HTTP  Bruno sends 8 creations at once for B's 4 remaining slots"
token=$(csrf_of bruno)
for n in 1 2 3 4 5 6 7 8; do
  project bruno "$org_b" "Paralelo $n" "$jars/h$n" "$token" >"$jars/r$n" &
done
wait
created=0
refused=0
for n in 1 2 3 4 5 6 7 8; do
  case "$(status_of "$(cat "$jars/r$n")")" in
    201) created=$((created + 1)) ;;
    409) refused=$((refused + 1)) ;;
  esac
done
check "HTTP  parallel creations accepted" 4 "$created"
check "HTTP  parallel creations refused by the plan" 4 "$refused"

echo "== DB    Empresa B and the isolation (administrator, then the runtime role)"
check "DB    B: usage counter" 5 "$(admin "select active_projects from usage where tenant_id = '$org_b'")"
check "DB    B: active projects" 5 \
  "$(admin "select count(*) from projects where tenant_id = '$org_b' and status = 'ACTIVE'")"
check "DB    B: one project.created per project" 5 \
  "$(admin "select count(*) from audit_events where tenant_id = '$org_b' and action = 'project.created'")"
check "DB    A untouched by B's activity" 5 \
  "$(admin "select active_projects from usage where tenant_id = '$org_a'")"
check "DB    in A, B's projects are invisible" 0 \
  "$(as_runtime "$org_a" "select count(*) from projects where tenant_id = '$org_b'")"
check "DB    in A, A's own projects are visible (5 active, 1 archived)" 6 \
  "$(as_runtime "$org_a" "select count(*) from projects")"
denied=$(as_runtime "$org_a" "update usage set active_projects = 0 where tenant_id = '$org_b' returning tenant_id")
check "DB    from A, B's counter cannot be reached" "" "$denied"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
