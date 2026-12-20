\ir shared/constants.inc.sql
\echo ==== E2 alternative A: a dedicated schema for the lookup functions

\echo ---- E2.0 who can create the schema: nexus_migrator has no CREATE on the database
\c nexus nexus_migrator
select current_user, session_user;
create schema lookup_a1 authorization nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
create schema lookup_a2;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

\echo ---- E2.0b what-if: CREATE on the database for nexus_migrator (granted, tried, revoked)
\c nexus postgres
select current_user, session_user;
grant create on database nexus to nexus_migrator;
\c nexus nexus_migrator
select current_user, session_user;
begin;
create schema probe_schema_owned_by_lookup authorization nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
select n.nspname as schema, pg_get_userbyid(n.nspowner) as owner from pg_namespace n where n.nspname = 'probe_schema_owned_by_lookup';
rollback;
\c nexus postgres
select current_user, session_user;
revoke create on database nexus from nexus_migrator;
select (not has_database_privilege('nexus_migrator', 'nexus', 'CREATE')) as ok \gset
\echo CHECK [:ok] CREATE on the database was taken back from nexus_migrator

\echo ==== E2.A1 schema OWNED BY nexus_lookup; functions created under SET LOCAL ROLE nexus_lookup
\echo ---- A1 step run by the superuser (what the provisioning script would have to add)
create schema lookup_a1 authorization nexus_lookup;
select n.nspname as schema, pg_get_userbyid(n.nspowner) as owner, n.nspacl as acl from pg_namespace n where n.nspname = 'lookup_a1';

\echo ---- A1 without SET ROLE the migration role can do nothing in that schema
\c nexus nexus_migrator
select current_user, session_user;
create function lookup_a1.probe() returns integer language sql as $$ select 1 $$;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
grant usage on schema lookup_a1 to nexus_app;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
alter default privileges for role nexus_lookup revoke execute on functions from public;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

\echo ---- A1 migration, first part: create the function as nexus_lookup
\set fn_schema lookup_a1
begin;
set local role nexus_lookup;
select current_user, session_user;
\ir shared/create-lookup-function.inc.sql
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
-- The baseline default privileges belong to nexus_migrator. This function was created by nexus_lookup.
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl,
       has_function_privilege('public', p.oid, 'EXECUTE') as public_may_execute
  from pg_proc p where p.oid = 'lookup_a1.memberships_of_principal(text, text)'::regprocedure;
select has_function_privilege('public', 'lookup_a1.memberships_of_principal(text, text)', 'EXECUTE') as ok \gset
\echo CHECK [:ok] a function created under SET ROLE nexus_lookup is executable by PUBLIC until it is revoked explicitly
revoke all on function lookup_a1.memberships_of_principal(text, text) from public;
select p.proacl as acl, has_function_privilege('public', p.oid, 'EXECUTE') as public_may_execute
  from pg_proc p where p.oid = 'lookup_a1.memberships_of_principal(text, text)'::regprocedure;
reset role;
select current_user, session_user;
commit;

\echo ---- A1 runtime: no USAGE on the schema yet
\c nexus nexus_app
select current_user, session_user;
select * from lookup_a1.memberships_of_principal(:'issuer', :'subject_1');
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

\echo ---- A1 migration, second part: USAGE on the schema (only the schema owner can grant it)
\c nexus nexus_migrator
select current_user, session_user;
begin;
set local role nexus_lookup;
grant usage on schema lookup_a1 to nexus_app;
reset role;
commit;
\c nexus nexus_app
select current_user, session_user;
select * from lookup_a1.memberships_of_principal(:'issuer', :'subject_1');
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

