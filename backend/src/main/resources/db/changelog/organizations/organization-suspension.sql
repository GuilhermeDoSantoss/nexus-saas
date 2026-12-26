--liquibase formatted sql

--changeset nexus:organizations-platform-operators
--comment: Registry of the platform operators allowed to suspend and reactivate organizations (ORG-04, GOV-21). Written by the database administrator through the runbook; the runtime role has no privilege on it.

-- Who may change the lifecycle of an organization (GOV-21): a platform operator, never a member of
-- the organization and never the application. Each operator has a stable identifier, recorded as
-- the actor of every suspension and reactivation (audit and history), and a handle a person can
-- recognise in the runbook output. A disabled operator stays as history and can no longer act.
-- No personal data beyond the handle: the identity of the person behind it lives in the
-- organization's own staff records, not in the product database.
create table public.platform_operators (
  id         uuid        not null,
  -- Lowercase handle, 3 to 63 characters, letters, digits, dots and hyphens (for example
  -- "ana.operacoes"); unique, so the runbook output names one operator.
  handle     text        not null,
  status     text        not null default 'ACTIVE',
  created_at timestamptz not null default now(),
  constraint platform_operators_pkey primary key (id),
  constraint platform_operators_handle_key unique (handle),
  constraint platform_operators_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  constraint platform_operators_handle_valid
    check (char_length(handle) between 3 and 63 and handle ~ '^[a-z][a-z0-9.-]*[a-z0-9]$'),
  constraint platform_operators_status_valid check (status in ('ACTIVE', 'DISABLED'))
);

-- A global table (ADR-014): RLS forced and no policy and no privilege for the runtime role, so the
-- application can neither read nor write it. Only the database administrator, through the
-- runbook, registers or disables an operator.
alter table public.platform_operators enable row level security;
alter table public.platform_operators force row level security;

--changeset nexus:organizations-tenants-suspension-columns
--comment: When and why an organization is suspended (ORG-04). Set and cleared only by the suspension procedure.

-- The current suspension of the organization, if any. The full history (every suspension and
-- reactivation, with its operator and reason) is in organization_status_changes; these two columns
-- only describe the present state, so a reader of tenants never needs the history to know why an
-- organization is suspended right now.
alter table public.tenants add column suspended_at timestamptz;
alter table public.tenants add column suspension_reason text;

-- Upgrade of an existing database: an organization suspended before this changeset (only possible
-- by administrator SQL, there was no procedure) gets the moment of the upgrade and the reserved
-- reason UNRECORDED, so the consistency rule below can be added. The procedure never writes
-- UNRECORDED; it only describes a suspension whose reason was not recorded. FORCE ROW LEVEL
-- SECURITY applies to the owner too, so it is lifted for this one statement and restored in the
-- same changeset, which runs in one transaction: no session ever sees the table without it.
alter table public.tenants no force row level security;
update public.tenants
   set suspended_at = now(), suspension_reason = 'UNRECORDED'
 where status = 'SUSPENDED';
alter table public.tenants force row level security;

-- The closed set of reasons a suspension may give (GOV-21). A suspended organization has both the
-- moment and the reason; an active one has neither: each column is tied to the status on its own,
-- so no leftover reason or date can stay on an active organization.
alter table public.tenants add constraint tenants_suspension_reason_valid
  check (suspension_reason is null
    or suspension_reason in ('TERMS_VIOLATION', 'SECURITY_INCIDENT', 'LEGAL_REQUEST', 'CUSTOMER_REQUEST',
                             'UNRECORDED'));
alter table public.tenants add constraint tenants_suspension_consistent
  check ((status = 'SUSPENDED') = (suspended_at is not null)
     and (status = 'SUSPENDED') = (suspension_reason is not null));

--changeset nexus:organizations-status-changes
--comment: Append-only history of the suspensions and reactivations of each organization, with operator and reason (ORG-04, GOV-21).

