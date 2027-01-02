\ir shared/constants.inc.sql
\echo ==== 03 read access of nexus_lookup: column-level SELECT and FOR SELECT policies (needed by every alternative whose function is owned by nexus_lookup)
\c nexus nexus_migrator
select current_user, session_user;

\echo ---- before any grant: what a function owned by nexus_lookup would get
begin;
set local role nexus_lookup;
select current_user, session_user;
select count(*) from public.memberships;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;

\echo ---- column-level SELECT only on what the membership lookup reads
grant select (tenant_id, identity_id, role, status) on public.memberships to nexus_lookup;
grant select (id, status) on public.tenants to nexus_lookup;
grant select (id, issuer, subject) on public.identities to nexus_lookup;

\echo ---- grants alone are not enough: nexus_lookup is not the owner, and RLS without an applicable policy denies every row
begin;
set local role nexus_lookup;
select current_user, session_user;
select count(*) as memberships_visible, (select count(*) from public.tenants) as tenants_visible,
       (select count(*) from public.identities) as identities_visible
  from public.memberships;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] with grants but no policy nexus_lookup sees zero memberships
rollback;

\echo ---- read-only policies for nexus_lookup
create policy memberships_lookup_read on public.memberships for select to nexus_lookup using (true);
create policy tenants_lookup_read     on public.tenants     for select to nexus_lookup using (true);
create policy identities_lookup_read  on public.identities  for select to nexus_lookup using (true);

begin;
set local role nexus_lookup;
select current_user, session_user;
select count(*) as memberships_visible, (select count(*) from public.tenants) as tenants_visible,
       (select count(*) from public.identities) as identities_visible
  from public.memberships;
select count(*) = 3 as ok from public.memberships \gset
\echo CHECK [:ok] with grants and FOR SELECT policies nexus_lookup reads the three memberships
savepoint s;
-- uma coluna que não foi concedida
select slug from public.tenants;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint s;
-- nenhum privilégio de escrita
update public.memberships set role = 'OWNER';
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint s;
delete from public.memberships;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint s;
-- nenhum DDL: ela não é dona de tabela nenhuma
alter table public.memberships no force row level security;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint s;
alter table public.memberships disable row level security;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint s;
drop policy memberships_tenant_isolation on public.memberships;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint s;
create temporary table lookup_temp_probe (id integer);
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;

\echo ---- resulting privileges of nexus_lookup
\c nexus postgres
select current_user, session_user;
select rolname, rolcanlogin, rolsuper, rolbypassrls, rolcreatedb, rolcreaterole, rolreplication
  from pg_roles where rolname = 'nexus_lookup';
select table_name, string_agg(column_name, ', ' order by column_name) as columns, privilege_type
  from information_schema.column_privileges
 where grantee = 'nexus_lookup' and table_schema = 'public'
 group by table_name, privilege_type
 order by table_name;
select count(*) = 0 as ok
  from information_schema.role_table_grants
 where grantee = 'nexus_lookup' \gset
\echo CHECK [:ok] nexus_lookup holds no table-level privilege, only column-level SELECT
select tablename, policyname, roles, cmd, qual, with_check
  from pg_policies
 where schemaname = 'public' and 'nexus_lookup' = any (roles)
 order by tablename;
select count(*) = 0 as ok
  from pg_class c where c.relowner = 'nexus_lookup'::regrole \gset
\echo CHECK [:ok] nexus_lookup owns no relation

\echo ---- the runtime role gained nothing
\c nexus nexus_app
select current_user, session_user;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] nexus_app still sees no membership without tenant context
set role nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
