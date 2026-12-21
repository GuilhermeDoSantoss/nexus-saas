--liquibase formatted sql

--changeset nexus:organizations-memberships-table
--comment: Membership persistence of ORG-06: one row per (organization, identity), tenant-scoped with the canonical policy. Checked by TenantIsolationCatalog like every tenant-scoped table.

-- What a row is: identity X belongs to organization Y with role Z. One person in three
-- organizations is one identity and three rows here, each with its own role and status. The
-- primary key is the pair itself (Blueprint): a surrogate identifier would allow two links for the
-- same person in the same organization unless another constraint forbade it.
--
-- Why these columns: the approved relational model. created_at and revoked_at are the database's,
-- so a caller can neither backdate a membership nor hide when it ended. No e-mail, no name, no
-- permission: personal data lives nowhere here, and what a role may do is the permission matrix.
create table public.memberships (
  tenant_id   uuid        not null,
  identity_id uuid        not null,
  role        text        not null,
  status      text        not null default 'ACTIVE',
  created_at  timestamptz not null default now(),
  revoked_at  timestamptz,
  -- Leads with tenant_id (ISO-02 baseline): every statement of the application is tenant-scoped,
  -- and the same index serves "the members of this organization" and "this person here".
  constraint memberships_pkey primary key (tenant_id, identity_id),
  -- The organization the membership belongs to. tenants has no tenant_id: its own id is the tenant,
  -- so this key pairs the tenant with itself and can never point across organizations.
  constraint memberships_tenant_fkey foreign key (tenant_id) references public.tenants (id),
  -- The person. Global, so no tenant column to pair with; the identity must exist.
  constraint memberships_identity_fkey foreign key (identity_id) references public.identities (id),
  constraint memberships_role_valid
    check (role in ('OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER')),
  constraint memberships_status_valid check (status in ('ACTIVE', 'REVOKED')),
  -- A revoked membership says when it ended; an active one has not ended.
  constraint memberships_revocation_consistent
    check ((status = 'REVOKED') = (revoked_at is not null)),
  constraint memberships_revoked_after_created
    check (revoked_at is null or revoked_at >= created_at)
);

-- "The organizations of this person": what the membership lookup asks before any tenant is
-- chosen, and what keeps the identity foreign key cheap to check. The primary key cannot serve it
-- because it leads with tenant_id. Not partial on status: revoked rows are read by the same key.
create index memberships_identity_id_idx on public.memberships (identity_id);

-- The ISO-02 baseline, exactly: ENABLE + FORCE, one canonical policy for the runtime role in USING
-- and WITH CHECK, nothing for PUBLIC.
alter table public.memberships enable row level security;
alter table public.memberships force row level security;

create policy memberships_tenant_isolation on public.memberships
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Runtime role: read the memberships of the bound organization and grant new ones. INSERT is
-- limited to the three columns the application supplies, so status and times start from their
-- defaults (a new membership is always ACTIVE). No UPDATE and no DELETE: revocation and role
-- changes arrive with member administration (ACC-02), each with the privilege it needs.
grant select on public.memberships to nexus_app;
grant insert (tenant_id, identity_id, role) on public.memberships to nexus_app;