\echo ---- A1 migration, third part: EXECUTE for the runtime role
\c nexus nexus_migrator
select current_user, session_user;
begin;
set local role nexus_lookup;
grant execute on function lookup_a1.memberships_of_principal(text, text) to nexus_app;
reset role;
commit;
\c nexus nexus_app
select current_user, session_user;
select * from lookup_a1.memberships_of_principal(:'issuer', :'subject_1') order by tenant_id;
select count(*) = 2 as ok from lookup_a1.memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] A1: nexus_app gets the two memberships of identity 1 through the function

\echo ---- A1 default privileges of nexus_lookup: must be changed by nexus_lookup itself (or by a superuser FOR ROLE)
\c nexus nexus_migrator
select current_user, session_user;
begin;
set local role nexus_lookup;
alter default privileges revoke execute on functions from public;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
create function lookup_a1.default_privilege_probe() returns integer language sql as $$ select 1 $$;
select p.proacl as acl, has_function_privilege('public', p.oid, 'EXECUTE') as public_may_execute
  from pg_proc p where p.oid = 'lookup_a1.default_privilege_probe()'::regprocedure;
select (not has_function_privilege('public', 'lookup_a1.default_privilege_probe()', 'EXECUTE')) as ok \gset
\echo CHECK [:ok] after ALTER DEFAULT PRIVILEGES run as nexus_lookup, its new functions are not executable by PUBLIC
drop function lookup_a1.default_privilege_probe();
reset role;
commit;
select pg_get_userbyid(d.defaclrole) as objects_created_by, d.defaclobjtype as object_type, d.defaclacl as default_acl
  from pg_default_acl d order by 1;

\echo ---- A1 maintenance: the migration role is neither owner of the function nor of the schema
begin;
drop function lookup_a1.memberships_of_principal(text, text);
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
begin;
set local role nexus_lookup;
alter function lookup_a1.memberships_of_principal(text, text) set search_path = pg_catalog, pg_temp;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
rollback;

\echo ---- A1 simulation of a changeset that forgets RESET ROLE: the bookkeeping write of the migration tool would run as nexus_lookup
create table public.changelog_bookkeeping_probe (id text primary key);
begin;
set local role nexus_lookup;
select current_user, session_user;
insert into public.changelog_bookkeeping_probe (id) values ('changeset-1');
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
drop table public.changelog_bookkeeping_probe;

\echo ==== E2.A2 schema OWNED BY nexus_migrator; function created by the migration role, then ALTER ... OWNER TO nexus_lookup
\echo ---- A2 step run by the superuser (what the provisioning script would have to add)
\c nexus postgres
select current_user, session_user;
create schema lookup_a2 authorization nexus_migrator;
select n.nspname as schema, pg_get_userbyid(n.nspowner) as owner, n.nspacl as acl from pg_namespace n where n.nspname = 'lookup_a2';

\echo ---- A2 migration: everything runs as nexus_migrator, no SET ROLE
\c nexus nexus_migrator
select current_user, session_user;
\set fn_schema lookup_a2
begin;
grant usage on schema lookup_a2 to nexus_app;
\ir shared/create-lookup-function.inc.sql
-- Created by nexus_migrator: the baseline default privileges apply, PUBLIC gets nothing.
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl,
       has_function_privilege('public', p.oid, 'EXECUTE') as public_may_execute
  from pg_proc p where p.oid = 'lookup_a2.memberships_of_principal(text, text)'::regprocedure;
select (not has_function_privilege('public', 'lookup_a2.memberships_of_principal(text, text)', 'EXECUTE')) as ok \gset
\echo CHECK [:ok] a function created by nexus_migrator is not executable by PUBLIC (baseline default privileges)
grant execute on function lookup_a2.memberships_of_principal(text, text) to nexus_app;
savepoint before_owner_change;
-- nexus_lookup has no privilege on the dedicated schema yet
alter function lookup_a2.memberships_of_principal(text, text) owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback to savepoint before_owner_change;
grant create on schema lookup_a2 to nexus_lookup;
alter function lookup_a2.memberships_of_principal(text, text) owner to nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
-- CREATE was needed only for the transfer; it is taken back before the transaction commits.
revoke create on schema lookup_a2 from nexus_lookup;
select p.oid::regprocedure as function, pg_get_userbyid(p.proowner) as owner, p.proacl as acl
  from pg_proc p where p.oid = 'lookup_a2.memberships_of_principal(text, text)'::regprocedure;
