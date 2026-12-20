\ir shared/constants.inc.sql
\echo ==== E3 alternative B: function kept in public, CREATE on public granted to nexus_lookup only inside the migration transaction
\c nexus nexus_migrator
select current_user, session_user;
\set fn_schema public
begin;
\ir shared/create-lookup-function.inc.sql
grant execute on function public.memberships_of_principal(text, text) to nexus_app;
grant create on schema public to nexus_lookup;
select has_schema_privilege('nexus_lookup', 'public', 'CREATE') as lookup_create_on_public_inside_the_transaction;
alter function public.memberships_of_principal(text, text) owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
revoke create on schema public from nexus_lookup;
select has_schema_privilege('nexus_lookup', 'public', 'CREATE') as lookup_create_on_public_before_commit;
commit;

\echo ---- B after commit: ownership stays valid without CREATE on the schema
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.prosecdef as security_definer, p.proacl as acl
  from pg_proc p where p.oid = 'public.memberships_of_principal(text, text)'::regprocedure;
select n.nspname as schema, pg_get_userbyid(n.nspowner) as owner, n.nspacl as acl from pg_namespace n where n.nspname = 'public';
select (pg_get_userbyid(p.proowner) = 'nexus_lookup' and not has_schema_privilege('nexus_lookup', 'public', 'CREATE')) as ok
  from pg_proc p where p.oid = 'public.memberships_of_principal(text, text)'::regprocedure \gset
\echo CHECK [:ok] B: the function is owned by nexus_lookup and nexus_lookup has no CREATE on public

\echo ---- B runtime: the function keeps working
\c nexus nexus_app
select current_user, session_user;
select * from public.memberships_of_principal(:'issuer', :'subject_1') order by tenant_id;
select count(*) = 2 as ok from public.memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] B: nexus_app gets the two memberships of identity 1 through the function

\echo ---- B maintenance: every later change of the body repeats the dance
\c nexus nexus_migrator
select current_user, session_user;
begin;
create or replace function public.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer set search_path = pg_catalog, pg_temp
as $$ select null::uuid, null::text, null::text, null::text where false $$;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
begin;
set local role nexus_lookup;
create or replace function public.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer set search_path = pg_catalog, pg_temp
as $$ select null::uuid, null::text, null::text, null::text where false $$;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
begin;
set local role nexus_lookup;
alter function public.memberships_of_principal(text, text) rename to memberships_of_principal_renamed;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
-- The owner of the schema (nexus_migrator) can always drop and start over.
begin;
drop function public.memberships_of_principal(text, text);
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
rollback;

\echo ---- B if the REVOKE is forgotten: nexus_lookup keeps CREATE on the schema that holds every table
begin;
grant create on schema public to nexus_lookup;
set local role nexus_lookup;
select current_user, session_user;
create table public.created_by_lookup_role (id integer);
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
create function public.shadow_candidate() returns integer language sql as $$ select 1 $$;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
rollback;
select (not has_schema_privilege('nexus_lookup', 'public', 'CREATE')) as ok \gset
\echo CHECK [:ok] nexus_lookup has no CREATE on public at the end of the experiment
