--liquibase formatted sql

--changeset nexus:organizations-lifecycle-roles-preconditions
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:2 select count(*) from pg_roles where rolname in ('nexus_lifecycle', 'nexus_platform_operator') and not rolcanlogin and not rolsuper and not rolbypassrls
--comment: The lifecycle roles are provisioned by infrastructure (infra/postgres/init), never by a migration. An existing database needs the step of the migration failure runbook (GOV-35).
select 1;

--changeset nexus:organizations-platform-operator-login
--comment: Each platform operator is tied to one PostgreSQL login: the lifecycle procedure identifies the operator by the login of the session, never by an argument (GOV-35).

-- The login of the operator's own PostgreSQL role (one per person, member of
-- nexus_platform_operator). Nullable only for operators registered before GOV-35, who cannot act
-- until the administrator links them to a login. Unique: one login is one operator. The format is
-- the one the runbook creates (lower-case, digits, underscore), so the value is always a plain role
-- name compared as text with session_user.
alter table public.platform_operators add column db_login text;
alter table public.platform_operators add constraint platform_operators_db_login_key unique (db_login);
alter table public.platform_operators add constraint platform_operators_db_login_valid
  check (db_login is null or db_login ~ '^[a-z][a-z0-9_]{2,62}$');

--changeset nexus:organizations-lifecycle-privileges
--comment: What the owner of the lifecycle functions (nexus_lifecycle) may do: the columns of the organization's state, the history and the audit insert, each bound to the organization of the transaction. Nothing for any login.

-- nexus_lifecycle has no login: its privileges are exercised only through the SECURITY DEFINER
-- functions below, which bind the transaction to one organization (app.tenant_id) before touching
-- anything. The policies use the same canonical expression as the runtime role's, so even a defect
-- in a function body can only reach the organization it bound. Column grants keep it to the state
-- of the organization: it cannot read or change the name, the slug or anything else.
grant usage on schema public to nexus_lifecycle;

grant select (id, status, suspended_at, suspension_reason, version) on public.tenants
  to nexus_lifecycle;
grant update (status, suspended_at, suspension_reason, version) on public.tenants
  to nexus_lifecycle;
