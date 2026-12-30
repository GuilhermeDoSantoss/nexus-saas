#!/usr/bin/env bash
#
# Proves that a restored database is the backup it came from, with its security model intact
# (VAL-03). Run after restore-postgres.sh and before any application connects to the target.
#
# Usage:
#   PGPASSWORD=<administrator> NEXUS_DB_APP_PASSWORD=<runtime role> \
#     scripts/operations/verify-restored-database.sh \
#     --backup /secure/backups/nexus-20261221T090000Z.dump \
#     --host 127.0.0.1 --port 5433 --database nexus --user postgres
#
# Checks, each one a reason to refuse the restored database:
#   1. Catalog fingerprint identical to the one taken with the backup: owners, grants (column
#      grants included), ENABLE and FORCE Row-Level Security, every policy, the lookup functions
#      (SECURITY DEFINER, pinned search_path, owner nexus_lookup, EXECUTE grants), constraints,
#      indexes, role attributes and memberships.
#   2. Data fingerprint identical: every table, row count and content checksum, the Liquibase
#      history included (so the application will not re-run any migration).
#   3. Isolation, as the runtime role itself (nexus_app), not as the administrator:
#      without a tenant nothing is visible; with each organization's context exactly that
#      organization is visible; a malformed context fails; identities cannot be read directly;
#      the identity lookup answers a registered principal and nothing for an unknown one;
#      each organization sees exactly its own memberships, and the membership lookup returns
#      exactly the active memberships of a principal (ORG-06); the idempotency records cannot be
#      read directly and the provisioning lookup answers only their own identity (ORG-02); a
#      plan period cannot be written for another organization (ENT-01); each organization sees
#      exactly its own projects and every usage counter equals its active projects (PRJ-01,
#      ENT-02); a project change moves its version by one and its archiving time cannot be written
#      (PRJ-03, PRJ-04); an archived project cannot be reactivated, even by the administrator
#      (PRJ-04); no project assignment belongs to a revoked membership (PRJ-05); each
#      organization sees exactly its own payments with what happened to their money (PAY-10), the
#      states that every payment went through end in its status, the runtime role reads neither
#      them nor what only the platform's operation needs, and no outcome is undone nor financial
#      record removed, even by the administrator (PAY-02); every confirmed payment has the PRO
#      period it bought, or the divergence that says why not, and every PRO period has a confirmed
#      payment (PAY-04); no payment without an outcome was left out of the reconciliation (PAY-06);
#      the audit trail still refuses changes, even from the administrator (AUD-01).
#   4. Constraints still reject invalid data (checked inside a transaction that is rolled back).
# Output names tables and counts only: no row, identifier or secret is printed.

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
# Runs as the runtime role, with its own password. Always succeeds and returns what PostgreSQL
# answered, the error message included: several probes below EXPECT a refusal.
as_app() {
  (
    export PGPASSWORD="$NEXUS_DB_APP_PASSWORD"
    pg_tool "" psql -X -v ON_ERROR_STOP=1 -At -h "$host" -p "$port" -d "$database" -U nexus_app \
      -c "$1" 2>&1
  ) || true
}
# The administrator's answer to a statement that is EXPECTED to fail, error message included.
admin_expecting_error() { psql_query "$host" "$port" "$database" "$user" "$1" 2>&1 || true; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# 1. Catalog
psql_file "$host" "$port" "$database" "$user" catalog-fingerprint.sql >"$work/catalog"
if diff -u "$backup_dir/$base.catalog" "$work/catalog" >"$work/catalog.diff"; then
  pass "catalog identical to the backup ($(wc -l <"$work/catalog" | tr -d ' ') facts)"
else
  fail "catalog differs from the backup:"
  grep -E '^[-+][a-z]' "$work/catalog.diff" >&2 || true
fi

# 2. Data, Liquibase history included
psql_file "$host" "$port" "$database" "$user" data-fingerprint.sql >"$work/data"
if diff -q "$backup_dir/$base.data" "$work/data" >/dev/null; then
  pass "data identical to the backup ($(wc -l <"$work/data" | tr -d ' ') tables, $(admin "select count(*) from public.databasechangelog") changesets recorded)"
else
  fail "data differs from the backup in: $(diff "$backup_dir/$base.data" "$work/data" \
    | sed -n 's/^[<>] table|\([^|]*\)|.*/\1/p' | sort -u | tr '\n' ' ')"
fi

# 3. Isolation as the runtime role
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

# AUD-03 (decision D4): the runtime role reads the audit trail of the organization of its
# transaction only, never the correlation id, and still cannot change an event. Each organization
# must see exactly its own events, compared with the administrator's count.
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

# The runtime role may rename its own organization (ORG-03: UPDATE of name and version only).
# Identity, slug, status and creation time stay out of its reach, and the rename is still confined
# to the organization of the transaction. The probes that do write are rolled back.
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

# Memberships (ORG-06): each organization sees exactly its own, with nothing of another.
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

# The membership lookup: for the person with the most active memberships, exactly those rows,
# as the runtime role, the only role allowed to execute it; nothing for an unknown principal.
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
  # Any organization identifier other than the one bound works: when the backup holds a single
  # organization, a random one stands in, and the policy must still refuse the row.
  other=$(admin "select coalesce((select id::text from public.tenants where id <> '$3' order by id limit 1),
                                 gen_random_uuid()::text)")
  case "$(as_app "begin; select set_config('app.tenant_id', '$3', true);
                  insert into public.subscriptions (tenant_id, id, plan_code)
                  values ('$other', gen_random_uuid(), 'FREE'); rollback;")" in
    *"row-level security"*) pass "a plan period cannot be written for another organization" ;;
    *) fail "a plan period was accepted for another organization" ;;
  esac
