\ir shared/constants.inc.sql
\echo ==== E5 alternative D: no definer function; an extra permissive policy keyed on the authenticated principal
\c nexus nexus_migrator
select current_user, session_user;
begin;
-- Agora a própria role de runtime tem de ler identities.
grant select (id, issuer, subject) on public.identities to nexus_app;
create policy identities_self_by_principal on public.identities
  for select
  to nexus_app
  using (issuer = nullif(current_setting('app.principal_issuer', true), '')
         and subject = nullif(current_setting('app.principal_subject', true), ''));
create policy memberships_of_principal on public.memberships
  for select
  to nexus_app
  using (identity_id in (select i.id
                           from public.identities i
                          where i.issuer = nullif(current_setting('app.principal_issuer', true), '')
                            and i.subject = nullif(current_setting('app.principal_subject', true), '')));
create policy tenants_of_principal on public.tenants
  for select
  to nexus_app
  using (id in (select m.tenant_id
                  from public.memberships m
                  join public.identities i on i.id = m.identity_id
                 where i.issuer = nullif(current_setting('app.principal_issuer', true), '')
                   and i.subject = nullif(current_setting('app.principal_subject', true), '')));
commit;
select tablename, policyname, permissive, roles, cmd from pg_policies where schemaname = 'public' and 'nexus_app' = any (roles) order by tablename, policyname;

\echo ---- D without any setting: still fail-closed
\c nexus nexus_app
select current_user, session_user;
select (select count(*) from public.memberships) as memberships, (select count(*) from public.tenants) as tenants,
       (select count(*) from public.identities) as identities;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] D: no setting, no membership visible

\echo ---- D as a bootstrap lookup: principal set, no tenant context
begin;
select set_config('app.principal_issuer', :'issuer', true), set_config('app.principal_subject', :'subject_1', true);
select m.tenant_id, m.role, m.status as membership_status, t.status as tenant_status
  from public.memberships m join public.tenants t on t.id = m.tenant_id
 order by m.tenant_id;
select count(*) = 2 as ok from public.memberships \gset
\echo CHECK [:ok] D: with the principal of identity 1 the two memberships of identity 1 are visible
commit;

\echo ---- D side effect: an ordinary tenant-scoped transaction (tenant A) that also carries the principal settings
begin;
select set_config('app.tenant_id', :'tenant_a', true);
select set_config('app.principal_issuer', :'issuer', true), set_config('app.principal_subject', :'subject_1', true);
-- "membros da organização atual": a organização A tem exatamente uma membership
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select count(*) as members_counted_for_tenant_a from public.memberships;
select count(*) filter (where tenant_id = :'tenant_b'::uuid) = 1 as ok from public.memberships \gset
\echo CHECK [:ok] D: a row of tenant B is returned inside a transaction scoped to tenant A (permissive policies are OR-ed)
select id, slug, status from public.tenants order by slug;
select count(*) = 2 as ok from public.tenants \gset
\echo CHECK [:ok] D: the tenant-scoped transaction also sees the organization row of tenant B
-- As escritas continuam contidas: as políticas a mais são FOR SELECT, e a da organização ainda rege
-- o UPDATE.
update public.memberships set role = 'OWNER' where tenant_id = :'tenant_b'::uuid;
rollback;

\echo ---- D trust: the settings are plain session variables, the runtime (or an injected statement) can name any principal
begin;
select set_config('app.principal_issuer', :'issuer', true), set_config('app.principal_subject', :'subject_2', true);
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select id, issuer, subject from public.identities;
commit;
begin;
select set_config('app.principal_issuer', '%', true), set_config('app.principal_subject', '%', true);
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] D: wildcard characters in the settings match nothing (plain equality)
commit;

\echo ---- D repaired: the principal branch is valid only while NO tenant is bound (branches made mutually exclusive)
\c nexus nexus_migrator
select current_user, session_user;
begin;
alter policy memberships_of_principal on public.memberships
  using (nullif(current_setting('app.tenant_id', true), '') is null
         and identity_id in (select i.id
                               from public.identities i
                              where i.issuer = nullif(current_setting('app.principal_issuer', true), '')
                                and i.subject = nullif(current_setting('app.principal_subject', true), '')));
alter policy tenants_of_principal on public.tenants
  using (nullif(current_setting('app.tenant_id', true), '') is null
         and id in (select m.tenant_id
                      from public.memberships m
                      join public.identities i on i.id = m.identity_id
                     where i.issuer = nullif(current_setting('app.principal_issuer', true), '')
                       and i.subject = nullif(current_setting('app.principal_subject', true), '')));
commit;
\c nexus nexus_app
select current_user, session_user;
begin;
select set_config('app.tenant_id', :'tenant_a', true);
select set_config('app.principal_issuer', :'issuer', true), set_config('app.principal_subject', :'subject_1', true);
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select count(*) = 1 and bool_and(tenant_id = :'tenant_a'::uuid) as ok from public.memberships \gset
\echo CHECK [:ok] D repaired: the tenant-scoped transaction sees tenant A only
commit;
begin;
select set_config('app.principal_issuer', :'issuer', true), set_config('app.principal_subject', :'subject_1', true);
select count(*) = 2 as ok from public.memberships \gset
\echo CHECK [:ok] D repaired: the bootstrap lookup still sees the two memberships of identity 1
commit;
select tablename, policyname, cmd, qual from pg_policies where schemaname = 'public' and 'nexus_app' = any (roles) order by tablename, policyname;

\echo ---- D cleanup
\c nexus nexus_migrator
select current_user, session_user;
drop policy memberships_of_principal on public.memberships;
drop policy tenants_of_principal on public.tenants;
drop policy identities_self_by_principal on public.identities;
revoke select (id, issuer, subject) on public.identities from nexus_app;
select tablename, policyname, roles, cmd from pg_policies where schemaname = 'public' order by tablename, policyname;
select count(*) = 2 as ok from pg_policies where schemaname = 'public' and 'nexus_app' = any (roles) \gset
\echo CHECK [:ok] only the two tenant-isolation policies remain for nexus_app
select (not has_table_privilege('nexus_app', 'public.identities', 'SELECT')
        and not has_any_column_privilege('nexus_app', 'public.identities', 'SELECT')) as ok \gset
\echo CHECK [:ok] nexus_app has no SELECT on identities again