create policy tenants_lifecycle on public.tenants
  for all to nexus_lifecycle
  using      (id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (id = nullif(current_setting('app.tenant_id', true), '')::uuid);

grant select (tenant_id, id, from_status, to_status, reason, operator_id, reference, changed_at)
  on public.organization_status_changes to nexus_lifecycle;
grant insert (tenant_id, id, from_status, to_status, reason, operator_id, reference, changed_at)
  on public.organization_status_changes to nexus_lifecycle;
create policy organization_status_changes_lifecycle on public.organization_status_changes
  for all to nexus_lifecycle
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Insert only: the lifecycle functions write their audit event and never read the trail.
grant insert (tenant_id, id, actor_identity_id, actor_kind, action, resource_type, resource_id,
              occurred_at, correlation_id)
  on public.audit_events to nexus_lifecycle;
create policy audit_events_lifecycle_insert on public.audit_events
  for insert to nexus_lifecycle
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- The operator registry. Read: every row, so the history can show each change's operator. Update
-- is granted on status only because PostgreSQL requires an UPDATE privilege to lock a row
-- (SELECT ... FOR SHARE); the update policy reaches only the caller's own row and its check is
-- false, so no row can ever be changed through this role, not even by a defective function.
grant select (id, handle, status, db_login) on public.platform_operators to nexus_lifecycle;
grant update (status) on public.platform_operators to nexus_lifecycle;
create policy platform_operators_lifecycle_read on public.platform_operators
  for select to nexus_lifecycle
  using (true);
create policy platform_operators_lifecycle_lock on public.platform_operators
  for update to nexus_lifecycle
  using (db_login = session_user::text)
  with check (false);

--changeset nexus:organizations-lifecycle-functions splitStatements:false
--comment: The lifecycle procedure identifies the operator by the session's login and runs as nexus_lifecycle; only members of nexus_platform_operator may execute it. Read functions for the operator's routine checks (GOV-35).

-- The previous procedure (ORG-04) took the operator as an argument and ran with its caller's
-- privileges, which in practice meant a superuser. It is replaced, not kept beside the new one.
drop function public.change_organization_status(uuid, uuid, text, text, text);

-- The only way an organization changes state. Called by an operator's own login, member of
-- nexus_platform_operator (docs/operations/runbooks/organization-suspension.md).
--
-- Who: the operator is the row of platform_operators whose db_login is the session's login
-- (session_user). session_user is the role that authenticated the connection: neither SET ROLE nor
-- this function's SECURITY DEFINER changes it (current_user is nexus_lifecycle inside the function),
-- and only a superuser can change it. So an operator can act only as themselves, and nobody passes
-- an identity in. The row is locked FOR SHARE: an administrator disabling the operator at the same
-- moment waits for this change, and a change that starts after the disable commits is refused.
--
-- In one transaction, in this order:
--   1. the session's login must be an ACTIVE operator (NXO01); arguments present and the target a
--      status (NXO04);
--   2. the transaction is bound to the organization (app.tenant_id, transaction-local), so every
--      policy of nexus_lifecycle reaches that organization only;
--   3. the organization row is locked FOR NO KEY UPDATE (tenants is the last lock of the global
--      order of ADR-006; besides the operator row, a global registry no business transaction locks,
--      this function takes no other lock, so it cannot deadlock with business work). The weaker mode
--      serializes with the settings change and another lifecycle change, but not with business
--      inserts that only reference the organization;
--   4. the transition must change the state (NXO03) and the reason must belong to the direction
--      (NXO04);
--   5. state, current suspension and version change; one history row and one audit event (actor
--      kind PLATFORM_OPERATOR) are written with the same instant, read after the locks.
-- Any failure, including the audit insert, rolls everything back. Nothing else is touched: no
-- membership, invitation, project, task, subscription or usage row (GOV-21).
--
-- search_path is fixed and every name is schema-qualified, so nothing the caller creates (a temporary
-- table, a function in another schema) can stand in for an object used here.
create function public.change_organization_status(
    p_tenant uuid,
    p_target text,
    p_reason text,
    p_reference text)
  returns table (organization_id uuid, status text, version bigint, changed_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator uuid;
  v_current  text;
  v_version  bigint;
  v_at       timestamptz;
begin
  select o.id into v_operator
    from public.platform_operators o
   where o.db_login = session_user::text
     and o.status = 'ACTIVE'
     for share;
  if not found then
    raise exception 'the session''s login is not an active platform operator' using errcode = 'NXO01';
  end if;

  if p_tenant is null or p_target is null or p_reason is null or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;
  if p_target not in ('ACTIVE', 'SUSPENDED') then
    raise exception 'the target status is neither ACTIVE nor SUSPENDED' using errcode = 'NXO04';
  end if;

  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);

  select t.status into v_current
    from public.tenants t
   where t.id = p_tenant
     for no key update;
  if not found then
    raise exception 'the organization does not exist' using errcode = 'NXO02';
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

  -- One instant for the state, the history and the audit event: read after the locks, not the
  -- start of the transaction (the same rule as the revision stamps).
  v_at := pg_catalog.clock_timestamp();

  update public.tenants t
     set status = p_target,
         suspended_at = case when p_target = 'SUSPENDED' then v_at end,
         suspension_reason = case when p_target = 'SUSPENDED' then p_reason end,
         version = t.version + 1
   where t.id = p_tenant
  returning t.version into v_version;

  insert into public.organization_status_changes
      (tenant_id, id, from_status, to_status, reason, operator_id, reference, changed_at)
    values (p_tenant, pg_catalog.gen_random_uuid(), v_current, p_target, p_reason, v_operator,
            p_reference, v_at);

  insert into public.audit_events
      (tenant_id, id, actor_identity_id, actor_kind, action, resource_type, resource_id,
       occurred_at, correlation_id)
    values (p_tenant, pg_catalog.gen_random_uuid(), v_operator, 'PLATFORM_OPERATOR',
            case when p_target = 'SUSPENDED' then 'organization.suspended'
                 else 'organization.reactivated' end,
            'organization', p_tenant::text, v_at, p_reference);

  return query select p_tenant, p_target, v_version, v_at;
end;
$$;

-- The operator's routine check of one organization's current state. Same identity rule as the
-- change: only an active operator, identified by the session's login, and only the organization the
-- call binds. Returns no row for an organization that does not exist.
create function public.organization_lifecycle_status(p_tenant uuid)
  returns table (organization_id uuid, status text, suspension_reason text,
                 suspended_at timestamptz, version bigint)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
begin
  if not exists (select 1 from public.platform_operators o
                  where o.db_login = session_user::text and o.status = 'ACTIVE') then
    raise exception 'the session''s login is not an active platform operator' using errcode = 'NXO01';
  end if;
  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);
  return query
    select t.id, t.status, t.suspension_reason, t.suspended_at, t.version
      from public.tenants t
     where t.id = p_tenant;
end;
$$;

-- The lifecycle history of one organization, oldest first, with each change's operator handle.
create function public.organization_lifecycle_history(p_tenant uuid)
  returns table (changed_at timestamptz, from_status text, to_status text, reason text,
                 operator_handle text, reference text)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
begin
  if not exists (select 1 from public.platform_operators o
                  where o.db_login = session_user::text and o.status = 'ACTIVE') then
    raise exception 'the session''s login is not an active platform operator' using errcode = 'NXO01';
  end if;
  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);
  return query
    select c.changed_at, c.from_status, c.to_status, c.reason, o.handle, c.reference
      from public.organization_status_changes c
      join public.platform_operators o on o.id = c.operator_id
     where c.tenant_id = p_tenant
     order by c.changed_at, c.id;
end;
$$;

-- EXECUTE for the operators' group only: not PUBLIC, not the runtime role, not the lookup role.
revoke all on function public.change_organization_status(uuid, text, text, text) from public;
revoke all on function public.organization_lifecycle_status(uuid) from public;
revoke all on function public.organization_lifecycle_history(uuid) from public;
grant usage on schema public to nexus_platform_operator;
grant execute on function public.change_organization_status(uuid, text, text, text)
  to nexus_platform_operator;
grant execute on function public.organization_lifecycle_status(uuid) to nexus_platform_operator;
grant execute on function public.organization_lifecycle_history(uuid) to nexus_platform_operator;

-- The functions run as nexus_lifecycle. The new owner needs CREATE on the schema only for the
-- transfer (ADR-013, alternative A2); it is taken back in the same transaction.
grant create on schema public to nexus_lifecycle;
alter function public.change_organization_status(uuid, text, text, text) owner to nexus_lifecycle;
alter function public.organization_lifecycle_status(uuid) owner to nexus_lifecycle;
alter function public.organization_lifecycle_history(uuid) owner to nexus_lifecycle;
revoke create on schema public from nexus_lifecycle;