fi
# Projects (PRJ-01, ENT-02): each organization sees exactly its own projects, and its usage counter
# still equals its active projects, the invariant the quota lock keeps.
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
  # PRJ-03, PRJ-04: a change of a project, as the runtime role in its organization, moves the version
  # by one (the trigger came back with the restore); when it was archived is never the application's
  # to write. Both rolled back.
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
  # PRJ-05, GOV-05 Q6: a revoked membership keeps no project assignment, so a member who returns
  # through a new invitation gets no old project back.
  stale=$(admin "select count(*) from public.project_members pm
                   join public.memberships m
                     on m.tenant_id = pm.tenant_id and m.identity_id = pm.identity_id
                  where m.status <> 'ACTIVE'")
  if [ "$stale" = "0" ]; then
    pass "no project assignment belongs to a revoked membership"
  else
    fail "$stale project assignment(s) belong to revoked memberships"
  fi
  # Tasks (TSK-01 to TSK-04): each organization sees exactly its own tasks; a change of a task, as
  # the runtime role in its organization, moves its version by one and no task can be deleted (both
  # rolled back); and no open task of an active project is held by a VIEWER (N6), the invariant the
  # role change keeps. Skipped when there are no tasks.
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
  # PRJ-04: an archived project restored as archived never goes back to ACTIVE, not even from the
  # administrator: the archive trigger came back with the restore. Skipped when nothing is archived.
  archived=$(admin "select id from public.projects where status = 'ARCHIVED' order by id limit 1")
  if [ -n "$archived" ]; then
    case "$(admin_expecting_error "begin; update public.projects set status = 'ACTIVE' where id = '$archived'; rollback;")" in
      *"cannot be reactivated"*) pass "an archived project stays archived; the database refuses to reactivate it" ;;
      *) fail "an archived project could be reactivated after the restore" ;;
    esac
  fi
