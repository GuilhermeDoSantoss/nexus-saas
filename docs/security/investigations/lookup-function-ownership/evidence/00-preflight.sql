\ir shared/constants.inc.sql
\echo ==== 00 preflight: cluster state after the project provisioning script and the baseline migration
\c nexus postgres
select current_user, session_user;
select version();
show row_security;
show search_path;

\echo ---- role attributes as provisioned
select rolname, rolcanlogin, rolsuper, rolbypassrls, rolcreatedb, rolcreaterole, rolreplication, rolinherit
  from pg_roles
 where rolname in ('nexus_migrator', 'nexus_app', 'nexus_lookup')
 order by rolname;
select bool_and(not rolsuper and not rolbypassrls and not rolcreatedb and not rolcreaterole and not rolreplication) as ok
  from pg_roles
 where rolname in ('nexus_migrator', 'nexus_app', 'nexus_lookup') \gset
\echo CHECK [:ok] no nexus role is SUPERUSER, BYPASSRLS, CREATEDB, CREATEROLE or REPLICATION
select (not rolcanlogin) as ok from pg_roles where rolname = 'nexus_lookup' \gset
\echo CHECK [:ok] nexus_lookup is NOLOGIN

\echo ---- role memberships as provisioned
select r.rolname as role, m.rolname as member, a.admin_option, a.inherit_option, a.set_option, g.rolname as grantor
  from pg_auth_members a
  join pg_roles r on r.oid = a.roleid
  join pg_roles m on m.oid = a.member
  join pg_roles g on g.oid = a.grantor
 where r.rolname like 'nexus%' or m.rolname like 'nexus%'
 order by 1, 2;
select count(*) = 0 as ok
  from pg_auth_members a join pg_roles m on m.oid = a.member
 where m.rolname = 'nexus_app' \gset
\echo CHECK [:ok] nexus_app is not a member of any role

\echo ---- database privileges
select datname, pg_get_userbyid(datdba) as owner, datacl from pg_database order by datname;
select r.role,
       has_database_privilege(r.role, 'nexus', 'CONNECT')   as may_connect,
       has_database_privilege(r.role, 'nexus', 'CREATE')    as may_create_schema,
       has_database_privilege(r.role, 'nexus', 'TEMPORARY') as may_create_temp
  from unnest(array['public', 'nexus_migrator', 'nexus_app', 'nexus_lookup']) as r(role);
select (not has_database_privilege('nexus_app', 'nexus', 'TEMPORARY')
        and not has_database_privilege('nexus_lookup', 'nexus', 'TEMPORARY')
        and not has_database_privilege('public', 'nexus', 'TEMPORARY')) as ok \gset
\echo CHECK [:ok] neither nexus_app, nexus_lookup nor PUBLIC has TEMPORARY on the database
select (not has_database_privilege('nexus_migrator', 'nexus', 'CREATE')) as ok \gset
\echo CHECK [:ok] nexus_migrator cannot create schemas (no CREATE on the database)

\echo ---- schema public after the baseline
select n.nspname as schema, pg_get_userbyid(n.nspowner) as owner, n.nspacl as acl
  from pg_namespace n
 where n.nspname = 'public';
select r.role,
       has_schema_privilege(r.role, 'public', 'USAGE')  as usage,
       has_schema_privilege(r.role, 'public', 'CREATE') as "create"
  from unnest(array['public', 'nexus_migrator', 'nexus_app', 'nexus_lookup']) as r(role);

\echo ---- default privileges recorded by the baseline (they are keyed by the creating role)
select pg_get_userbyid(d.defaclrole) as objects_created_by,
       coalesce(n.nspname, '(any schema)') as in_schema,
       d.defaclobjtype as object_type,
       d.defaclacl as default_acl
  from pg_default_acl d
  left join pg_namespace n on n.oid = d.defaclnamespace;
select count(*) = 1 as ok
  from pg_default_acl d
 where pg_get_userbyid(d.defaclrole) = 'nexus_migrator' and d.defaclobjtype = 'f' \gset
\echo CHECK [:ok] the only default-privilege entry for functions belongs to nexus_migrator

\echo ---- what the runtime role cannot do as provisioned
\c nexus nexus_app
select current_user, session_user;
set role nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
set role nexus_migrator;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
create temporary table runtime_temp_probe (id integer);
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
create table public.runtime_table_probe (id integer);
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
create schema runtime_schema_probe;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
