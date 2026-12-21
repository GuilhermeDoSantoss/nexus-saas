--liquibase formatted sql

-- Test fixture, never part of the application changelog. A minimal stand-in for the tables the
-- membership lookup will read once they exist (identities: IAM-04; tenants: ORG-01; memberships:
-- ORG-02), with the columns, keys and statuses of docs/architecture/data/relational-model.md and
-- state-machines.md. Applied by Liquibase as the migration role, exactly as a real changeset.

--changeset nexus-fixture:membership-lookup-model
set search_path = fixture_membership_lookup;

-- The lookup role reads these tables from inside the lookup functions; like public in the
-- application schema baseline, it may resolve names here but create nothing.
grant usage on schema fixture_membership_lookup to nexus_lookup;

-- Global identity: one row per (issuer, subject) of the identity provider.
create table identities (
  id      uuid primary key,
  issuer  text not null check (issuer <> ''),
  subject text not null check (subject <> ''),
  unique (issuer, subject)
);

-- The organization registry. Its primary key is the tenant id.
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
-- Serves "memberships of one identity": the lookup's join from identities to memberships.
create index memberships_identity_id_idx on memberships (identity_id);

-- Every table under ENABLE + FORCE. The runtime role gets the canonical tenant policy on
-- memberships and nothing at all on identities and tenants here: their runtime policies belong to
-- ISO-04 and ORG-01. Without a tenant context it reads no row of any of the three.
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

-- The lookup role reads exactly the columns the membership lookup needs, nothing else (no slug,
-- no write), through read-only policies. Grants alone would show nothing: under FORCE a role with
-- no applicable policy sees no row. The policies do not filter rows because the function does.
grant select (id, issuer, subject) on identities to nexus_lookup;
grant select (id, status) on tenants to nexus_lookup;
grant select (tenant_id, identity_id, role, status) on memberships to nexus_lookup;
create policy identities_lookup_read on identities for select to nexus_lookup using (true);
create policy tenants_lookup_read on tenants for select to nexus_lookup using (true);
create policy memberships_lookup_read on memberships for select to nexus_lookup using (true);
