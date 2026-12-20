-- Read-only catalog checks used when a leak of tenant context is suspected.
-- Procedure: docs/operations/runbooks/tenant-context-leak-investigation.md
--
-- Run as a role that can read the catalogs of every schema (locally: the superuser of the
-- development container). Nothing is written and no business row is read: the script only
-- inspects roles, settings, table flags and policies.
--
-- Every check states its healthy result. A check marked "expected: no row" found a defect when it
-- returns rows. Each one was exercised against PostgreSQL 17.12 both in the healthy state and with
-- the defect introduced on purpose, to confirm that it detects what it claims to detect.
\pset pager off

\echo ==== 1. Role attributes (expected: only rolcanlogin is true, and never for nexus_lookup)
-- A runtime role with SUPERUSER or BYPASSRLS ignores every policy; that alone explains a leak.
select rolname, rolcanlogin, rolsuper, rolbypassrls, rolcreaterole, rolcreatedb, rolreplication
  from pg_roles
 where rolname in ('nexus_app', 'nexus_migrator', 'nexus_lookup')
 order by rolname;

\echo ==== 2. Roles the runtime role is a member of (expected: no row)
-- Membership would let the runtime inherit, or switch to, a role that policies treat differently.
select granted.rolname as granted_role, member.rolname as member
  from pg_auth_members m
  join pg_roles granted on granted.oid = m.roleid
  join pg_roles member on member.oid = m.member
 where member.rolname = 'nexus_app';

\echo ==== 3. Persistent defaults for any app.* setting (expected: no row)
-- ALTER ROLE ... SET or ALTER DATABASE ... SET would give every new session a tenant before any
-- transaction binds one, which defeats the transaction-local scope the application relies on.
select coalesce(d.datname, '(all databases)') as database,
       coalesce(r.rolname, '(all roles)') as role,
       s.setconfig
  from pg_db_role_setting s
  left join pg_database d on d.oid = s.setdatabase
  left join pg_roles r on r.oid = s.setrole
 where exists (select 1 from unnest(s.setconfig) as c(entry) where c.entry like 'app.%');

\echo ==== 4. Tables with a tenant_id column that are not fully protected (expected: no row)
-- Fully protected means row security enabled AND forced AND at least one policy. Without FORCE
-- the table owner bypasses the policies; with no policy at all nobody but the owner sees rows,
-- which usually means the table was created outside the standard changeset pattern.
select n.nspname as schema, c.relname as table_name, pg_get_userbyid(c.relowner) as owner,
       c.relrowsecurity as rls_enabled, c.relforcerowsecurity as rls_forced,
       (select count(*) from pg_policy p where p.polrelid = c.oid) as policies
  from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
  join pg_attribute a on a.attrelid = c.oid and a.attname = 'tenant_id' and not a.attisdropped
 where c.relkind in ('r', 'p')
   and n.nspname not in ('pg_catalog', 'information_schema')
   and (not c.relrowsecurity
        or not c.relforcerowsecurity
        or not exists (select 1 from pg_policy p where p.polrelid = c.oid));

\echo ==== 5. Every policy, to be read by a person
-- Look for: a policy for nexus_app whose predicate is not the tenant comparison, a second
-- permissive policy on the same table (permissive policies are combined with OR), or a policy
-- granted to PUBLIC (shown as an empty role list).
select c.relname as table_name, p.polname as policy, p.polpermissive as permissive,
       p.polcmd as command,
       array(select rolname from pg_roles where oid = any (p.polroles) order by 1) as roles,
       pg_get_expr(p.polqual, p.polrelid) as using_expression,
       pg_get_expr(p.polwithcheck, p.polrelid) as check_expression
  from pg_policy p
  join pg_class c on c.oid = p.polrelid
 order by 1, 2;

\echo ==== 6. Objects owned by the runtime role (expected: no row)
-- An owner is not subject to policies unless FORCE is set, and can drop them.
select n.nspname as schema, c.relname as object, c.relkind as kind
  from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
 where c.relowner = 'nexus_app'::regrole;

\echo ==== 7. Sessions of the runtime role
-- Informational. A transaction that stays open for long keeps its tenant bound for that long and
-- holds a pooled connection; it is a symptom worth explaining, not a leak in itself.
select pid, state, xact_start, now() - xact_start as transaction_age,
       left(query, 60) as last_statement
  from pg_stat_activity
 where usename = 'nexus_app'
 order by xact_start nulls last;
