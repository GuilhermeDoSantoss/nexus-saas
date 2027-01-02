\ir shared/constants.inc.sql
\echo ==== 01 throwaway model, created by nexus_migrator as a migration would
\c nexus nexus_migrator
select current_user, session_user;

begin;

-- Cadastro de organizações. A chave primária dele É o identificador da organização.
create table public.tenants (
  id     uuid primary key,
  slug   text not null unique check (slug <> ''),
  status text not null check (status in ('ACTIVE', 'SUSPENDED'))
);

-- Identidade global (sem tenant_id): uma linha por (issuer, subject) do provedor de identidade.
create table public.identities (
  id      uuid primary key,
  issuer  text not null check (issuer <> ''),
  subject text not null check (subject <> ''),
  unique (issuer, subject)
);

create table public.memberships (
  tenant_id   uuid not null references public.tenants (id),
  identity_id uuid not null references public.identities (id),
  role        text not null check (role in ('OWNER', 'ADMIN', 'MEMBER')),
  status      text not null check (status in ('ACTIVE', 'SUSPENDED')),
  primary key (tenant_id, identity_id)
);
-- Atende a pergunta "as memberships de uma identidade" e a foreign key para identities.
create index memberships_identity_id_idx on public.memberships (identity_id);

-- memberships: restrita à organização, ENABLE + FORCE, a política normativa da organização.
alter table public.memberships enable row level security;
alter table public.memberships force row level security;
create policy memberships_tenant_isolation on public.memberships
  for all
  to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- tenants: também ENABLE + FORCE. Sem isso, uma role de runtime com SELECT na tabela listaria toda
-- organização cliente (slug e situação) sem contexto de organização.
alter table public.tenants enable row level security;
alter table public.tenants force row level security;
create policy tenants_tenant_isolation on public.tenants
  for all
  to nexus_app
  using      (id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- identities: tabela global, ENABLE + FORCE e NENHUMA política e NENHUMA concessão para nexus_app
-- neste modelo. Ela guarda os pares (issuer, subject), que são exatamente os argumentos da
-- consulta: uma role de runtime que os listasse enumeraria toda membership pela consulta
-- (demonstrado em 14).
alter table public.identities enable row level security;
alter table public.identities force row level security;

-- Concessões mínimas de runtime.
grant select, insert, update, delete on public.memberships to nexus_app;
grant select on public.tenants to nexus_app;

commit;

\echo ---- the owner is subject to FORCE ROW LEVEL SECURITY and no policy applies to it: it cannot seed
insert into public.tenants (id, slug, status) values (:'tenant_a', 'tenant-a', 'ACTIVE');
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE
select count(*) as tenants_visible_to_owner from public.tenants;

\echo ---- seed inserted by the superuser (bypasses RLS); stands in for data written by the application over time
\c nexus postgres
select current_user, session_user;
insert into public.tenants (id, slug, status) values
  (:'tenant_a', 'tenant-a', 'ACTIVE'),
  (:'tenant_b', 'tenant-b', 'SUSPENDED');
insert into public.identities (id, issuer, subject) values
  (:'identity_1', :'issuer', :'subject_1'),
  (:'identity_2', :'issuer', :'subject_2');
insert into public.memberships (tenant_id, identity_id, role, status) values
  (:'tenant_a', :'identity_1', 'OWNER',  'ACTIVE'),
  (:'tenant_b', :'identity_1', 'MEMBER', 'SUSPENDED'),
  (:'tenant_b', :'identity_2', 'ADMIN',  'ACTIVE');
select m.tenant_id, t.slug, t.status as tenant_status, i.subject, m.role, m.status as membership_status
  from public.memberships m
  join public.tenants t on t.id = m.tenant_id
  join public.identities i on i.id = m.identity_id
 order by t.slug, i.subject;

\echo ---- catalog: RLS flags, policies and privileges of the model
select c.relname as table, pg_get_userbyid(c.relowner) as owner, c.relrowsecurity as rls_enabled, c.relforcerowsecurity as rls_forced
  from pg_class c
 where c.relnamespace = 'public'::regnamespace and c.relkind = 'r'
 order by c.relname;
select tablename, policyname, permissive, roles, cmd, qual, with_check
  from pg_policies
 where schemaname = 'public'
 order by tablename, policyname;
select grantee, table_name, string_agg(privilege_type, ', ' order by privilege_type) as table_privileges
  from information_schema.role_table_grants
 where table_schema = 'public' and grantee like 'nexus%' and grantee <> 'nexus_migrator'
 group by grantee, table_name
 order by grantee, table_name;

\echo ---- tenant isolation of the model as seen by the runtime role
\c nexus nexus_app
select current_user, session_user;
select count(*) as memberships_without_context from public.memberships;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] nexus_app sees no membership without tenant context
select count(*) = 0 as ok from public.tenants \gset
\echo CHECK [:ok] nexus_app sees no tenant without tenant context
select count(*) from public.identities;
\echo CHECK-SQLSTATE expected=42501 observed=:SQLSTATE

begin;
select set_config('app.tenant_id', :'tenant_a', true);
select tenant_id, identity_id, role, status from public.memberships order by tenant_id, identity_id;
select bool_and(tenant_id = :'tenant_a'::uuid) and count(*) = 1 as ok from public.memberships \gset
\echo CHECK [:ok] with app.tenant_id = tenant A only the membership of tenant A is visible
select id, slug, status from public.tenants;
commit;

begin;
select set_config('app.tenant_id', :'tenant_b', true);
select count(*) = 2 and bool_and(tenant_id = :'tenant_b'::uuid) as ok from public.memberships \gset
\echo CHECK [:ok] with app.tenant_id = tenant B only the two memberships of tenant B are visible
commit;

-- Depois de um set_config local da transação, a sessão mantém um texto vazio, não NULL: ainda zero
-- linhas.
select current_setting('app.tenant_id', true) = '' as setting_is_empty_string_after_commit;
select count(*) = 0 as ok from public.memberships \gset
\echo CHECK [:ok] the connection sees nothing again after the tenant-scoped transaction ended

begin;
select set_config('app.tenant_id', 'not-a-uuid', true);
select count(*) from public.memberships;
\echo CHECK-SQLSTATE expected=22P02 observed=:SQLSTATE
rollback;
