#!/usr/bin/env bash
# Demonstração em laboratório da leitura e da alteração de projetos (PRJ-02, PRJ-03), dos
# participantes deles (PRJ-05) e das tarefas (TSK-02) numa empresa com várias pessoas: quem vê qual
# projeto, como uma atribuição abre um projeto, como a versão protege uma alteração, como duas
# empresas ficam separadas e como um membro que sai e volta não recupera nenhum projeto antigo.
# Provedor de identidade real, API real do navegador com sessão e CSRF, e PostgreSQL real por trás
# do ambiente do Compose.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/project-workspace-demo.sh
#
# Elenco (pessoas sintéticas, criadas no realm local para esta execução e apagadas no fim,
# scripts/lib/laboratory-identities.sh): Ana é a proprietária da empresa; Bruno aceita um convite
# como MANAGER; Carla aceita um como MEMBER. Bruno também é dono de outra empresa.
#
# Três tipos de evidência, identificados na saída:
#   HTTP     o que a API do navegador respondeu, só por endpoints reais;
#   DB       o que o PostgreSQL guarda, lido pelo administrador do contêiner;
#   NOT YET  o que fica fora deste laboratório, declarado em vez de simulado.
#
# Nada secreto é impresso: nem cookie, token, senha ou token de convite. O status de saída é 1 se
# alguma verificação falhar.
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

