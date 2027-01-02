--liquibase formatted sql

-- Exemplo de teste, nunca parte do changelog da aplicação. Substituto mínimo das tabelas que a
-- consulta de memberships lê (identities: IAM-04; tenants: ORG-01; memberships: ORG-06), com as
-- colunas, chaves e situações de docs/architecture/data/relational-model.md e de state-machines.md.
-- Aplicado pelo Liquibase como a role de migrations, exatamente como um changeset real.

--changeset nexus-fixture:membership-lookup-model
set search_path = fixture_membership_lookup;

-- A role de consulta lê estas tabelas de dentro das funções de consulta; como em public na base do
-- schema da aplicação, ela pode resolver nomes aqui, mas não criar nada.
grant usage on schema fixture_membership_lookup to nexus_lookup;

-- Identidade global: uma linha por (issuer, subject) do provedor de identidade.
create table identities (
  id      uuid primary key,
  issuer  text not null check (issuer <> ''),
  subject text not null check (subject <> ''),
  unique (issuer, subject)
);

-- O cadastro de organizações. A chave primária dele é o identificador da organização.
create table tenants (
  id     uuid primary key,
  slug   text not null unique check (slug <> ''),
  status text not null check (status in ('ACTIVE', 'SUSPENDED'))
);

create table memberships (
  tenant_id   uuid not null references tenants (id),
  identity_id uuid not null references identities (id),
  role        text not null check (role in ('OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER')),
  status      text not null check (status in ('ACTIVE', 'REVOKED')),
  primary key (tenant_id, identity_id)
);
-- Atende a pergunta "as memberships de uma identidade": a ligação que a consulta faz de identities
-- para memberships.
create index memberships_identity_id_idx on memberships (identity_id);

-- Toda tabela sob ENABLE + FORCE. A role de runtime recebe a política canônica da organização em
-- memberships e nada em identities e tenants aqui: as políticas de runtime dessas duas são assunto
-- de ISO-04 e ORG-01. Sem um contexto de organização, ela não lê linha de nenhuma das três.
alter table identities enable row level security;
alter table identities force row level security;
alter table tenants enable row level security;
alter table tenants force row level security;
alter table memberships enable row level security;
alter table memberships force row level security;
create policy memberships_tenant_isolation on memberships for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
grant select, insert, update, delete on memberships to nexus_app;

-- A role de consulta lê exatamente as colunas de que a consulta de memberships precisa, nada mais
-- (sem slug, sem escrita), por políticas só de leitura. Concessões sozinhas não mostrariam nada:
-- sob FORCE, uma role sem política aplicável não vê linha nenhuma. As políticas não filtram linhas
-- porque quem filtra é a função.
grant select (id, issuer, subject) on identities to nexus_lookup;
grant select (id, status) on tenants to nexus_lookup;
grant select (tenant_id, identity_id, role, status) on memberships to nexus_lookup;
create policy identities_lookup_read on identities for select to nexus_lookup using (true);
create policy tenants_lookup_read on tenants for select to nexus_lookup using (true);
create policy memberships_lookup_read on memberships for select to nexus_lookup using (true);
