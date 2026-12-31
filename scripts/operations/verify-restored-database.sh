#!/usr/bin/env bash
#
# Prova que um banco restaurado é o backup de onde veio, com o modelo de segurança intacto (VAL-03).
# Roda depois de restore-postgres.sh e antes de qualquer aplicação se conectar ao destino.
#
# Uso:
#   PGPASSWORD=<administrador> NEXUS_DB_APP_PASSWORD=<role de runtime> \
#     scripts/operations/verify-restored-database.sh \
#     --backup /secure/backups/nexus-20261221T090000Z.dump \
#     --host 127.0.0.1 --port 5433 --database nexus --user postgres
#
# As conferências, cada uma um motivo para recusar o banco restaurado:
#   1. Impressão do catálogo idêntica à tirada com o backup: donos, concessões (as de coluna
#      também), ENABLE e FORCE Row-Level Security, cada policy, as funções de consulta (SECURITY
#      DEFINER, search_path fixo, dono nexus_lookup, concessões de EXECUTE), constraints, índices,
#      atributos das roles e grupos.
#   2. Impressão dos dados idêntica: cada tabela, contagem de linhas e resumo do conteúdo, com o
#      histórico do Liquibase incluído (para a aplicação não repetir nenhuma migration).
#   3. Isolamento, como a própria role de runtime (nexus_app), e não como o administrador:
#      sem organização nada é visível; com o contexto de cada uma, só ela é visível; um contexto
#      malformado falha; as identidades não são lidas diretamente; a consulta de identidade responde
#      a um principal registrado, e nada a um desconhecido; cada organização vê exatamente as
#      próprias memberships, e a consulta delas devolve exatamente as ativas de um principal
#      (ORG-06); os registros de idempotência não são lidos diretamente, e a consulta do
#      provisionamento responde só à própria identidade (ORG-02); um período de plano não é gravado
#      para outra organização (ENT-01); cada organização vê exatamente os próprios projetos, e todo
#      contador de uso é igual aos projetos ativos (PRJ-01, ENT-02); a mudança de um projeto move a
#      versão em um, e a hora do arquivamento não é gravada pela aplicação (PRJ-03, PRJ-04); um
#      projeto arquivado não volta a ativo, nem pelo administrador (PRJ-04); nenhuma participação em
#      projeto é de uma membership revogada (PRJ-05); cada organização vê exatamente os próprios
#      pagamentos, com o que aconteceu com o dinheiro (PAY-10); os estados por que cada pagamento
#      passou terminam no estado dele; a role de runtime não os lê, nem o que só a operação da
#      plataforma precisa; nenhum desfecho se desfaz e nenhum registro financeiro sai, nem pelo
#      administrador (PAY-02); todo pagamento confirmado tem o período do PRO que comprou, ou a
#      divergência que diz por que não, e todo período do PRO tem um pagamento confirmado (PAY-04);
#      nenhum pagamento sem desfecho ficou fora da reconciliação (PAY-06); a trilha de auditoria
#      continua recusando mudanças, até do administrador (AUD-01).
#   4. As constraints continuam recusando dado inválido (dentro de uma transação desfeita).
# A saída só cita tabelas e contagens: nenhuma linha, identificador ou segredo é impresso.

# shellcheck source-path=SCRIPTDIR
# shellcheck source=lib/postgres-tools.sh
. "$(dirname "$0")/lib/postgres-tools.sh"

backup="" host="" port="" database="" user=""
while [ $# -gt 0 ]; do
  case "$1" in
    --backup) backup=$2; shift 2 ;;
    --host) host=$2; shift 2 ;;
    --port) port=$2; shift 2 ;;
    --database) database=$2; shift 2 ;;
    --user) user=$2; shift 2 ;;
    *) die "unknown argument: $1" ;;
  esac
done
[ -n "$backup" ] && [ -n "$host" ] && [ -n "$port" ] && [ -n "$database" ] && [ -n "$user" ] \
  || die "usage: verify-restored-database.sh --backup FILE --host H --port P --database D --user U"
require_env PGPASSWORD NEXUS_DB_APP_PASSWORD
backup_dir=$(cd "$(dirname "$backup")" && pwd -P)
base=$(basename "$backup" .dump)
check_connection target "$host" "$port" "$database" "$user"

