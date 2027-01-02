\ir shared/constants.inc.sql
\echo ==== E6 alternative E: SET LOCAL ROLE nexus_lookup issued by the runtime role
\c nexus nexus_app
select current_user, session_user;
begin;
set local role nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
rollback;

\echo ---- what it requires: nexus_app must be a member of nexus_lookup WITH SET TRUE (forbidden by ADR-002; granted here by the superuser and revoked below)
\c nexus postgres
select current_user, session_user;
grant nexus_lookup to nexus_app with inherit false, set true;
select r.rolname as role, m.rolname as member, a.admin_option, a.inherit_option, a.set_option
  from pg_auth_members a join pg_roles r on r.oid = a.roleid join pg_roles m on m.oid = a.member
 where m.rolname = 'nexus_app';

\c nexus nexus_app
select current_user, session_user;
-- INHERIT FALSE: nada muda até a role ser assumida.
select count(*) as memberships_before_set_role from public.memberships;
begin;
set local role nexus_lookup;
\echo CHECK-SQLSTATE expected=00000 observed=:SQLSTATE
select current_user, session_user;
-- Não é a consulta estreita: QUALQUER comando roda com o acesso de leitura de nexus_lookup.
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select id, issuer, subject from public.identities order by subject;
select id, status from public.tenants order by id;
select count(*) = 3 as ok from public.memberships \gset
\echo CHECK [:ok] E: after SET LOCAL ROLE the runtime session lists every membership of every tenant
select count(*) = 2 as ok from public.identities \gset
\echo CHECK [:ok] E: and every (issuer, subject) pair of the identity directory
commit;
select current_user, session_user;

\echo ---- variant: GRANT with its default options (INHERIT TRUE for a role with rolinherit) needs no SET ROLE at all
\c nexus postgres
select current_user, session_user;
revoke nexus_lookup from nexus_app;
grant nexus_lookup to nexus_app;
select r.rolname as role, m.rolname as member, a.admin_option, a.inherit_option, a.set_option
  from pg_auth_members a join pg_roles r on r.oid = a.roleid join pg_roles m on m.oid = a.member
 where m.rolname = 'nexus_app';
\c nexus nexus_app
select current_user, session_user;
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select count(*) = 3 as ok from public.memberships \gset
\echo CHECK [:ok] E with INHERIT: plain queries of nexus_app, with no tenant context and no SET ROLE, return every membership

\echo ---- E cleanup: membership removed
\c nexus postgres
select current_user, session_user;
revoke nexus_lookup from nexus_app;
\c nexus nexus_app
select current_user, session_user;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] nexus_app sees no membership without tenant context again
set role nexus_lookup;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
\c nexus postgres
select count(*) = 0 as ok
  from pg_auth_members a join pg_roles m on m.oid = a.member
 where m.rolname = 'nexus_app' \gset
\echo CHECK [:ok] nexus_app is not a member of any role