-- One row per lifecycle change, written in the same transaction as the change itself, its audit
-- event and the new state of the organization. Nothing updates or deletes a row: the runtime role
-- has no privilege on the table, the procedure only inserts, and the triggers below refuse an
-- update, a delete or a truncate from anyone else, as the audit trail does.
create table public.organization_status_changes (
  tenant_id   uuid        not null,
  id          uuid        not null,
  from_status text        not null,
  to_status   text        not null,
  reason      text        not null,
  operator_id uuid        not null,
  -- Change reference given by the operator (ticket, incident or request number), the same value
  -- recorded as the correlation id of the audit event, so the trail and the history meet.
  reference   text        not null,
  changed_at  timestamptz not null,
  constraint organization_status_changes_pkey primary key (tenant_id, id),
  constraint organization_status_changes_tenant_fkey
    foreign key (tenant_id) references public.tenants (id),
  constraint organization_status_changes_operator_fkey
    foreign key (operator_id) references public.platform_operators (id),
  constraint organization_status_changes_transition_valid
    check ((from_status, to_status) in (('ACTIVE', 'SUSPENDED'), ('SUSPENDED', 'ACTIVE'))),
  -- Each direction has its own closed set of reasons (GOV-21).
  constraint organization_status_changes_reason_valid
    check ((to_status = 'SUSPENDED'
              and reason in ('TERMS_VIOLATION', 'SECURITY_INCIDENT', 'LEGAL_REQUEST', 'CUSTOMER_REQUEST'))
        or (to_status = 'ACTIVE'
              and reason in ('ISSUE_RESOLVED', 'CUSTOMER_REQUEST', 'SUSPENDED_IN_ERROR'))),
  constraint organization_status_changes_reference_valid
    check (reference ~ '^[A-Za-z0-9][A-Za-z0-9._-]{7,63}$')
);

create index organization_status_changes_tenant_changed_idx
  on public.organization_status_changes (tenant_id, changed_at, id);

--changeset nexus:organizations-status-changes-append-only splitStatements:false
--comment: The lifecycle history cannot be rewritten: update, delete and truncate are refused (ORG-04).

create function public.organization_status_changes_reject_change()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  raise exception 'the organization status history is append-only: % refused', tg_op
    using errcode = 'insufficient_privilege';
end
$$;

revoke all on function public.organization_status_changes_reject_change() from public;

create trigger organization_status_changes_reject_update_delete
  before update or delete on public.organization_status_changes
  for each row execute function public.organization_status_changes_reject_change();

create trigger organization_status_changes_reject_truncate
  before truncate on public.organization_status_changes
  for each statement execute function public.organization_status_changes_reject_change();

--changeset nexus:organizations-audit-actor-kind
--comment: The audit trail tells a platform operator's action from a person's (ORG-04).

-- Until now every author was an identity of the platform. A suspension or a reactivation is done
-- by a platform operator, whose identifier belongs to another namespace (platform_operators), so the
-- trail records which kind of author it is. The runtime role cannot write the column (it is not in
-- its INSERT grant): everything the application records is an IDENTITY, and only the lifecycle
-- procedure, run by the administrator, records a PLATFORM_OPERATOR.
alter table public.audit_events add column actor_kind text not null default 'IDENTITY';
alter table public.audit_events add constraint audit_events_actor_kind_valid
  check (actor_kind in ('IDENTITY', 'PLATFORM_OPERATOR'));
grant select (actor_kind) on public.audit_events to nexus_app;

alter table public.organization_status_changes enable row level security;
alter table public.organization_status_changes force row level security;

-- The canonical policy every tenant-scoped table carries (ISO-02). The runtime role receives no
-- privilege on the table, so the policy grants nothing today; it bounds any future read.
create policy organization_status_changes_tenant_isolation on public.organization_status_changes
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

--changeset nexus:organizations-change-organization-status splitStatements:false
--comment: Suspends or reactivates one organization atomically: state, history and audit in one transaction, or nothing (ORG-04, GOV-21).