failures=0
pass() { log "PASS  $*"; }
fail() {
  log "FAIL  $*"
  failures=$((failures + 1))
}
admin() { psql_query "$host" "$port" "$database" "$user" "$1"; }
# Roda como a role de runtime, com a senha dela. Sempre termina bem e devolve o que o PostgreSQL
# respondeu, mensagem de erro incluída: várias perguntas abaixo ESPERAM uma recusa.
as_app() {
  (
    export PGPASSWORD="$NEXUS_DB_APP_PASSWORD"
    pg_tool "" psql -X -v ON_ERROR_STOP=1 -At -h "$host" -p "$port" -d "$database" -U nexus_app \
      -c "$1" 2>&1
  ) || true
}
# A resposta do administrador a uma instrução que se ESPERA que falhe, mensagem de erro incluída.
admin_expecting_error() { psql_query "$host" "$port" "$database" "$user" "$1" 2>&1 || true; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# 1. Catálogo
psql_file "$host" "$port" "$database" "$user" catalog-fingerprint.sql >"$work/catalog"
if diff -u "$backup_dir/$base.catalog" "$work/catalog" >"$work/catalog.diff"; then
  pass "catalog identical to the backup ($(wc -l <"$work/catalog" | tr -d ' ') facts)"
else
  fail "catalog differs from the backup:"
  grep -E '^[-+][a-z]' "$work/catalog.diff" >&2 || true
fi

# 2. Dados, histórico do Liquibase incluído
psql_file "$host" "$port" "$database" "$user" data-fingerprint.sql >"$work/data"
if diff -q "$backup_dir/$base.data" "$work/data" >/dev/null; then
  pass "data identical to the backup ($(wc -l <"$work/data" | tr -d ' ') tables, $(admin "select count(*) from public.databasechangelog") changesets recorded)"
else
  fail "data differs from the backup in: $(diff "$backup_dir/$base.data" "$work/data" \
    | sed -n 's/^[<>] table|\([^|]*\)|.*/\1/p' | sort -u | tr '\n' ' ')"
fi

# 3. Isolamento, como a role de runtime
visible=$(as_app "select count(*) from public.tenants")
if [ "$visible" = 0 ]; then
  pass "no tenant context: no organization visible"
else
  fail "no tenant context: expected 0 organizations, got $visible"
fi

tenants=$(admin "select count(*) from public.tenants")
isolated=0
for tenant in $(admin "select id from public.tenants order by id"); do
  seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                 select count(*) || ':' || count(*) filter (where id = '$tenant') from public.tenants;
                 commit;" | sed -n 3p)
  [ "$seen" = "1:1" ] && isolated=$((isolated + 1))
done
if [ "$tenants" -gt 0 ] && [ "$isolated" = "$tenants" ]; then
  pass "each of the $tenants organizations sees exactly itself"
else
  fail "only $isolated of $tenants organizations see exactly themselves"
fi

malformed=$(as_app "begin; select set_config('app.tenant_id', 'not-a-uuid', true);
                    select count(*) from public.tenants; commit;")
case "$malformed" in
  *"invalid input syntax for type uuid"*) pass "malformed tenant context fails closed" ;;
  *) fail "malformed tenant context did not fail" ;;
esac

case "$(as_app "select count(*) from public.identities")" in
  *"permission denied"*) pass "identities cannot be read directly by the runtime role" ;;
  *) fail "the runtime role can read identities directly" ;;
esac

# AUD-03 (decisão D4): a role de runtime lê só a trilha da organização da transação dela, nunca o
# identificador de correlação, e continua sem poder mudar um evento. Cada organização precisa ver
# exatamente os próprios eventos, comparados com a contagem do administrador.
trail_ok=0
for tenant in $(admin "select id from public.tenants order by id"); do
  expected=$(admin "select count(*) from public.audit_events where tenant_id = '$tenant'")
  seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                 select count(*) || ':' || count(*) filter (where tenant_id = '$tenant')
                   from public.audit_events;
                 commit;" | sed -n 3p)
  [ "$seen" = "$expected:$expected" ] && trail_ok=$((trail_ok + 1))
done
if [ "$tenants" -gt 0 ] && [ "$trail_ok" = "$tenants" ]; then
  pass "each organization reads exactly its own audit events"
else
  fail "only $trail_ok of $tenants organizations read exactly their own audit events"
fi
hidden_or_refused=0
for probe in "select correlation_id from public.audit_events" \
             "update public.audit_events set action = action" \
             "delete from public.audit_events"; do
  case "$(as_app "$probe")" in
    *"permission denied"*) hidden_or_refused=$((hidden_or_refused + 1)) ;;
  esac
done
if [ "$hidden_or_refused" = 3 ]; then
  pass "the runtime role cannot read the correlation id nor change or delete audit events"
