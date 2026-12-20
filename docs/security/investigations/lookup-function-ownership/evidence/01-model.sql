\ir shared/constants.inc.sql
\echo ==== 01 throwaway model, created by nexus_migrator as a migration would
\c nexus nexus_migrator
select current_user, session_user;

begin;

-- Organization registry. Its primary key IS the tenant id.
create table public.tenants (
  id     uuid primary key,
  slug   text not null unique check (slug <> ''),
  status text not null check (status in ('ACTIVE', 'SUSPENDED'))
);

-- Global identity (no tenant_id): one row per (issuer, subject) of the identity provider.
create table public.identities (
  id      uuid primary key,
  issuer  text not null check (issuer <> ''),
  subject text not null check (subject <> ''),
  unique (issuer, subject)
);

create table public.memberships (
  tenant_id   uuid not null references public.tenants (id),
  identity_id uuid not null references public.identities (id),
  role        text not null check (role in ('OWNER', 'ADMIN', 'MEMBER')),
  status      text not null check (status in ('ACTIVE', 'SUSPENDED')),
  primary key (tenant_id, identity_id)
);
-- Serves "memberships of one identity" and the foreign key to identities.
create index memberships_identity_id_idx on public.memberships (identity_id);

-- memberships: tenant-scoped, ENABLE + FORCE, the normative tenant policy.
alter table public.memberships enable row level security;
alter table public.memberships force row level security;
create policy memberships_tenant_isolation on public.memberships
  for all
  to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- tenants: ENABLE + FORCE as well. Without it a runtime with SELECT on the table could list every
-- customer organization (slug and status) with no tenant context.
alter table public.tenants enable row level security;
alter table public.tenants force row level security;
create policy tenants_tenant_isolation on public.tenants
  for all
  to nexus_app
  using      (id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- identities: global table, ENABLE + FORCE and NO policy and NO grant for nexus_app in this model.
-- It holds the (issuer, subject) pairs, which are exactly the arguments of the lookup: a runtime that
-- could list them could enumerate every membership through the lookup (shown in 14).
alter table public.identities enable row level security;
alter table public.identities force row level security;

-- Minimal runtime grants.
grant select, insert, update, delete on public.memberships to nexus_app;
grant select on public.tenants to nexus_app;

commit;

\echo ---- the owner is subject to FORCE ROW LEVEL SECURITY and no policy applies to it: it cannot seed
insert into public.tenants (id, slug, status) values (:'tenant_a', 'tenant-a', 'ACTIVE');
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
select count(*) as tenants_visible_to_owner from public.tenants;

\echo ---- seed inserted by the superuser (bypasses RLS); stands in for data written by the application over time
\c nexus postgres
select current_user, session_user;
insert into public.tenants (id, slug, status) values
  (:'tenant_a', 'tenant-a', 'ACTIVE'),
  (:'tenant_b', 'tenant-b', 'SUSPENDED');
insert into public.identities (id, issuer, subject) values
  (:'identity_1', :'issuer', :'subject_1'),
  (:'identity_2', :'issuer', :'subject_2');
insert into public.memberships (tenant_id, identity_id, role, status) values
  (:'tenant_a', :'identity_1', 'OWNER',  'ACTIVE'),
  (:'tenant_b', :'identity_1', 'MEMBER', 'SUSPENDED'),
  (:'tenant_b', :'identity_2', 'ADMIN',  'ACTIVE');
select m.tenant_id, t.slug, t.status as tenant_status, i.subject, m.role, m.status as membership_status
  from public.memberships m
  join public.tenants t on t.id = m.tenant_id
  join public.identities i on i.id = m.identity_id
 order by t.slug, i.subject;

\echo ---- catalog: RLS flags, policies and privileges of the model
select c.relname as table, pg_get_userbyid(c.relowner) as owner, c.relrowsecurity as rls_enabled, c.relforcerowsecurity as rls_forced
  from pg_class c
 where c.relnamespace = 'public'::regnamespace and c.relkind = 'r'
 order by c.relname;
select tablename, policyname, permissive, roles, cmd, qual, with_check
  from pg_policies
 where schemaname = 'public'
 order by tablename, policyname;
select grantee, table_name, string_agg(privilege_type, ', ' order by privilege_type) as table_privileges
  from information_schema.role_table_grants
 where table_schema = 'public' and grantee like 'nexus%' and grantee <> 'nexus_migrator'
 group by grantee, table_name
 order by grantee, table_name;

\echo ---- tenant isolation of the model as seen by the runtime role
\c nexus nexus_app
select current_user, session_user;
select count(*) as memberships_without_context from public.memberships;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] nexus_app sees no membership without tenant context
select count(*) = 0 as ok from public.tenants \gset
\echo CHECK [:ok] nexus_app sees no tenant without tenant context
select count(*) from public.identities;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

begin;
select set_config('app.tenant_id', :'tenant_a', true);
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select bool_and(tenant_id = :'tenant_a'::uuid) and count(*) = 1 as ok from public.memberships \gset
\echo CHECK [:ok] with app.tenant_id = tenant A only the membership of tenant A is visible
select id, slug, status from public.tenants;
commit;

begin;
select set_config('app.tenant_id', :'tenant_b', true);
select count(*) = 2 and bool_and(tenant_id = :'tenant_b'::uuid) as ok from public.memberships \gset
\echo CHECK [:ok] with app.tenant_id = tenant B only the two memberships of tenant B are visible
commit;

-- After a transaction-local set_config the session keeps an empty string, not NULL: still zero rows.
select current_setting('app.tenant_id', true) = '' as setting_is_empty_string_after_commit;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] the connection sees nothing again after the tenant-scoped transaction ended

begin;
select set_config('app.tenant_id', 'not-a-uuid', true);
select count(*) from public.memberships;
\echo CHECK-SQLSTATE expected=22P02 observed=:SQLSTATE
rollback;
