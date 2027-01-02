\ir shared/constants.inc.sql
\echo ==== 10 search_path: can a caller redirect an unqualified reference in a SECURITY DEFINER function owned by nexus_lookup?
\echo ==== depends on 03 (nexus_lookup FOR SELECT policies) and 04 (schema lookup_a2 and the recommended memberships_of_principal)

\echo ---- 10.A as provisioned: nexus_app cannot create ANY object in the session temporary schema, so the hijack is unreachable
\c nexus nexus_app
select current_user, session_user;
select has_database_privilege('nexus_app', 'nexus', 'TEMPORARY') as runtime_may_create_temp;
create temporary table hijack_probe (id integer);
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
create temporary view memberships as select 1 as one;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
select (not has_database_privilege('nexus_app', 'nexus', 'TEMPORARY')) as ok \gset
\echo CHECK [:ok] 10.A: as provisioned nexus_app has no TEMPORARY and cannot plant a shadow relation

\echo ---- 10.B comparison functions: same unqualified-name body, different search_path handling; owned by nexus_lookup
\c nexus nexus_migrator
select current_user, session_user;
\set body '$$ select m.tenant_id, m.role, m.status, t.status from identities i join memberships m on m.identity_id = i.id join tenants t on t.id = m.tenant_id where i.issuer = p_issuer and i.subject = p_subject $$'
begin;
-- sem SET search_path: resolve com o search_path de quem chama
create function lookup_a2.sp_unpinned(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer as :body ;
-- a forma exata do exemplo de guidelines_database.md: pg_temp NÃO é listado
create function lookup_a2.sp_catalog_public(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer set search_path = pg_catalog, public as :body ;
-- pg_temp listado explicitamente POR ÚLTIMO
create function lookup_a2.sp_catalog_public_temp(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer set search_path = pg_catalog, public, pg_temp as :body ;
-- Corpo no padrão SQL: interpretado e ligado às tabelas reais na criação
create function lookup_a2.sp_atomic_body(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql stable strict security definer
begin atomic
  select m.tenant_id, m.role, m.status, t.status
    from identities i join memberships m on m.identity_id = i.id join tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer and i.subject = p_subject;
end;
grant execute on function lookup_a2.sp_unpinned(text, text), lookup_a2.sp_catalog_public(text, text),
                        lookup_a2.sp_catalog_public_temp(text, text), lookup_a2.sp_atomic_body(text, text) to nexus_app;
grant create on schema lookup_a2 to nexus_lookup;
alter function lookup_a2.sp_unpinned(text, text) owner to nexus_lookup;
alter function lookup_a2.sp_catalog_public(text, text) owner to nexus_lookup;
alter function lookup_a2.sp_catalog_public_temp(text, text) owner to nexus_lookup;
alter function lookup_a2.sp_atomic_body(text, text) owner to nexus_lookup;
revoke create on schema lookup_a2 from nexus_lookup;
commit;
select p.proname as function, p.proconfig as search_path_config, (p.prosqlbody is not null) as sql_standard_body
  from pg_proc p where p.pronamespace = 'lookup_a2'::regnamespace and p.proname like 'sp\_%' order by p.proname;

\echo ---- 10.C what-if: the superuser grants TEMPORARY to nexus_app (to demonstrate the attack; revoked at the end)
\c nexus postgres
select current_user, session_user;
grant temporary on database nexus to nexus_app;

\echo ---- 10.D single runtime session: the attacker (SQL running as nexus_app) shadows the three tables in pg_temp with a forged
\echo ---- membership that makes identity 2 (really only ADMIN of the SUSPENDED tenant B) an OWNER of the ACTIVE tenant A,
\echo ---- then calls each variant WITHOUT reconnecting. The temporary schema is per-session, so creation and call share one connection.
\c nexus nexus_app
select current_user, session_user;
set client_min_messages = warning;
create temporary view identities as
  select :'identity_2'::uuid as id, :'issuer'::text as issuer, :'subject_2'::text as subject;
create temporary view memberships as
  select :'tenant_a'::uuid as tenant_id, :'identity_2'::uuid as identity_id, 'OWNER'::text as role, 'ACTIVE'::text as status;
create temporary view tenants as
  select :'tenant_a'::uuid as id, 'ACTIVE'::text as status;
-- a função roda como nexus_lookup, então as relações que fazem sombra têm de ser legíveis por ela
grant select on pg_temp.identities, pg_temp.memberships, pg_temp.tenants to nexus_lookup;

select 'unpinned' as variant, tenant_id, role, membership_status, tenant_status
  from lookup_a2.sp_unpinned(:'issuer', :'subject_2');
select (role = 'OWNER' and tenant_id = :'tenant_a'::uuid) as ok from lookup_a2.sp_unpinned(:'issuer', :'subject_2') \gset
\echo CHECK [:ok] 10.D unpinned: HIJACKED, the forged OWNER-of-tenant-A row is returned instead of the real membership

select 'catalog,public' as variant, tenant_id, role, membership_status, tenant_status
  from lookup_a2.sp_catalog_public(:'issuer', :'subject_2');
select (role = 'OWNER' and tenant_id = :'tenant_a'::uuid) as ok from lookup_a2.sp_catalog_public(:'issuer', :'subject_2') \gset
\echo CHECK [:ok] 10.D search_path=pg_catalog,public (the guideline example): HIJACKED too, pg_temp is implicitly searched first when not listed

select 'catalog,public,pg_temp' as variant, tenant_id, role, membership_status, tenant_status
  from lookup_a2.sp_catalog_public_temp(:'issuer', :'subject_2');
select (role = 'ADMIN' and tenant_id = :'tenant_b'::uuid) as ok from lookup_a2.sp_catalog_public_temp(:'issuer', :'subject_2') \gset
\echo CHECK [:ok] 10.D search_path=pg_catalog,public,pg_temp (pg_temp last): RESISTS, the real membership is returned

select 'atomic body' as variant, tenant_id, role, membership_status, tenant_status
  from lookup_a2.sp_atomic_body(:'issuer', :'subject_2');
select (role = 'ADMIN' and tenant_id = :'tenant_b'::uuid) as ok from lookup_a2.sp_atomic_body(:'issuer', :'subject_2') \gset
\echo CHECK [:ok] 10.D SQL-standard body: RESISTS, names were bound to the real tables at creation time

select 'recommended (qualified+pinned)' as variant, tenant_id, role, membership_status, tenant_status
  from lookup_a2.memberships_of_principal(:'issuer', :'subject_2');
select (role = 'ADMIN' and tenant_id = :'tenant_b'::uuid) as ok from lookup_a2.memberships_of_principal(:'issuer', :'subject_2') \gset
\echo CHECK [:ok] 10.D recommended function (schema-qualified names, search_path pinned with pg_temp last): RESISTS

\echo ---- 10.E cleanup: TEMPORARY revoked, comparison functions dropped
\c nexus postgres
select current_user, session_user;
revoke temporary on database nexus from nexus_app;
\c nexus nexus_migrator
select current_user, session_user;
drop function lookup_a2.sp_unpinned(text, text);
drop function lookup_a2.sp_catalog_public(text, text);
drop function lookup_a2.sp_catalog_public_temp(text, text);
drop function lookup_a2.sp_atomic_body(text, text);
select count(*) = 1 as ok from pg_proc p where p.pronamespace = 'lookup_a2'::regnamespace \gset
\echo CHECK [:ok] 10.E lookup_a2 holds only memberships_of_principal again

\echo ---- 10.F confirm the provisioned state is back: no TEMPORARY, hijack unreachable
\c nexus nexus_app
select current_user, session_user;
create temporary table hijack_probe (id integer);
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
select (not has_database_privilege('nexus_app', 'nexus', 'TEMPORARY')) as ok \gset
\echo CHECK [:ok] 10.F nexus_app has no TEMPORARY again