else
  fail "the runtime role reached audit columns or changes it must not ($hidden_or_refused of 3 refused)"
fi

# A role de runtime pode renomear a própria organização (ORG-03: UPDATE só do nome e da versão).
# Identidade, slug, situação e hora da criação ficam fora do alcance dela, e a troca do nome
# continua presa à organização da transação. O que chega a gravar é desfeito.
refused=0
for column in id slug status created_at; do
  case "$(as_app "update public.tenants set $column = $column")" in
    *"permission denied"*) refused=$((refused + 1)) ;;
  esac
done
if [ "$refused" = 4 ]; then
  pass "the runtime role cannot change an organization's id, slug, status or creation time"
else
  fail "the runtime role can change $((4 - refused)) protected organization column(s)"
fi
without_context=$(as_app "begin; update public.tenants set name = name; rollback;" | sed -n 2p)
first=$(admin "select id from public.tenants order by id limit 1")
with_context=""
if [ -n "$first" ]; then
  with_context=$(as_app "begin; select set_config('app.tenant_id', '$first', true) is null;
                         update public.tenants set name = name; rollback;" | sed -n 3p)
fi
if [ "$without_context" = "UPDATE 0" ] && { [ -z "$first" ] || [ "$with_context" = "UPDATE 1" ]; }; then
  pass "a rename reaches only the organization of the transaction (none without context)"
else
  fail "rename confinement: without context '$without_context', with context '$with_context'"
fi

if [ "$(admin "select count(*) from public.identities")" -gt 0 ]; then
  expected=$(admin "select id from public.identities order by id limit 1")
  principal=$(admin "select quote_literal(issuer) || ', ' || quote_literal(subject)
                       from public.identities where id = '$expected'")
  found=$(as_app "select lookup.identity_of_principal($principal)")
  unknown=$(as_app "select coalesce(lookup.identity_of_principal('https://unknown.invalid', 'nobody')::text, 'none')")
  if [ "$found" = "$expected" ] && [ "$unknown" = none ]; then
    pass "identity lookup resolves a registered principal and nothing else"
  else
    fail "identity lookup does not behave as before the backup"
  fi
else
  fail "no identity to probe the lookup function with"
fi

# Memberships (ORG-06): cada organização vê exatamente as suas, e nada de outra.
memberships=$(admin "select count(*) from public.memberships")
visible_memberships=$(as_app "select count(*) from public.memberships")
if [ "$visible_memberships" = 0 ]; then
  pass "no tenant context: no membership visible"
else
  fail "no tenant context: expected 0 memberships, got $visible_memberships"
fi
isolated_memberships=0
for tenant in $(admin "select distinct tenant_id from public.memberships order by 1"); do
  expected=$(admin "select count(*) from public.memberships where tenant_id = '$tenant'")
  seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                 select count(*) || ':' || count(*) filter (where tenant_id <> '$tenant')
                   from public.memberships;
                 commit;" | sed -n 3p)
  [ "$seen" = "$expected:0" ] && isolated_memberships=$((isolated_memberships + expected))
done
if [ "$memberships" -gt 0 ] && [ "$isolated_memberships" = "$memberships" ]; then
  pass "each organization sees exactly its own memberships ($memberships in total)"
else
  fail "only $isolated_memberships of $memberships memberships are visible to exactly their organization"
fi

# A consulta de memberships: para a pessoa com mais memberships ativas, exatamente aquelas linhas,
# como a role de runtime, a única que pode executá-la; e nada para um principal desconhecido.
person=$(admin "select identity_id from public.memberships where status = 'ACTIVE'
                 group by identity_id order by count(*) desc, identity_id limit 1")
if [ -n "$person" ]; then
  principal=$(admin "select quote_literal(issuer) || ', ' || quote_literal(subject)
                       from public.identities where id = '$person'")
  expected=$(admin "select string_agg(m.tenant_id || '|' || m.role || '|' || t.status, ',' order by m.tenant_id)
                      from public.memberships m join public.tenants t on t.id = m.tenant_id
                     where m.identity_id = '$person' and m.status = 'ACTIVE'")
  found=$(as_app "select string_agg(tenant_id || '|' || role || '|' || tenant_status, ',' order by tenant_id)
                    from lookup.memberships_of_principal($principal)")
  unknown=$(as_app "select count(*) from lookup.memberships_of_principal('https://unknown.invalid', 'nobody')")
  if [ "$found" = "$expected" ] && [ "$unknown" = 0 ]; then
    pass "membership lookup returns exactly the active memberships of a principal and nothing else"
  else
    fail "membership lookup does not behave as before the backup"
  fi
fi

request=$(admin "select identity_id || ' ' || idempotency_key || ' ' || organization_id
                  from public.provisioning_requests order by organization_id limit 1")
if [ -n "$request" ]; then
  set -- $request
  answered=$(as_app "select organization_id from lookup.provisioning_result('$1', 'organization.create', '$2')")
  stranger=$(as_app "select count(*) from lookup.provisioning_result(gen_random_uuid(), 'organization.create', '$2')")
  if [ "$answered" = "$3" ] && [ "$stranger" = 0 ]; then
    pass "provisioning lookup answers its own identity and nothing for another"
  else
    fail "provisioning lookup does not behave as before the backup"
  fi
  case "$(as_app "select count(*) from public.provisioning_requests")" in
    *"permission denied"*) pass "idempotency records cannot be read directly by the runtime role" ;;
    *) fail "the runtime role can read the idempotency records" ;;
  esac
  # Serve qualquer organização que não seja a do contexto: quando o backup tem uma só, uma aleatória
  # fica no lugar, e a policy precisa recusar a linha do mesmo jeito.
  other=$(admin "select coalesce((select id::text from public.tenants where id <> '$3' order by id limit 1),
                                 gen_random_uuid()::text)")
  case "$(as_app "begin; select set_config('app.tenant_id', '$3', true);
                  insert into public.subscriptions (tenant_id, id, plan_code)
                  values ('$other', gen_random_uuid(), 'FREE'); rollback;")" in
    *"row-level security"*) pass "a plan period cannot be written for another organization" ;;
    *) fail "a plan period was accepted for another organization" ;;
  esac
fi
# Projetos (PRJ-01, ENT-02): cada organização vê exatamente os seus, e o contador de uso continua
# igual aos projetos ativos, que é a invariante que o lock da quota mantém.
projects=$(admin "select count(*) from public.projects")
if [ "$projects" -gt 0 ]; then
  isolated_projects=0
  for tenant in $(admin "select distinct tenant_id from public.projects order by 1"); do
    expected=$(admin "select count(*) from public.projects where tenant_id = '$tenant'")
    seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                   select count(*) || ':' || count(*) filter (where tenant_id <> '$tenant')
                     from public.projects;
                   commit;" | sed -n 3p)
    [ "$seen" = "$expected:0" ] && isolated_projects=$((isolated_projects + expected))
  done
  if [ "$isolated_projects" = "$projects" ]; then
    pass "each organization sees exactly its own projects ($projects in total)"
  else
    fail "only $isolated_projects of $projects projects are visible to exactly their organization"
  fi
  drift=$(admin "select count(*) from public.usage u
                  where u.active_projects <> (select count(*) from public.projects p
                                               where p.tenant_id = u.tenant_id and p.status = 'ACTIVE')")
  if [ "$drift" = 0 ]; then
    pass "every usage counter equals its organization's active projects"
  else
    fail "$drift usage counter(s) differ from the active projects of their organization"
  fi
  # PRJ-03, PRJ-04: a mudança de um projeto, como a role de runtime na organização dela, move a
  # versão em um (o trigger voltou com a restauração); quando ele foi arquivado nunca é a aplicação
  # que escreve. As duas são desfeitas.
  set -- $(admin "select tenant_id || ' ' || id || ' ' || version from public.projects
                   order by tenant_id, id limit 1")
  bumped=$(as_app "begin; select set_config('app.tenant_id', '$1', true) is null;
                   update public.projects set name = name where tenant_id = '$1' and id = '$2'
                   returning version;
                   rollback;" | sed -n 3p)
  archive_stamp=$(as_app "begin; select set_config('app.tenant_id', '$1', true) is null;
                          update public.projects set archived_at = now() where id = '$2';
                          rollback;")
  if [ "$bumped" = "$(($3 + 1))" ] && case "$archive_stamp" in *"permission denied"*) true ;; *) false ;; esac; then
    pass "a project change moves its version by one and its archiving time stays out of reach"
  else
    fail "the project revision trigger or the column privileges did not come back as before"
  fi
  # PRJ-05, GOV-05 Q6: uma membership revogada não guarda participação em projeto, então quem volta
  # por um convite novo não recebe de volta projeto antigo.
  stale=$(admin "select count(*) from public.project_members pm
                   join public.memberships m
                     on m.tenant_id = pm.tenant_id and m.identity_id = pm.identity_id
                  where m.status <> 'ACTIVE'")
  if [ "$stale" = "0" ]; then
    pass "no project assignment belongs to a revoked membership"
  else
    fail "$stale project assignment(s) belong to revoked memberships"
  fi
  # Tarefas (TSK-01 a TSK-04): cada organização vê exatamente as suas; a mudança de uma tarefa, como
  # a role de runtime na organização dela, move a versão em um, e nenhuma tarefa pode ser apagada
  # (as duas desfeitas); e nenhuma tarefa aberta de um projeto ativo está com um VIEWER (N6), que é
  # a invariante mantida pela troca de papel. Pulado quando não há tarefas.
  tasks=$(admin "select count(*) from public.tasks")
  if [ "$tasks" -gt 0 ]; then
    isolated_tasks=0
    for tenant in $(admin "select distinct tenant_id from public.tasks order by 1"); do
      expected=$(admin "select count(*) from public.tasks where tenant_id = '$tenant'")
      seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                     select count(*) || ':' || count(*) filter (where tenant_id <> '$tenant')
                       from public.tasks;
                     commit;" | sed -n 3p)
      [ "$seen" = "$expected:0" ] && isolated_tasks=$((isolated_tasks + expected))
    done
    if [ "$isolated_tasks" = "$tasks" ]; then
      pass "each organization sees exactly its own tasks ($tasks in total)"
    else
      fail "only $isolated_tasks of $tasks tasks are visible to exactly their organization"
    fi
    set -- $(admin "select tenant_id || ' ' || id || ' ' || version from public.tasks
                     order by tenant_id, id limit 1")
    bumped=$(as_app "begin; select set_config('app.tenant_id', '$1', true) is null;
                     update public.tasks set title = title where tenant_id = '$1' and id = '$2'
                     returning version;
                     rollback;" | sed -n 3p)
    removal=$(as_app "begin; select set_config('app.tenant_id', '$1', true);
                      delete from public.tasks where id = '$2';
                      rollback;")
    if [ "$bumped" = "$(($3 + 1))" ] && case "$removal" in *"permission denied"*) true ;; *) false ;; esac; then
      pass "a task change moves its version by one and no task can be deleted"
    else
      fail "the task revision trigger or the task privileges did not come back as before"
    fi
  fi
  viewer_held=$(admin "select count(*) from public.tasks t
                         join public.memberships m
                           on m.tenant_id = t.tenant_id and m.identity_id = t.assignee_identity_id
                         join public.projects p
                           on p.tenant_id = t.tenant_id and p.id = t.project_id
                        where m.role = 'VIEWER' and t.status in ('TODO', 'IN_PROGRESS', 'BLOCKED')
                          and p.status = 'ACTIVE'")
  if [ "$viewer_held" = "0" ]; then
    pass "no open task of an active project is held by a VIEWER"
  else
    fail "$viewer_held open task(s) of active projects are held by a VIEWER: regularize before use"
  fi
  # PRJ-04: um projeto restaurado como arquivado nunca volta a ACTIVE, nem pelo administrador: o
  # trigger do arquivamento voltou com a restauração. Pulado quando nada está arquivado.
  archived=$(admin "select id from public.projects where status = 'ARCHIVED' order by id limit 1")
  if [ -n "$archived" ]; then
    case "$(admin_expecting_error "begin; update public.projects set status = 'ACTIVE' where id = '$archived'; rollback;")" in
      *"cannot be reactivated"*) pass "an archived project stays archived; the database refuses to reactivate it" ;;
      *) fail "an archived project could be reactivated after the restore" ;;
    esac
  fi
fi
# Pagamentos (PAY-02). Uma restauração que perdesse um destes custaria dinheiro: um pagamento, ou o
# que aconteceu com o dinheiro dele, visto por outra organização; um histórico que não explica mais
# a situação; uma confirmação que pode ser desfeita; ou a evidência de um dinheiro recebido que pode
# ser apagada. Toda instrução que poderia gravar é desfeita. Pulado quando não há pagamentos.
payments=$(admin "select count(*) from public.payments")
if [ "$payments" -gt 0 ]; then
  isolated_payments=0
  for tenant in $(admin "select distinct tenant_id from public.payments order by 1"); do
    expected=$(admin "select count(*) from public.payments where tenant_id = '$tenant'")
    # O dinheiro que não serviu a um pagamento e o que um operador fez dele, que o histórico da
    # organização mostra (PAY-10), as cobranças que o provedor anunciou (PAY-05) e os pagamentos que
    # ele passou a negar são tão privados quanto o pagamento.
    expected_money=$(admin "select (select count(*) from public.payment_divergences
                                     where tenant_id = '$tenant')
                                   || ':' || (select count(*) from public.payment_treatments
                                               where tenant_id = '$tenant')
                                   || ':' || (select count(*) from public.payment_notifications
                                               where tenant_id = '$tenant')
                                   || ':' || (select count(*) from public.payment_contradictions
                                               where tenant_id = '$tenant')")
    seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                   select (select count(*) || ':' || count(*) filter (where tenant_id <> '$tenant')
                             from public.payments)
                          || ':' || (select count(tenant_id) from public.payment_divergences)
                          || ':' || (select count(tenant_id) from public.payment_treatments)
                          || ':' || (select count(*) from public.payment_notifications)
                          || ':' || (select count(tenant_id) from public.payment_contradictions);
                   commit;" | sed -n 3p)
    [ "$seen" = "$expected:0:$expected_money" ] && isolated_payments=$((isolated_payments + expected))
  done
  if [ "$isolated_payments" = "$payments" ]; then
    pass "each organization sees exactly its own payments and what happened to their money ($payments payments in total)"
  else
    fail "only $isolated_payments of $payments payments are visible, with their money, to exactly their organization"
  fi
  unexplained=$(admin "select count(*) from public.payments p
                        where p.status is distinct from (
                          select c.to_status from public.payment_status_changes c
                           where c.tenant_id = p.tenant_id and c.payment_id = p.id
                           order by c.version desc limit 1)")
  if [ "$unexplained" = "0" ]; then
    pass "the history of every payment ends in its current status"
  else
    fail "$unexplained payment(s) are in a status that their history does not explain"
  fi
  # O pagamento e o período são gravados numa transação só (PAY-04), então um sem o outro é dano. A
  # única exceção é um segundo pagamento enquanto um período valia: ele não compra nada, e a
  # divergência gravada junto diz isso.
  undelivered=$(admin "select count(*) from public.payments p
                        where p.status = 'CONFIRMED'
                          and not exists (select 1 from public.subscriptions s
                                           where s.tenant_id = p.tenant_id and s.payment_id = p.id)
                          and not exists (select 1 from public.payment_divergences d
                                           where d.tenant_id = p.tenant_id and d.payment_id = p.id
                                             and d.reason = 'DUPLICATE_PAYMENT')")
  if [ "$undelivered" = 0 ]; then
    pass "every confirmed payment has its PRO period, or the divergence that says why not"
  else
    fail "$undelivered period(s) paid for and not delivered"
  fi
  # Um pagamento sem a próxima pergunta é um pagamento sobre o qual ninguém mais pergunta ao
  # provedor: o cliente pagou, ou não consegue comprar, e nada na aplicação perceberia (PAY-06). O
  # mesmo vale para uma cobrança que o provedor anunciou e sobre a qual ainda não se perguntou, seja
  # qual for a situação do pagamento (PAY-05): nada mais olharia para ela.
  forgotten=$(admin "select count(*) from public.payments p
                       left join public.payment_checks c
                         on (c.tenant_id, c.payment_id) = (p.tenant_id, p.id)
                      where c.payment_id is null
                         or (c.next_check_at is null
                             and (p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
                                  or exists (select 1 from public.payment_notifications n
                                              where (n.tenant_id, n.payment_id) = (p.tenant_id, p.id)
                                                and n.answered_at is null)))")
  if [ "$forgotten" = 0 ]; then
    pass "every payment without an outcome, or with an announced charge, is still to be asked about at the provider"
  else
    fail "$forgotten payment(s) left out of the reconciliation"
  fi
  # Os estados por que um pagamento passou, a cobrança no provedor, o operador por trás de um
  # tratamento e o que o provedor passou a responder não são contados à organização, então a role de
  # runtime não tem como lê-los.
  refused=0
  for probe in "count(*) from public.payment_status_changes" \
    "provider_reference from public.payment_divergences" \
    "provider_reference from public.payment_treatments" \
    "operator_id from public.payment_treatments" \
    "reference from public.payment_treatments" \
    "answer from public.payment_contradictions"; do
    case "$(as_app "select $probe")" in
      *"permission denied"*) refused=$((refused + 1)) ;;
    esac
  done
  if [ "$refused" = 6 ]; then
    pass "the runtime role reads neither the states a payment went through nor who treated its money"
  else
    fail "the runtime role reads financial data of the platform's operation after the restore"
  fi
  confirmed=$(admin "select id from public.payments where status = 'CONFIRMED' order by id limit 1")
  if [ -n "$confirmed" ]; then
    case "$(admin_expecting_error "begin; update public.payments set status = 'PROCESSING', confirmed_at = null where id = '$confirmed'; rollback;")" in
      *"outcome of a payment is final"*) pass "a confirmed payment stays confirmed; the database refuses to undo it" ;;
      *) fail "a confirmed payment could be undone after the restore" ;;
    esac
  fi
  kept=0
  for table in payments payment_status_changes payment_divergences payment_treatments \
    payment_contradictions; do
    # Um trigger de linha precisa de uma linha para disparar: uma tabela vazia não tem o que
    # proteger.
    if [ "$(admin "select count(*) from public.$table")" = 0 ]; then kept=$((kept + 1)); continue; fi
    case "$(admin_expecting_error "begin; delete from public.$table; rollback;")" in
      *"keeps financial records"*) kept=$((kept + 1)) ;;
    esac
  done
  if [ "$kept" = 5 ]; then
    pass "no payment, history, divergence, contradiction or treatment can be deleted, even by the administrator"
  else
    fail "financial records can be deleted after the restore"
  fi
  # PAY-06: o que um operador fez sobre um pagamento voltou com o evento de auditoria do mesmo
  # pedido, e o procedimento continua funcionando para um operador identificado pela role da sessão
  # (um temporário, numa transação desfeita, como na suspensão abaixo). A devolução é o ato que
  # precisa de todos os privilégios do dono da função: o contador, o pagamento, o período e a
  # trilha.
  unexplained=$(admin "select count(*) from public.payment_treatments t
                        where not exists (select 1 from public.audit_events e
                                           where e.tenant_id = t.tenant_id
                                             and e.resource_type = 'payment'
                                             and e.resource_id = t.payment_id::text
                                             and e.actor_kind = 'PLATFORM_OPERATOR'
                                             and e.actor_identity_id = t.operator_id
                                             and e.correlation_id = t.reference)")
  if [ "$unexplained" = 0 ]; then
    pass "every treatment of a payment came back with its audit event ($(admin "select count(*) from public.payment_treatments") in total)"
  else
    fail "$unexplained treatment(s) of payments without their audit event"
  fi
  reversible=$(admin "select s.tenant_id || ' ' || s.payment_id from public.subscriptions s
                       where s.status = 'ACTIVE' and s.payment_id is not null and s.ends_at > now()
                         and not exists (select 1 from public.payment_treatments t
                                          where t.tenant_id = s.tenant_id
                                            and t.payment_id = s.payment_id
                                            and t.kind = 'CHARGEBACK')
                       order by 1 limit 1")
  if [ -n "$reversible" ]; then
    reversal="public.record_payment_reversal('${reversible% *}', '${reversible#* }', 'CHARGEBACK', 'RESTORE-CHECK-0002')"
    reversed=$(admin "begin;
                      create role restore_check_payments nologin in role nexus_payment_operator;
                      insert into public.platform_operators (id, handle, db_login)
                      values (gen_random_uuid(), 'restore-check-payments', 'restore_check_payments');
                      set session authorization restore_check_payments;
                      select 'suspended:' || period_suspended from $reversal;
                      reset session authorization;
                      rollback;" | grep -cx suspended:true || true)
    runtime_call=$(as_app "select payment_id from $reversal" 2>&1 || true)
    if [ "$reversed" = 1 ] \
        && [ "$(admin "select status from public.subscriptions where payment_id = '${reversible#* }'")" = ACTIVE ] \
        && [ "$(admin "select count(*) from pg_roles where rolname = 'restore_check_payments'")" = 0 ] \
        && case "$runtime_call" in *"permission denied"*) true ;; *) false ;; esac; then
      pass "the treatment of payments works on the restored database for an operator and the runtime role cannot run it"
    else
      fail "the treatment of payments or its privileges did not come back as before"
    fi
  fi
fi
# O sentido contrário é perguntado mesmo quando não há pagamento nenhum, porque é essa a cara de uma
# restauração sem os pagamentos: um período do PRO cujo pagamento falta ou nunca foi confirmado.
unpaid=$(admin "select count(*) from public.subscriptions s
                  left join public.payments p on (p.tenant_id, p.id) = (s.tenant_id, s.payment_id)
                 where s.plan_code <> 'FREE' and p.status is distinct from 'CONFIRMED'")
if [ "$unpaid" = 0 ]; then
  pass "every PRO period belongs to a confirmed payment"
else
  fail "$unpaid PRO period(s) that nobody paid for"
fi
# PAY-06: o fim de um período e o evento de auditoria dele são gravados numa transação só. A marca
# sem o evento é um fim que a organização nunca vai ler, porque ninguém o escreve de novo; o evento
# sem a marca seria escrito uma segunda vez.
mismatched=$(admin "select count(*) from public.subscriptions s
                     where (s.expiration_recorded_at is not null) is distinct from
                           exists (select 1 from public.audit_events e
                                    where e.tenant_id = s.tenant_id
                                      and e.action = 'subscription.expired'
                                      and e.resource_id = s.id::text)")
if [ "$mismatched" = 0 ]; then
  pass "every recorded end of a PRO period came back with its audit event ($(admin "select count(*) from public.subscriptions where expiration_recorded_at is not null") in total)"
else
  fail "$mismatched period(s) whose recorded end and audit event do not match"
fi

case "$(admin_expecting_error "begin; delete from public.audit_events; rollback;")" in
  *append-only*) pass "the audit trail still refuses changes, even from the administrator" ;;
  *) fail "the audit trail accepted a change after the restore" ;;
esac

# ORG-04, GOV-35: toda organização suspensa voltou com o motivo, o histórico e o evento de
# auditoria; o procedimento continua funcionando no banco restaurado para um operador identificado
# pela role da sessão (um temporário, criado numa transação desfeita: roles são do cluster, então os
# logins dos operadores não estão no dump, e nada do que é criado aqui sobrevive à conferência); e a
# role de runtime continua sem poder executá-lo. Pulado quando nenhuma organização está suspensa.
# Uma suspensão registrada antes de o procedimento existir (motivo UNRECORDED) não tem histórico por
# definição, então só precisa ter mantido o motivo.
suspended_org=$(admin "select id from public.tenants where status = 'SUSPENDED' order by id limit 1")
if [ -n "$suspended_org" ]; then
  incomplete=$(admin "select count(*) from public.tenants t
                       where t.status = 'SUSPENDED'
                         and (t.suspension_reason is null
                              or (t.suspension_reason <> 'UNRECORDED' and (not exists (select 1 from public.organization_status_changes c
                                              where c.tenant_id = t.id and c.to_status = 'SUSPENDED')
                              or not exists (select 1 from public.audit_events e
                                              where e.tenant_id = t.id and e.action = 'organization.suspended'))))")
  if [ "$incomplete" = "0" ]; then
    pass "every suspended organization came back with its reason, history and audit event"
  else
    fail "$incomplete suspended organization(s) lost their reason, history or audit event"
  fi
  reactivated=$(admin "begin;
                       create role restore_check_operator nologin in role nexus_platform_operator;
                       insert into public.platform_operators (id, handle, db_login)
                       values (gen_random_uuid(), 'restore-check', 'restore_check_operator');
                       set session authorization restore_check_operator;
                       select status from public.change_organization_status(
                         '$suspended_org', 'ACTIVE', 'ISSUE_RESOLVED', 'RESTORE-CHECK-0001');
                       reset session authorization;
                       rollback;" | grep -cx ACTIVE || true)
  runtime_call=$(as_app "select status from public.change_organization_status(
                           '$suspended_org', 'ACTIVE', 'ISSUE_RESOLVED', 'RESTORE-CHECK-0001');" 2>&1 || true)
  if [ "$reactivated" = "1" ] \
      && [ "$(admin "select status from public.tenants where id = '$suspended_org'")" = "SUSPENDED" ] \
      && [ "$(admin "select count(*) from pg_roles where rolname = 'restore_check_operator'")" = "0" ] \
      && case "$runtime_call" in *"permission denied"*) true ;; *) false ;; esac; then
    pass "the suspension procedure works on the restored database for an operator and the runtime role cannot run it"
  else
    fail "the suspension procedure or its privileges did not come back as before"
  fi
fi

# 4. Constraints
case "$(admin_expecting_error "begin; insert into public.tenants (id, slug, name)
                values (gen_random_uuid(), 'Not A Slug', 'Probe'); rollback;")" in
  *tenants_slug_valid*) pass "constraints still reject invalid data" ;;
  *) fail "an invalid slug was not rejected by tenants_slug_valid" ;;
esac

if [ "$failures" -gt 0 ]; then
  die "$failures check(s) failed: do not use this database"
fi
log "Restored database verified: safe to start the application against it."