call() { # call <pessoa> <método> <caminho> [corpo]: imprime "<corpo> <status>"
  if [ $# -ge 4 ]; then
    browser "$1" -w ' %{http_code}' -X "$2" "$APP$3" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
      -H "Content-Type: application/json" --data "$4"
  else
    browser "$1" -w ' %{http_code}' -X "$2" "$APP$3" -H "X-XSRF-TOKEN: $(csrf_of "$1")"
  fi
}

# patch_as <pessoa> <caminho> <if-match> <corpo> <arquivo de cabeçalhos>: imprime "<corpo>
# <status>". O token é lido antes da chamada, para que chamadas simultâneas de uma pessoa nunca
# escrevam os cookies ao mesmo tempo.
patch_as() {
  local token=${6:-$(csrf_of "$1")}
  curl -sS --noproxy '*' --max-time 30 -b "$jars/$1" -D "$5" -w ' %{http_code}' \
    -X PATCH "$APP$2" -H "X-XSRF-TOKEN: $token" -H "Content-Type: application/json" \
    -H "If-Match: $3" --data "$4"
}

status_of() { printf '%s' "${1##* }"; }
code_of() { printf '%s' "${1% *}" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p'; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\\([^\"]*\\)\".*/\\1/p"; }
ids_of() { printf '%s' "${1% *}" | grep -o '"id":"[^"]*"' | sed 's/"id":"//;s/"//' | tr '\n' ' ' | sed 's/ $//'; }
header_of() { tr -d '\r' <"$1" | sed -n "s/^$2: //Ip" | head -n 1; }
admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }
identity_of() { browser "$1" "$APP/app/api/v1/session" | sed -n 's/.*"identityId":"\([^"]*\)".*/\1/p'; }

create_org() { # create_org <pessoa> <nome>: imprime o identificador da organização
  browser "$1" -X POST "$APP/app/api/v1/organizations" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
    -H "Content-Type: application/json" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$2\",\"slug\":\"prj-$(cat /proc/sys/kernel/random/uuid | cut -c1-8)\"}" \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}
invite_to() { # invite_to <quem convida> <org> <e-mail> <papel>: imprime o token, nunca mostrado
  field_of "$(call "$1" POST "/app/api/v1/organizations/$2/invitations" \
    "{\"email\":\"$3\",\"role\":\"$4\"}")" token
}
accept_as() { call "$1" POST /app/api/v1/invitations/accept "{\"token\":\"$2\"}"; }
create_project() { field_of "$(call "$1" POST "/app/api/v1/organizations/$2/projects" "{\"name\":\"$3\"}")" id; }

headers="$jars/headers"

echo "== HTTP  Ana creates Empresa A (OWNER, FREE); Bruno joins as MANAGER and Carla as MEMBER"
create_laboratory_identities ana bruno carla
sign_in ana "$(username_of ana)"
sign_in bruno "$(username_of bruno)"
sign_in carla "$(username_of carla)"
a=$(create_org ana "Empresa A")
check "HTTP  Empresa A created" 36 "${#a}"
check "DB    Ana is OWNER of A on FREE" "OWNER FREE" \
  "$(admin "select m.role || ' ' || s.plan_code from memberships m join subscriptions s on s.tenant_id = m.tenant_id where m.tenant_id = '$a' and m.identity_id = '$(identity_of ana)'")"
check "HTTP  Bruno accepts as MANAGER" MANAGER \
  "$(field_of "$(accept_as bruno "$(invite_to ana "$a" "$(email_of bruno)" MANAGER)")" role)"
check "HTTP  Carla accepts as MEMBER" MEMBER \
  "$(field_of "$(accept_as carla "$(invite_to ana "$a" "$(email_of carla)" MEMBER)")" role)"

echo "== HTTP  Ana creates two projects; Bruno creates his own"
site=$(create_project ana "$a" "Site institucional")
app=$(create_project ana "$a" "Aplicativo")
bruno_project=$(create_project bruno "$a" "Campanha do Bruno")
check "HTTP  three projects created" "36 36 36" "${#site} ${#app} ${#bruno_project}"

echo "== HTTP  Ana assigns Carla to the site project (PRJ-05)"
carla_id=$(identity_of carla)
members_site="/app/api/v1/organizations/$a/projects/$site/members"
check "HTTP  Carla cannot assign herself: MEMBER manages no participants" 403 \
  "$(status_of "$(call carla PUT "$members_site/$carla_id")")"
check "HTTP  Bruno cannot assign to a project he is not on" project.not_found \
  "$(code_of "$(call bruno PUT "$members_site/$carla_id")")"
check "HTTP  Ana assigns Carla" 204 "$(status_of "$(call ana PUT "$members_site/$carla_id")")"
check "HTTP  assigning again changes nothing" 204 "$(status_of "$(call ana PUT "$members_site/$carla_id")")"
check "HTTP  Carla sees the site's participants: Ana and herself" 2 \
  "$(printf '%s' "$(call carla GET "$members_site")" | grep -o '"identityId"' | wc -l | tr -d ' ')"

echo "== HTTP  Ana creates a task on the site project for Carla (TSK-02)"
tasks_site="/app/api/v1/organizations/$a/projects/$site/tasks"
task_answer=$(call ana POST "$tasks_site" "{\"title\":\"Revisar textos\",\"assigneeId\":\"$carla_id\",\"dueDate\":\"2027-03-31\"}")
check "HTTP  task created" 201 "$(status_of "$task_answer")"
task_id=$(field_of "$task_answer" id)
check "HTTP  the task is born TODO" TODO "$(field_of "$task_answer" status)"
check "HTTP  Carla (MEMBER) cannot create tasks" 403 "$(status_of "$(call carla POST "$tasks_site" '{"title":"Minha"}')")"
check "HTTP  Carla lists the site's tasks and finds hers" "$task_id" \
  "$(ids_of "$(call carla GET "$tasks_site?assigneeId=$carla_id")")"
check "HTTP  a status filter that is not a status" task.invalid_filter \
  "$(code_of "$(call carla GET "$tasks_site?status=feito")")"

echo "== HTTP  Carla, the responsible MEMBER, moves the status of her task (TSK-03)"
task_path="$tasks_site/$task_id"
moved=$(patch_as carla "$task_path" '"0"' '{"status":"IN_PROGRESS"}' "$jars/task-headers")
check "HTTP  Carla starts her task" 200 "$(status_of "$moved")"
check "HTTP  the task moved to IN_PROGRESS" IN_PROGRESS "$(field_of "$moved" status)"
check "HTTP  its ETag moved to version 1" '"1"' "$(header_of "$jars/task-headers" ETag)"
check "HTTP  Carla cannot rename it" 403 \
  "$(status_of "$(patch_as carla "$task_path" '"1"' '{"title":"Meu"}' "$jars/task-headers")")"
check "HTTP  a stale ETag is refused" task.version_mismatch \
  "$(code_of "$(patch_as ana "$task_path" '"0"' '{"title":"Velha"}' "$jars/task-headers")")"
check "DB    the move is audited with Carla as actor" 1 \
  "$(admin "select count(*) from audit_events where tenant_id = '$a' and action = 'task.status_changed' and resource_id = '$task_id' and actor_identity_id = '$(identity_of carla)'")"

echo "== HTTP  each person lists what they may read"
check "HTTP  Ana (OWNER) sees all three, newest first" "$bruno_project $app $site" \
  "$(ids_of "$(call ana GET "/app/api/v1/organizations/$a/projects")")"
check "HTTP  Bruno (MANAGER) sees only the project he created" "$bruno_project" \
  "$(ids_of "$(call bruno GET "/app/api/v1/organizations/$a/projects")")"
check "HTTP  Carla (MEMBER) sees only the project she is assigned to" "$site" \
  "$(ids_of "$(call carla GET "/app/api/v1/organizations/$a/projects")")"
check "HTTP  Carla reading the app project: as if it did not exist" project.not_found \
  "$(code_of "$(call carla GET "/app/api/v1/organizations/$a/projects/$app")")"
check "HTTP  Carla changing her project: MEMBER changes no project" 403 \
  "$(status_of "$(patch_as carla "/app/api/v1/organizations/$a/projects/$site" '"0"' '{"name":"X"}' "$headers")")"

echo "== HTTP  Ana changes the site project with its version"
browser ana -D "$headers" -o /dev/null "$APP/app/api/v1/organizations/$a/projects/$site"
etag=$(header_of "$headers" ETag)
check "HTTP  the read names version 0" '"0"' "$etag"
changed=$(patch_as ana "/app/api/v1/organizations/$a/projects/$site" "$etag" \
  '{"name":"Site institucional 2027","description":"Nova identidade visual"}' "$headers")
check "HTTP  change accepted" 200 "$(status_of "$changed")"
check "HTTP  the answer names version 1" '"1"' "$(header_of "$headers" ETag)"
check "HTTP  stale version is refused" project.version_mismatch \
  "$(code_of "$(patch_as ana "/app/api/v1/organizations/$a/projects/$site" '"0"' '{"name":"Velho"}' "$headers")")"
check "HTTP  without If-Match the change is refused" 428 \
  "$(status_of "$(call ana PATCH "/app/api/v1/organizations/$a/projects/$site" '{"name":"Sem versao"}')")"

echo "== HTTP  two changes of the app project from the same version at once (two open tabs)"
token_ana=$(csrf_of ana)
token_bruno=$(csrf_of bruno)
patch_as ana "/app/api/v1/organizations/$a/projects/$app" '"0"' '{"name":"Versao da Ana"}' "$jars/h1" "$token_ana" >"$jars/r1" &
patch_as ana "/app/api/v1/organizations/$a/projects/$app" '"0"' '{"name":"Versao paralela"}' "$jars/h2" "$token_ana" >"$jars/r2" &
wait
outcomes="$(status_of "$(cat "$jars/r1")") $(status_of "$(cat "$jars/r2")")"
check "HTTP  one change applied, the other refused" "200 412" \
  "$(printf '%s\n' $outcomes | sort | tr '\n' ' ' | sed 's/ $//')"
check "DB    the app project moved one version" 1 "$(admin "select version from projects where id = '$app'")"
check "HTTP  Bruno cannot change a project he is not assigned to" project.not_found \
  "$(code_of "$(patch_as bruno "/app/api/v1/organizations/$a/projects/$app" '"1"' '{"name":"Do Bruno"}' "$headers" "$token_bruno")")"

echo "== HTTP  Bruno recovers from a conflict on his own project"
patch_as ana "/app/api/v1/organizations/$a/projects/$bruno_project" '"0"' '{"description":"Ajuste da Ana"}' "$headers" >/dev/null
check "HTTP  Bruno, still at version 0, gets 412" 412 \
  "$(status_of "$(patch_as bruno "/app/api/v1/organizations/$a/projects/$bruno_project" '"0"' '{"name":"Campanha 2027"}' "$headers" "$token_bruno")")"
browser bruno -D "$headers" -o /dev/null "$APP/app/api/v1/organizations/$a/projects/$bruno_project"
current=$(header_of "$headers" ETag)
check "HTTP  reading again gives the current version" '"1"' "$current"
check "HTTP  his change from it succeeds" 200 \
  "$(status_of "$(patch_as bruno "/app/api/v1/organizations/$a/projects/$bruno_project" "$current" '{"name":"Campanha 2027"}' "$headers" "$token_bruno")")"

echo "== HTTP  Bruno also owns Empresa B; the two lists stay apart"
b=$(create_org bruno "Empresa B")
own_b=$(create_project bruno "$b" "Projeto de B")
check "HTTP  Bruno's list in B shows only B's project" "$own_b" \
  "$(ids_of "$(call bruno GET "/app/api/v1/organizations/$b/projects")")"
check "HTTP  Bruno's list in A is unchanged" "$bruno_project" \
  "$(ids_of "$(call bruno GET "/app/api/v1/organizations/$a/projects")")"
check "HTTP  Ana cannot reach B" tenant.not_found \
  "$(code_of "$(call ana GET "/app/api/v1/organizations/$b/projects")")"

echo "== DB    consumption and audit trail"
check "DB    A's usage counter equals its active projects" "3 3" \
  "$(admin "select (select active_projects from usage where tenant_id = '$a') || ' ' || (select count(*) from projects where tenant_id = '$a' and status = 'ACTIVE')")"
check "DB    B's usage counter" 1 "$(admin "select active_projects from usage where tenant_id = '$b'")"
check "DB    one project.updated per applied change in A" 4 \
  "$(admin "select count(*) from audit_events where tenant_id = '$a' and action = 'project.updated'")"
check "DB    no audit row carries a project name" 0 \
  "$(admin "select count(*) from audit_events where tenant_id = '$a' and audit_events::text like '%Site institucional%'")"

echo "== HTTP  Bruno brings Carla into his own project, then Carla leaves Empresa A and returns"
check "HTTP  Bruno (assigned MANAGER) assigns Carla to his project" 204 \
  "$(status_of "$(call bruno PUT "/app/api/v1/organizations/$a/projects/$bruno_project/members/$carla_id")")"
check "HTTP  Carla now lists two projects" 2 \
  "$(ids_of "$(call carla GET "/app/api/v1/organizations/$a/projects")" | wc -w | tr -d ' ')"
check "HTTP  Ana removes Carla from Empresa A" 204 \
  "$(status_of "$(call ana DELETE "/app/api/v1/organizations/$a/members/$carla_id")")"
check "DB    no assignment of Carla is left in A" 0 \
  "$(admin "select count(*) from project_members where tenant_id = '$a' and identity_id = '$carla_id'")"
check "DB    Carla's task stays, without assignee (GOV-05)" "IN_PROGRESS -" \
  "$(admin "select status || ' ' || coalesce(assignee_identity_id::text, '-') from tasks where id = '$task_id'")"
check "DB    the unassignment is audited with Ana as actor" 1 \
  "$(admin "select count(*) from audit_events where tenant_id = '$a' and action = 'task.unassigned' and resource_id = '$task_id' and actor_identity_id = '$(identity_of ana)'")"
check "DB    each removed assignment is audited with Ana as actor" 2 \
  "$(admin "select count(*) from audit_events where tenant_id = '$a' and action = 'project.member_unassigned' and actor_identity_id = '$(identity_of ana)'")"
check "HTTP  Carla accepts a new invitation, now as MANAGER" MANAGER \
  "$(field_of "$(accept_as carla "$(invite_to ana "$a" "$(email_of carla)" MANAGER)")" role)"
check "HTTP  back in A, Carla lists no old project" "" \
  "$(ids_of "$(call carla GET "/app/api/v1/organizations/$a/projects")")"
check "HTTP  and the site project does not exist for her" project.not_found \
  "$(code_of "$(call carla GET "/app/api/v1/organizations/$a/projects/$site")")"

echo "== NOT YET the regression and isolation suite of tasks (TSK-04) is not part of this lab"

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi
