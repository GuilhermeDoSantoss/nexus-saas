#!/usr/bin/env bash
# Demonstração em laboratório da colaboração entre pessoas e organizações (ACC-03, ACC-04), pelo
# provedor de identidade real e pela API real do navegador (sessão e CSRF):
#
#   parte 1, convites: Ana cria uma organização e convida; só o SHA-256 do token é guardado, e a
#   role de execução não consegue lê-lo; a revogação é definitiva.
#   parte 2, colaboração: Ana (fundadora da empresa A) convida Bruno, que entra com um endereço
#   verificado e aceita; os papéis mudam e valem na hora; Carla cria a empresa B e também convida
#   Bruno; ele trabalha nas duas, com papéis independentes; Ana remove Bruno da A, e ele continua na
#   B. Recusas: reuso, convite de outra pessoa, endereço não verificado (Davi), convite vencido,
#   convite revogado e a saída do último OWNER. A trilha de auditoria é lida no fim.
#   parte 3, perda de autoridade (GOV-33): Carla torna Bruno ADMIN da empresa B, e ele convida Ana;
#   Carla o rebaixa, e o convite é revogado na mesma requisição; ele recupera o papel e o convite
#   antigo continua revogado, então o link antigo de Ana é recusado; um convite novo funciona; a
#   empresa A não é afetada.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --wait):
#   scripts/invitation-demo.sh
#
# Evidência, com rótulo na saída:
#   HTTP     o que a API do navegador respondeu (status, cabeçalhos e código do problema), só por
#            endpoints reais;
#   DB       o que o PostgreSQL guarda, lido pelo administrador do container ou como a role de
#            execução;
#   FIXTURE  um estado que o laboratório grava direto porque nenhuma API o produz sob demanda (um
#            convite já vencido); rotulado, e nunca apresentado como um caminho do produto.
#
# Os dados são sintéticos (Ana, Bruno, Carla e Davi, criados no realm local para esta execução e
# apagados no fim; o endereço de Davi não é verificado). Nenhum e-mail é enviado: o token passa da
# resposta da criação para o aceite, como quem convida passaria o link. Nada secreto é impresso: nem
# cookie, nem token, nem hash, nem senha. O script sai com 1 se alguma verificação falhar.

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
  curl -sS --noproxy '*' --max-time 15 -c "$jars/$person" -b "$jars/$person" "$@"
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

status_of() { printf '%s' "${1##* }"; }
code_of() { printf '%s' "${1% *}" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p'; }
field_of() { printf '%s' "${1% *}" | sed -n "s/.*\"$2\":\"\\([^\"]*\\)\".*/\\1/p"; }
admin() { docker compose exec -T postgres psql -U postgres -d nexus -At -c "$1"; }

echo "== HTTP  Ana signs in and creates an organization; Bruno signs in"
create_laboratory_identities ana bruno carla
create_unverified_laboratory_identity davi
sign_in ana "$(username_of ana)"
sign_in bruno "$(username_of bruno)"
created=$(browser ana -w ' %{http_code}' -X POST "$APP/app/api/v1/organizations" \
  -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
  -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
  --data "{\"name\":\"Convites Demo\",\"slug\":\"convites-$(date +%s)\"}")
check "HTTP  organization created" 201 "$(status_of "$created")"
org=$(field_of "$created" id)
invitations="/app/api/v1/organizations/$org/invitations"
address="convidada-$(date +%s)@example.com"

echo "== HTTP  Ana invites; the token comes once, with no-store"
headers="$jars/headers"
invited=$(browser ana -D "$headers" -w ' %{http_code}' -X POST "$APP$invitations" \
  -H "X-XSRF-TOKEN: $(csrf_of ana)" -H "Content-Type: application/json" \
  --data "{\"email\":\"  ${address^^} \",\"role\":\"MEMBER\"}")
check "HTTP  invitation created" 201 "$(status_of "$invited")"
check "HTTP  Cache-Control" no-store "$(tr -d '\r' <"$headers" | sed -n 's/^[Cc]ache-[Cc]ontrol: //p')"
check "HTTP  Location names the invitation" true \
  "$(grep -qi "^location: .*$invitations/$(field_of "$invited" id)" "$headers" && echo true || echo false)"
check "HTTP  address normalized" "$address" "$(field_of "$invited" email)"
check "HTTP  status" PENDING "$(field_of "$invited" status)"
id=$(field_of "$invited" id)
token=$(field_of "$invited" token)
check "HTTP  token has 43 URL-safe characters" 43 "$(printf '%s' "$token" | tr -cd 'A-Za-z0-9_-' | wc -c | tr -d ' ')"

echo "== HTTP  listing, duplicates and permissions"
listed=$(call ana GET "$invitations")
check "HTTP  OWNER lists invitations" 200 "$(status_of "$listed")"
check "HTTP  the listing never carries the token" 0 \
  "$(printf '%s' "${listed% *}" | grep -c -- "$token" || true)"
duplicate=$(call ana POST "$invitations" "{\"email\":\"$address\",\"role\":\"VIEWER\"}")
check "HTTP  second pending invitation to the address" 409 "$(status_of "$duplicate")"
check "HTTP  problem code" invitation.already_pending "$(code_of "$duplicate")"
outsider=$(call bruno GET "$invitations")
check "HTTP  a person outside the organization" 404 "$(status_of "$outsider")"
check "HTTP  problem code" tenant.not_found "$(code_of "$outsider")"
check "HTTP  outsider cannot revoke" 404 "$(status_of "$(call bruno DELETE "$invitations/$id")")"

echo "== DB    only the SHA-256 of the token is stored, and the runtime role cannot read it"
stored=$(admin "select encode(token_hash, 'hex') from invitations where id = '$id'")
check "DB    stored hash is the SHA-256 of the token" "$(printf '%s' "$token" | sha256sum | cut -d' ' -f1)" "$stored"
check "DB    no row holds the token text" 0 \
  "$(admin "select count(*) from invitations i, audit_events e where i::text like '%$token%' or e::text like '%$token%'")"
check "DB    validity is 168 hours" t "$(admin "select expires_at - created_at = interval '168 hours' from invitations where id = '$id'")"
runtime_read=$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
  psql -h localhost -U nexus_app -d nexus -At -c "select token_hash from invitations" 2>&1 || true)
check "DB    runtime role reading the hash" true \
  "$(printf '%s' "$runtime_read" | grep -q 'permission denied for table invitations' && echo true || echo false)"
# Controle positivo: o mesmo login lê as outras colunas; sem contexto de tenant, a política não
# mostra linha nenhuma, então a recusa acima é sobre a coluna, e não sobre o login.
check "DB    same login reads the other columns (no context, no row)" 0 \
  "$(docker compose exec -T -e PGPASSWORD="$NEXUS_DB_APP_PASSWORD" postgres \
    psql -h localhost -U nexus_app -d nexus -At -c "select count(id) from invitations")"

echo "== HTTP  Ana revokes; the invitation stays revoked"
check "HTTP  revoked" 204 "$(status_of "$(call ana DELETE "$invitations/$id")")"
again=$(call ana DELETE "$invitations/$id")
check "HTTP  revoking again" 409 "$(status_of "$again")"
check "HTTP  problem code" invitation.not_pending "$(code_of "$again")"
check "DB    status" REVOKED "$(admin "select status from invitations where id = '$id'")"
check "DB    audit events of the invitation" "invitation.created invitation.revoked" \
  "$(admin "select string_agg(action, ' ' order by occurred_at) from audit_events where resource_id = '$id'")"
check "DB    no membership was created by the invitation" 1 \
  "$(admin "select count(*) from memberships where tenant_id = '$org'")"

echo
echo "== PART 2  collaboration across two organizations"
sign_in carla "$(username_of carla)"
sign_in davi "$(username_of davi)"
identity_of() { browser "$1" "$APP/app/api/v1/session" | sed -n 's/.*"identityId":"\([^"]*\)".*/\1/p'; }
bruno_id=$(identity_of bruno)
ana_id=$(identity_of ana)
create_org() { # create_org <pessoa> <nome>: imprime o identificador da organização
  browser "$1" -sS -X POST "$APP/app/api/v1/organizations" -H "X-XSRF-TOKEN: $(csrf_of "$1")" \
    -H "Content-Type: application/json" -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$2\",\"slug\":\"col-$(cat /proc/sys/kernel/random/uuid | cut -c1-8)\"}" \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}
invite_to() { # invite_to <quem convida> <org> <e-mail> <papel>: imprime o token, nunca mostrado
  field_of "$(call "$1" POST "/app/api/v1/organizations/$2/invitations" \
    "{\"email\":\"$3\",\"role\":\"$4\"}")" token
}
accept_as() { call "$1" POST /app/api/v1/invitations/accept "{\"token\":\"$2\"}"; }

echo "== HTTP  Ana creates company A and is its OWNER on the FREE plan"
a=$(create_org ana "Empresa A")
check "HTTP  Ana reads company A" 200 "$(status_of "$(call ana GET "/app/api/v1/organizations/$a")")"
check "DB    Ana is OWNER of A" OWNER "$(admin "select role from memberships where tenant_id = '$a' and identity_id = '$ana_id'")"
check "DB    company A is on FREE" FREE "$(admin "select plan_code from subscriptions where tenant_id = '$a'")"

echo "== HTTP  Ana invites Bruno as MEMBER; Bruno accepts with his verified address"
t1=$(invite_to ana "$a" "$(email_of bruno)" MEMBER)
accepted=$(accept_as bruno "$t1")
check "HTTP  Bruno accepts" 200 "$(status_of "$accepted")"
check "HTTP  with the invited role" MEMBER "$(field_of "$accepted" role)"
check "HTTP  the response never carries the token" 0 "$(printf '%s' "${accepted% *}" | grep -c -- "$t1" || true)"
check "HTTP  reusing the token" invitation.not_pending "$(code_of "$(accept_as bruno "$t1")")"
check "HTTP  Ana sees Bruno among the members" true \
  "$(printf '%s' "$(call ana GET "/app/api/v1/organizations/$a/members")" | grep -q "$bruno_id" && echo true || echo false)"
check "HTTP  Bruno reads company A" 200 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$a")")"
check "HTTP  as MEMBER, Bruno cannot invite" 403 "$(status_of "$(call bruno POST "/app/api/v1/organizations/$a/invitations" '{"email":"x@example.com","role":"VIEWER"}')")"

echo "== HTTP  Ana makes Bruno ADMIN; it applies on his next request"
check "HTTP  role changed" 200 "$(status_of "$(call ana PATCH "/app/api/v1/organizations/$a/members/$bruno_id" '{"role":"ADMIN"}')")"
check "HTTP  as ADMIN, Bruno lists A's invitations" 200 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$a/invitations")")"

echo "== HTTP  Carla creates company B; Bruno has no access until invited"
b=$(create_org carla "Empresa B")
check "HTTP  Bruno asks for B" 404 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$b")")"
t2=$(invite_to carla "$b" "$(email_of bruno)" VIEWER)
check "HTTP  Bruno accepts B as VIEWER" VIEWER "$(field_of "$(accept_as bruno "$t2")" role)"
mine=$(call bruno GET /app/api/v1/organizations)
check "HTTP  Bruno lists both organizations" 2 \
  "$( (printf '%s' "$mine" | grep -o "$a"; printf '%s' "$mine" | grep -o "$b") | sort -u | wc -l | tr -d ' ')"
check "HTTP  roles stay independent: ADMIN in A lists invitations" 200 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$a/invitations")")"
check "HTTP  roles stay independent: VIEWER in B does not" 403 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$b/invitations")")"

echo "== HTTP  refusals"
t3=$(invite_to ana "$a" "$(email_of carla)" MEMBER)
check "HTTP  someone else's invitation" invitation.not_found "$(code_of "$(accept_as bruno "$t3")")"
t4=$(invite_to carla "$b" "$(email_of davi)" MEMBER)
check "HTTP  an unverified address" invitation.recipient_unverified "$(code_of "$(accept_as davi "$t4")")"
echo "FIXTURE moving Carla's invitation to A eight days into the past"
admin "set session_replication_role = replica; update invitations set created_at = created_at - interval '8 days', expires_at = expires_at - interval '8 days' where tenant_id = '$a' and email = '$(email_of carla)' and status = 'PENDING'" >/dev/null
check "HTTP  the invitations list shows it EXPIRED" true \
  "$(printf '%s' "$(call ana GET "/app/api/v1/organizations/$a/invitations")" | grep -q "\"email\":\"$(email_of carla)\",\"role\":\"MEMBER\",\"status\":\"EXPIRED\"" && echo true || echo false)"
check "HTTP  Carla accepts the expired invitation" invitation.not_pending "$(code_of "$(accept_as carla "$t3")")"
t6=$(invite_to ana "$a" "$(email_of carla)" MEMBER)
check "DB    the new invitation recorded the old one as EXPIRED" "EXPIRED PENDING" \
  "$(admin "select string_agg(status, ' ' order by created_at) from invitations where tenant_id = '$a' and email = '$(email_of carla)'")"
t6_id=$(admin "select id from invitations where tenant_id = '$a' and email = '$(email_of carla)' and status = 'PENDING'")
check "HTTP  Ana revokes it" 204 "$(status_of "$(call ana DELETE "/app/api/v1/organizations/$a/invitations/$t6_id")")"
check "HTTP  Carla accepts the revoked invitation" invitation.not_pending "$(code_of "$(accept_as carla "$t6")")"
check "DB    Carla never joined A" 0 "$(admin "select count(*) from memberships m join identities i on i.id = m.identity_id where m.tenant_id = '$a' and i.id = '$(identity_of carla)'")"
check "HTTP  the only OWNER cannot leave A" organization.last_owner \
  "$(code_of "$(call ana DELETE "/app/api/v1/organizations/$a/members/$ana_id")")"

echo "== HTTP  Ana removes Bruno from A; Bruno keeps B"
check "HTTP  removed" 204 "$(status_of "$(call ana DELETE "/app/api/v1/organizations/$a/members/$bruno_id")")"
check "HTTP  Bruno asks for A" 404 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$a")")"
check "HTTP  Bruno still reads B" 200 "$(status_of "$(call bruno GET "/app/api/v1/organizations/$b")")"

echo "== DB    the audit trail of each organization"
check "DB    company A" "invitation.created invitation.accepted membership.role_changed invitation.created invitation.created invitation.revoked membership.removed" \
  "$(admin "select string_agg(action, ' ' order by occurred_at, action) from audit_events where tenant_id = '$a' and action <> 'organization.provisioned'")"
check "DB    company B" "invitation.created invitation.accepted invitation.created" \
  "$(admin "select string_agg(action, ' ' order by occurred_at, action) from audit_events where tenant_id = '$b' and action <> 'organization.provisioned'")"
check "DB    no audit row carries a token or an address" 0 \
  "$(admin "select count(*) from audit_events where tenant_id in ('$a', '$b') and (audit_events::text like '%@%' or audit_events::text like '%$t1%' or audit_events::text like '%$t2%')")"

echo "== PART 3  invitations of someone who loses the authority to grant them (GOV-33)"
carla_id=$(identity_of carla)
echo "== HTTP  Carla makes Bruno ADMIN of B; Bruno invites Ana as MEMBER"
check "HTTP  Bruno is ADMIN of B" 200 "$(status_of "$(call carla PATCH "/app/api/v1/organizations/$b/members/$bruno_id" '{"role":"ADMIN"}')")"
t7=$(invite_to bruno "$b" "$(email_of ana)" MEMBER)
t7_id=$(admin "select id from invitations where tenant_id = '$b' and email = '$(email_of ana)' and status = 'PENDING'")
check "DB    Bruno's invitation is pending" PENDING "$(admin "select status from invitations where id = '$t7_id'")"

echo "== HTTP  Carla demotes Bruno to MEMBER: the invitation he can no longer grant is revoked"
correlation="lab-gov33-$(cat /proc/sys/kernel/random/uuid | cut -c1-8)"
demoted=$(browser carla -w ' %{http_code}' -X PATCH "$APP/app/api/v1/organizations/$b/members/$bruno_id" \
  -H "X-XSRF-TOKEN: $(csrf_of carla)" -H "Content-Type: application/json" \
  -H "X-Correlation-Id: $correlation" --data '{"role":"MEMBER"}')
check "HTTP  role change answered" 200 "$(status_of "$demoted")"
check "HTTP  the response still names the new role" MEMBER "$(field_of "$demoted" role)"
check "HTTP  Carla's listing shows the invitation REVOKED" true \
  "$(printf '%s' "$(call carla GET "/app/api/v1/organizations/$b/invitations")" | grep -q "\"id\":\"$t7_id\"[^}]*\"status\":\"REVOKED\"" && echo true || echo false)"
check "DB    one change, two events, same correlation, by Carla" \
  "invitation.revoked_on_authority_loss:$carla_id membership.role_changed:$carla_id" \
  "$(admin "select string_agg(action || ':' || actor_identity_id, ' ' order by action) from audit_events where tenant_id = '$b' and correlation_id = '$correlation'")"

echo "== HTTP  Bruno gets ADMIN back; the old invitation stays revoked"
check "HTTP  Bruno is ADMIN again" 200 "$(status_of "$(call carla PATCH "/app/api/v1/organizations/$b/members/$bruno_id" '{"role":"ADMIN"}')")"
check "DB    still revoked" REVOKED "$(admin "select status from invitations where id = '$t7_id'")"
check "HTTP  Ana's old link is refused" invitation.not_pending "$(code_of "$(accept_as ana "$t7")")"
t8=$(invite_to bruno "$b" "$(email_of ana)" MEMBER)
joined=$(accept_as ana "$t8")
check "HTTP  a new invitation works" 200 "$(status_of "$joined")"
check "HTTP  Ana joins B as MEMBER" MEMBER "$(field_of "$joined" role)"

echo "== DB    company A is untouched"
check "DB    Ana is still OWNER of A" "OWNER ACTIVE" "$(admin "select role || ' ' || status from memberships where tenant_id = '$a' and identity_id = '$ana_id'")"
check "DB    no revocation on authority loss in A" 0 "$(admin "select count(*) from audit_events where tenant_id = '$a' and action = 'invitation.revoked_on_authority_loss'")"
check "DB    no audit row of B carries a token or an address" 0 \
  "$(admin "select count(*) from audit_events where tenant_id = '$b' and (audit_events::text like '%@%' or audit_events::text like '%$t7%' or audit_events::text like '%$t8%')")"

if [ "$failures" -ne 0 ]; then
  printf '%s check(s) failed\n' "$failures"
  exit 1
fi
echo "All checks passed."
