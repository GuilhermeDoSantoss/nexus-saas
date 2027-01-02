\ir shared/constants.inc.sql
\echo ==== E1 transferring the ownership of a function to nexus_lookup
\c nexus nexus_migrator
select current_user, session_user;

create function public.e1_probe() returns integer
  language sql security definer set search_path = pg_catalog, pg_temp
as $$ select 1 $$;
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl
  from pg_proc p where p.oid = 'public.e1_probe()'::regprocedure;

\echo ---- E1.a nexus_migrator is NOT a member of nexus_lookup (membership revoked by the superuser for this step only)
\c nexus postgres
select current_user, session_user;
revoke nexus_lookup from nexus_migrator;
select count(*) as memberships_of_migrator from pg_auth_members a join pg_roles m on m.oid = a.member where m.rolname = 'nexus_migrator';
\c nexus nexus_migrator
select current_user, session_user;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
set role nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

\echo ---- E1.a2 membership WITH INHERIT TRUE, SET FALSE: holding the privileges of the role is not what is checked
\c nexus postgres
select current_user, session_user;
grant nexus_lookup to nexus_migrator with inherit true, set false;
\c nexus nexus_migrator
select current_user, session_user;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

\echo ---- E1.b membership exactly as the provisioning script grants it: WITH INHERIT FALSE, SET TRUE
\c nexus postgres
select current_user, session_user;
revoke nexus_lookup from nexus_migrator;
grant nexus_lookup to nexus_migrator with inherit false, set true;
select r.rolname as role, m.rolname as member, a.admin_option, a.inherit_option, a.set_option
  from pg_auth_members a join pg_roles r on r.oid = a.roleid join pg_roles m on m.oid = a.member
 where m.rolname = 'nexus_migrator';
select has_schema_privilege('nexus_lookup', 'public', 'USAGE') as lookup_usage_on_public,
       has_schema_privilege('nexus_lookup', 'public', 'CREATE') as lookup_create_on_public;
\c nexus nexus_migrator
select current_user, session_user;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

-- A mesma causa raiz quando a função é criada diretamente com a identidade de nexus_lookup.
begin;
set local role nexus_lookup;
select current_user, session_user;
create function public.e1_created_as_lookup() returns integer language sql as $$ select 1 $$;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;

\echo ---- E1.c what makes it succeed
\echo ---- E1.c1 CREATE on the schema for the NEW OWNER (granted by the schema owner), with SET membership
begin;
grant create on schema public to nexus_lookup;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl
  from pg_proc p where p.oid = 'public.e1_probe()'::regprocedure;
rollback;

\echo ---- E1.c2 CREATE alone is enough: USAGE on the schema is not part of the check
begin;
revoke usage on schema public from nexus_lookup;
grant create on schema public to nexus_lookup;
select n.nspacl as acl_of_public from pg_namespace n where n.nspname = 'public';
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
rollback;

\echo ---- E1.c3 CREATE on the schema without SET membership is not enough either
\c nexus postgres
select current_user, session_user;
revoke nexus_lookup from nexus_migrator;
\c nexus nexus_migrator
select current_user, session_user;
begin;
grant create on schema public to nexus_lookup;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
\c nexus postgres
select current_user, session_user;
grant nexus_lookup to nexus_migrator with inherit false, set true;

\echo ---- E1.c4 a superuser is exempt from both conditions
begin;
select has_schema_privilege('nexus_lookup', 'public', 'CREATE') as lookup_create_on_public;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl
  from pg_proc p where p.oid = 'public.e1_probe()'::regprocedure;
rollback;

\echo ---- E1.d the order of the statements matters: after the transfer the migration role can no longer manage the ACL
\c nexus nexus_migrator
select current_user, session_user;
begin;
grant create on schema public to nexus_lookup;
alter function public.e1_probe() owner to nexus_lookup;
savepoint after_owner_change;
revoke all on function public.e1_probe() from public;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint after_owner_change;
grant execute on function public.e1_probe() to nexus_app;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;

\echo ---- E1.d2 working order: grant first, transfer afterwards; the ACL entries are re-attributed to the new owner
begin;
grant create on schema public to nexus_lookup;
grant execute on function public.e1_probe() to nexus_app;
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl
  from pg_proc p where p.oid = 'public.e1_probe()'::regprocedure;
alter function public.e1_probe() owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl
  from pg_proc p where p.oid = 'public.e1_probe()'::regprocedure;
select (pg_get_userbyid(p.proowner) = 'nexus_lookup'
        and p.proacl::text = '{nexus_lookup=X/nexus_lookup,nexus_app=X/nexus_lookup}') as ok
  from pg_proc p where p.oid = 'public.e1_probe()'::regprocedure \gset
\echo CHECK [:ok] after the transfer the ACL is exactly owner + nexus_app, both granted by nexus_lookup
rollback;

\echo ---- E1 cleanup: probe removed, membership back to the provisioned state
drop function public.e1_probe();
select r.rolname as role, m.rolname as member, a.admin_option, a.inherit_option, a.set_option
  from pg_auth_members a join pg_roles r on r.oid = a.roleid join pg_roles m on m.oid = a.member
 where r.rolname like 'nexus%' or m.rolname like 'nexus%';
-- Só as memberships de nexus_lookup, a única que este experimento altera: o projeto provisiona outras
-- roles que nexus_migrator também pode assumir, e a quantidade delas muda com ele.
select count(*) = 1 and bool_and(r.rolname = 'nexus_lookup' and m.rolname = 'nexus_migrator'
                                 and not a.admin_option and not a.inherit_option and a.set_option) as ok
  from pg_auth_members a join pg_roles r on r.oid = a.roleid join pg_roles m on m.oid = a.member
 where 'nexus_lookup' in (r.rolname, m.rolname) \gset
\echo CHECK [:ok] role membership equals the provisioned state (nexus_migrator in nexus_lookup, INHERIT FALSE, SET TRUE)
select (not has_schema_privilege('nexus_lookup', 'public', 'CREATE')) as ok \gset
\echo CHECK [:ok] nexus_lookup has no CREATE on public after the experiment
