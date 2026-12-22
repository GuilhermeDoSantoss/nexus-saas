--liquibase formatted sql

--changeset nexus:audit-events-table splitStatements:true
--comment: Business audit trail of AUD-01: append-only, tenant-scoped with the canonical policy, insert-only for the runtime role, and a trigger that refuses UPDATE, DELETE and TRUNCATE even for the owner. Checked by TenantIsolationCatalog.

-- What a row is: in organization X, identity Y did action Z on resource W, at the database's time,
-- within request C. It is the business record of who did what, kept apart from technical logs: a
-- log line can be rotated, sampled or lost; this row is committed with the change it describes, or
-- not at all.
--
-- What is deliberately absent: request bodies, tokens, e-mail, names, payment data and free-form
-- metadata. The planned jsonb column is left out: nothing needs it yet, and a free-form column is
-- where personal data ends up by accident. The actor is stored by value, with no foreign key, so the
-- trail outlives any later change of membership (approved relational model).
create table public.audit_events (
  tenant_id         uuid        not null,
  id                uuid        not null,
  actor_identity_id uuid        not null,
  action            text        not null,
  resource_type     text        not null,
  resource_id       text        not null,
  occurred_at       timestamptz not null default now(),
  correlation_id    text,
  constraint audit_events_pkey primary key (tenant_id, id),
  constraint audit_events_tenant_fkey foreign key (tenant_id) references public.tenants (id),
  -- A closed vocabulary shape ("organization.provisioned"): lower-case words separated by dots.
  -- The shape keeps free text, and with it personal data, out of the column.
  constraint audit_events_action_format
    check (action ~ '^[a-z][a-z_]*(\.[a-z][a-z_]*)+$' and length(action) <= 64),
  constraint audit_events_resource_type_format
    check (resource_type ~ '^[a-z][a-z_]*$' and length(resource_type) <= 64),
  -- Identifiers of resources, not descriptions: bounded and without spaces.
  constraint audit_events_resource_id_format
    check (resource_id ~ '^[A-Za-z0-9._:-]+$' and length(resource_id) <= 128),
  -- The format the correlation filter accepts or generates; absent outside an HTTP request.
  constraint audit_events_correlation_id_format
    check (correlation_id is null or correlation_id ~ '^[A-Za-z0-9][A-Za-z0-9._-]{7,63}$')
);

-- The paginated trail of one organization, newest first (planned index of the relational model).
create index audit_events_tenant_occurred_idx
  on public.audit_events (tenant_id, occurred_at, id);

alter table public.audit_events enable row level security;
alter table public.audit_events force row level security;

create policy audit_events_tenant_isolation on public.audit_events
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role: append, with every column except the time, which is the database's so no caller
-- can backdate an event. No SELECT yet (reading the trail arrives with its query capability), no
-- UPDATE, no DELETE, no TRUNCATE, ever.
grant insert (tenant_id, id, actor_identity_id, action, resource_type, resource_id, correlation_id)
  on public.audit_events to nexus_app;

-- Defense in depth beyond the grants: even the owner, or a future grant by mistake, cannot change
-- or remove an event. The function is owned by the migration role, runs with the caller's rights
-- and does nothing but refuse.
create function public.audit_events_reject_change()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  raise exception 'audit events are append-only: % refused', tg_op
    using errcode = 'insufficient_privilege';
end
$$;

revoke all on function public.audit_events_reject_change() from public;

create trigger audit_events_reject_update_delete
  before update or delete on public.audit_events
  for each row execute function public.audit_events_reject_change();

create trigger audit_events_reject_truncate
  before truncate on public.audit_events
  for each statement execute function public.audit_events_reject_change();