select n.nspname as schema, pg_get_userbyid(n.nspowner) as owner, n.nspacl as acl from pg_namespace n where n.nspname = 'lookup_a2';
commit;

select r.role,
       has_schema_privilege(r.role, 'lookup_a2', 'USAGE')  as usage,
       has_schema_privilege(r.role, 'lookup_a2', 'CREATE') as "create"
  from unnest(array['public', 'nexus_migrator', 'nexus_app', 'nexus_lookup']) as r(role);
select (not has_schema_privilege('nexus_lookup', 'lookup_a2', 'CREATE')
        and not has_schema_privilege('nexus_lookup', 'lookup_a2', 'USAGE')) as ok \gset
\echo CHECK [:ok] A2: after the migration nexus_lookup has neither CREATE nor USAGE on the dedicated schema

\echo ---- A2 runtime: the function works although its owner has no privilege on the schema that contains it
\c nexus nexus_app
select current_user, session_user;
select * from lookup_a2.memberships_of_principal(:'issuer', :'subject_1') order by tenant_id;
select count(*) = 2 as ok from lookup_a2.memberships_of_principal(:'issuer', :'subject_1') \gset
\echo CHECK [:ok] A2: nexus_app gets the two memberships of identity 1 through the function

\echo ---- A2 maintenance by the migration role (schema owner, not function owner)
\c nexus nexus_migrator
select current_user, session_user;
begin;
alter function lookup_a2.memberships_of_principal(text, text) set search_path = pg_catalog, pg_temp;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
begin;
create or replace function lookup_a2.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer set search_path = pg_catalog, pg_temp
as $$ select null::uuid, null::text, null::text, null::text where false $$;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
-- Under the identity of nexus_lookup: without USAGE on the schema the owner cannot even name its own function.
begin;
set local role nexus_lookup;
select current_user, session_user;
alter function lookup_a2.memberships_of_principal(text, text) set search_path = pg_catalog, pg_temp;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
-- With USAGE (granted for the duration of this transaction) an attribute change needs ownership only...
begin;
grant usage on schema lookup_a2 to nexus_lookup;
set local role nexus_lookup;
alter function lookup_a2.memberships_of_principal(text, text) set search_path = pg_catalog, pg_temp;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
savepoint s;
-- ...but CREATE OR REPLACE needs CREATE on the schema again.
create or replace function lookup_a2.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer set search_path = pg_catalog, pg_temp
as $$ select null::uuid, null::text, null::text, null::text where false $$;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;
-- The schema owner may drop the function it does not own: replace = drop + create + grant + transfer.
begin;
drop function lookup_a2.memberships_of_principal(text, text);
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
rollback;

\echo ---- A2 variant with a STANDING CREATE for nexus_lookup: creating as nexus_lookup also works, and what that role could then add
begin;
grant create on schema lookup_a2 to nexus_lookup;
set local role nexus_lookup;
select current_user, session_user;
create function lookup_a2.created_with_standing_create() returns integer language sql as $$ select 1 $$;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
-- (looked up through the catalog: with CREATE but no USAGE the role cannot resolve the name it just created)
select n.nspname as schema, p.proname as function, pg_get_userbyid(p.proowner) as owner,
       has_function_privilege('public', p.oid, 'EXECUTE') as public_may_execute
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
 where n.nspname = 'lookup_a2' and p.proname = 'created_with_standing_create';
rollback;
select count(*) = 1 as ok
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
 where n.nspname = 'lookup_a2' \gset
\echo CHECK [:ok] lookup_a2 holds exactly one function at the end of the experiment