fi
# Payments (PAY-02). A restore that lost one of these would cost money: a payment, or what happened
# to its money, seen by another organization, a history that no longer explains the status, a
# confirmation that can be undone, or the evidence of money received that can be deleted. Every
# statement that could write is rolled back. Skipped when there are no payments.
payments=$(admin "select count(*) from public.payments")
if [ "$payments" -gt 0 ]; then
  isolated_payments=0
  for tenant in $(admin "select distinct tenant_id from public.payments order by 1"); do
    expected=$(admin "select count(*) from public.payments where tenant_id = '$tenant'")
    # The money that did not fit a payment and what an operator did about it, which the history of
    # the organization shows (PAY-10), and the charges that the provider announced (PAY-05), are as
    # private as the payment.
    expected_money=$(admin "select (select count(*) from public.payment_divergences
                                     where tenant_id = '$tenant')
                                   || ':' || (select count(*) from public.payment_treatments
                                               where tenant_id = '$tenant')
                                   || ':' || (select count(*) from public.payment_notifications
                                               where tenant_id = '$tenant')")
    seen=$(as_app "begin; select set_config('app.tenant_id', '$tenant', true) is null;
                   select (select count(*) || ':' || count(*) filter (where tenant_id <> '$tenant')
                             from public.payments)
                          || ':' || (select count(tenant_id) from public.payment_divergences)
                          || ':' || (select count(tenant_id) from public.payment_treatments)
                          || ':' || (select count(*) from public.payment_notifications);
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
  # Payment and period are written in one transaction (PAY-04), so one without the other is damage.
  # The one exception is a second payment while a period was in force: it buys nothing, and the
  # divergence recorded with it says so.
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
  # A payment without its next check is one that the provider is never asked about again: the
  # customer paid, or cannot buy, and nothing in the application would notice (PAY-06). The same for
  # a charge that the provider announced and has not been asked about, whatever the payment is
  # (PAY-05): nothing else would ever look at it.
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
  # The states a payment went through, the charge at the provider and the operator behind a
  # treatment are not told to the organization, so the runtime role has no way to read them.
  refused=0
  for probe in "count(*) from public.payment_status_changes" \
    "provider_reference from public.payment_divergences" \
    "provider_reference from public.payment_treatments" \
    "operator_id from public.payment_treatments" \
    "reference from public.payment_treatments"; do
    case "$(as_app "select $probe")" in
      *"permission denied"*) refused=$((refused + 1)) ;;
    esac
  done
  if [ "$refused" = 5 ]; then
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
  for table in payments payment_status_changes payment_divergences payment_treatments; do
    # Row triggers need a row to fire for: an empty table has nothing to protect.
    if [ "$(admin "select count(*) from public.$table")" = 0 ]; then kept=$((kept + 1)); continue; fi
    case "$(admin_expecting_error "begin; delete from public.$table; rollback;")" in
      *"keeps financial records"*) kept=$((kept + 1)) ;;
    esac
  done
  if [ "$kept" = 4 ]; then
    pass "no payment, history, divergence or treatment can be deleted, even by the administrator"
  else
    fail "financial records can be deleted after the restore"
  fi
  # PAY-06: what an operator did about a payment came back with the audit event of the same request,
  # and the procedure still works for an operator identified by the session's role (a temporary one,
  # in a transaction that is rolled back, as for the suspension below). A reversal is the act that
  # needs every privilege of its owner: the counter, the payment, the period and the trail.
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
# The other direction is asked even when there is no payment at all, because that is how a restore
# without the payments would look: a PRO period whose payment is missing or was never confirmed.
unpaid=$(admin "select count(*) from public.subscriptions s
                  left join public.payments p on (p.tenant_id, p.id) = (s.tenant_id, s.payment_id)
                 where s.plan_code <> 'FREE' and p.status is distinct from 'CONFIRMED'")
if [ "$unpaid" = 0 ]; then
  pass "every PRO period belongs to a confirmed payment"
else
  fail "$unpaid PRO period(s) that nobody paid for"
fi
# PAY-06: the end of a period and its audit event are written in one transaction. A mark without the
# event is an end that the organization will never read about, because nobody writes it again; an
# event without the mark would be written a second time.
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

# ORG-04, GOV-35: every suspended organization came back with its reason, its history and its audit
# event; the procedure still works on the restored database for an operator identified by the
# session's role (a temporary operator created inside a transaction that is rolled back: roles are
# cluster objects, so the operators' own logins are not in the dump, and nothing created here
# survives the check); and the runtime role still cannot run it. Skipped when no organization is
# suspended. A suspension recorded before the procedure existed (reason UNRECORDED) has no history by
# definition, so it is only required to keep its reason.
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