-- The only way an organization changes state. Called by the runbook
-- (docs/operations/runbooks/organization-suspension.md) as the database administrator.
--
-- In one transaction, in this order:
--   1. the operator must exist and be ACTIVE;
--   2. the organization row is locked FOR NO KEY UPDATE (tenants is the last lock of the global
--      order of ADR-006, and this procedure takes no other, so it cannot deadlock with business
--      work). The identifier never changes, so the weaker mode is enough: it serializes with the
--      settings change and with another lifecycle change, but not with the inserts of business
--      work that only reference the organization (their foreign keys take FOR KEY SHARE);
--   3. the transition must change the state (suspending a suspended organization is refused, as
--      the domain does, Organization.suspend) and the reason must belong to the direction;
--   4. the organization's state, current suspension and version change; one history row and one
--      audit event are written with the same instant and the operator as actor.
-- Any failure, including the audit insert, rolls everything back: there is no state change without
-- its history and its audit event. Errors carry their own SQLSTATE so the runbook and the tests can
-- tell them apart; none of them changes anything.
--
-- Nothing else is touched: no membership, invitation, project, task, subscription or usage row.
-- Members keep exactly the access they had (a revoked membership stays revoked after a
-- reactivation), and the PRO period keeps running by the calendar (GOV-21).
--
-- Where it lives: the public schema, with EXECUTE for nobody (the schema baseline already denies
-- EXECUTE on new functions to PUBLIC; the revoke below states it). A schema of its own would need
-- CREATE on the database, which the migration role deliberately lacks (schemas are provisioned
-- with the roles, outside Liquibase).
--
-- SECURITY INVOKER on purpose: the function runs with the privileges of its caller. The
-- administrator may run it; the runtime role, which has no privilege on the history and operator
-- tables and no UPDATE on tenants, could not change anything even if EXECUTE were ever granted by
-- mistake.
create function public.change_organization_status(
    p_operator uuid,
    p_tenant uuid,
    p_target text,
    p_reason text,
    p_reference text)
  returns table (organization_id uuid, status text, version bigint, changed_at timestamptz)
  language plpgsql
  security invoker
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_current text;
  v_version bigint;
  v_at      timestamptz;
begin
  if p_operator is null or p_tenant is null or p_target is null or p_reason is null
      or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;

  if not exists (select 1 from public.platform_operators o
                  where o.id = p_operator and o.status = 'ACTIVE') then
    raise exception 'the operator is not an active platform operator' using errcode = 'NXO01';
  end if;

  select t.status into v_current from public.tenants t where t.id = p_tenant for no key update;
  if not found then
    raise exception 'the organization does not exist' using errcode = 'NXO02';
  end if;

  if p_target not in ('ACTIVE', 'SUSPENDED') then
    raise exception 'the target status is neither ACTIVE nor SUSPENDED' using errcode = 'NXO04';
  end if;

  if v_current = p_target then
    raise exception 'the organization is already %', v_current using errcode = 'NXO03';
  end if;

  if (p_target = 'SUSPENDED'
        and p_reason not in ('TERMS_VIOLATION', 'SECURITY_INCIDENT', 'LEGAL_REQUEST', 'CUSTOMER_REQUEST'))
      or (p_target = 'ACTIVE'
        and p_reason not in ('ISSUE_RESOLVED', 'CUSTOMER_REQUEST', 'SUSPENDED_IN_ERROR')) then
    raise exception 'the reason is not one of the reasons of this change' using errcode = 'NXO04';
  end if;

  -- One instant for the state, the history and the audit event: the moment of the change, read
  -- after the lock, not the start of the transaction (the same rule as the revision stamps).
  v_at := clock_timestamp();

  update public.tenants t
     set status = p_target,
         suspended_at = case when p_target = 'SUSPENDED' then v_at end,
         suspension_reason = case when p_target = 'SUSPENDED' then p_reason end,
         version = t.version + 1
   where t.id = p_tenant
  returning t.version into v_version;

  insert into public.organization_status_changes
      (tenant_id, id, from_status, to_status, reason, operator_id, reference, changed_at)
    values (p_tenant, gen_random_uuid(), v_current, p_target, p_reason, p_operator, p_reference, v_at);

  insert into public.audit_events
      (tenant_id, id, actor_identity_id, actor_kind, action, resource_type, resource_id,
       occurred_at, correlation_id)
    values (p_tenant, gen_random_uuid(), p_operator, 'PLATFORM_OPERATOR',
            case when p_target = 'SUSPENDED' then 'organization.suspended'
                 else 'organization.reactivated' end,
            'organization', p_tenant::text, v_at, p_reference);

  return query select p_tenant, p_target, v_version, v_at;
end;
$$;

revoke all on function public.change_organization_status(uuid, uuid, text, text, text) from public;
