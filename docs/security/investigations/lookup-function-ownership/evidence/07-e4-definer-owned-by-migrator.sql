\ir shared/constants.inc.sql
\echo ==== E4 alternative C: SECURITY DEFINER function owned by nexus_migrator, the owner of the tables
\c nexus nexus_migrator
select current_user, session_user;
begin;
create function public.c_memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select m.tenant_id, m.role, m.status, t.status
    from public.identities i
    join public.memberships m on m.identity_id = i.id
    join public.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
$$;
grant execute on function public.c_memberships_of_principal(text, text) to nexus_app;
-- Reports the identity under which the body of a function owned by nexus_migrator runs.
create function public.c_definer_identity() returns text
  language sql stable security definer set search_path = pg_catalog, pg_temp
as $$ select current_user::text $$;
grant execute on function public.c_definer_identity() to nexus_app;
commit;
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.prosecdef as security_definer, p.proacl as acl
  from pg_proc p where p.proname like 'c\_%' and p.pronamespace = 'public'::regnamespace order by 1;

\echo ---- C as written: FORCE ROW LEVEL SECURITY binds the owner too, and no policy names nexus_migrator
\c nexus nexus_app
select current_user, session_user;
select public.c_definer_identity() as body_runs_as;
select * from public.c_memberships_of_principal(:'issuer', :'subject_1');
select count(*) = 0 as ok from public.c_memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] C: without tenant context the function owned by the table owner returns nothing
begin;
select set_config('app.tenant_id', :'tenant_a', true);
select * from public.c_memberships_of_principal(:'issuer', :'subject_1');
select count(*) = 0 as ok from public.c_memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] C: even with app.tenant_id set it returns nothing (the tenant policy is TO nexus_app, the body runs as nexus_migrator)
commit;

\echo ---- C.1 making it work with FOR SELECT policies for the owner
\c nexus nexus_migrator
select current_user, session_user;
create policy memberships_owner_read on public.memberships for select to nexus_migrator using (true);
create policy tenants_owner_read     on public.tenants     for select to nexus_migrator using (true);
create policy identities_owner_read  on public.identities  for select to nexus_migrator using (true);
\c nexus nexus_app
select current_user, session_user;
select * from public.c_memberships_of_principal(:'issuer', :'subject_1') order by tenant_id;
select count(*) = 2 as ok from public.c_memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] C.1: with owner policies the function returns the two memberships of identity 1
\echo ---- C.1 consequence: the LOGIN role that runs DDL now reads every tenant directly, with no tenant context
\c nexus nexus_migrator
select current_user, session_user;
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select count(*) = 3 as ok from public.memberships \gset
\echo CHECK [:ok] C.1: nexus_migrator reads all three memberships of both tenants directly
drop policy memberships_owner_read on public.memberships;
drop policy tenants_owner_read on public.tenants;
drop policy identities_owner_read on public.identities;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] owner policies removed: nexus_migrator sees nothing again

\echo ---- C.2 making it work by dropping FORCE (contradicts the normative ENABLE + FORCE requirement)
alter table public.memberships no force row level security;
alter table public.tenants no force row level security;
alter table public.identities no force row level security;
\c nexus nexus_app
select current_user, session_user;
select count(*) = 2 as ok from public.c_memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] C.2: without FORCE the owner bypasses RLS and the function returns the two memberships
\c nexus nexus_migrator
select current_user, session_user;
select count(*) = 3 as ok from public.memberships \gset
\echo CHECK [:ok] C.2: without FORCE nexus_migrator reads every membership directly
alter table public.memberships force row level security;
alter table public.tenants force row level security;
alter table public.identities force row level security;
select bool_and(c.relrowsecurity and c.relforcerowsecurity) as ok
  from pg_class c
 where c.relnamespace = 'public'::regnamespace and c.relname in ('tenants', 'identities', 'memberships') \gset
\echo CHECK [:ok] ENABLE + FORCE restored on the three tables

\echo ---- blast radius: what the identity of the definer (nexus_migrator) may do; a flaw in such a function inherits all of it
\echo ---- (the same statements run as nexus_lookup fail with 42501, see 03-lookup-role-read-access)
begin;
select current_user, session_user;
alter table public.memberships no force row level security;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
alter table public.memberships disable row level security;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
drop policy tenants_tenant_isolation on public.tenants;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
create policy everything_for_runtime on public.identities for all to nexus_app using (true) with check (true);
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
grant all on public.identities to nexus_app;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
drop table public.memberships;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
rollback;

\echo ---- C cleanup
drop function public.c_memberships_of_principal(text, text);
drop function public.c_definer_identity();
select count(*) = 0 as ok from pg_proc p where p.proname like 'c\_%' and p.pronamespace = 'public'::regnamespace \gset
\echo CHECK [:ok] no function of alternative C is left
select count(*) = 0 as ok from pg_policies where 'nexus_migrator' = any (roles) \gset
\echo CHECK [:ok] no policy names nexus_migrator
