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

--changeset nexus:organizations-membership-lookup-reads
--comment: What the membership lookup reads, column by column, for the lookup role only (ADR-013, ISO-03). Declared in ApprovedLookupAccess.APPLICATION.

-- The lookup role reads only these columns, through read-only policies that do not narrow rows:
-- the function's WHERE clause is the restriction, and it only ever runs inside the function.
-- Column grants bound what a defect in a function could reveal: no organization name or slug, no
-- creation time, no other identity column. identities (id, issuer, subject) is already granted.
grant select (tenant_id, identity_id, role, status) on public.memberships to nexus_lookup;
create policy memberships_lookup_read on public.memberships
  for select to nexus_lookup
  using (true);

grant select (id, status) on public.tenants to nexus_lookup;
create policy tenants_lookup_read on public.tenants
  for select to nexus_lookup
  using (true);

--changeset nexus:organizations-lookup-memberships-of-principal splitStatements:true
--comment: Production membership lookup (ADR-013, alternative A2): the active memberships of one authenticated principal, before any tenant context exists. Completes the pending criterion of ISO-03.

-- Contract: for exactly this (issuer, subject), one row per ACTIVE membership with the
-- organization, the role and the organization's status; nothing for an unknown principal, a
-- principal without memberships or a revoked membership. Equality only (no pattern), STRICT,
-- ordered, three columns out. The organization's status is returned, not filtered, because the
-- caller answers a suspended organization differently from a missing membership (GOV-15).
--
-- Trust boundary: the arguments must be the issuer and subject of a token the application has
-- already validated (signature, issuer, audience, expiry). The function cannot check that: it only
-- guarantees that one principal never learns about another. The tenant resolver (ISO-06) is the
-- only intended caller, and its tests prove where the arguments come from.
create function lookup.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select m.tenant_id, m.role, t.status
    from public.identities i
    join public.memberships m on m.identity_id = i.id
    join public.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
     and m.status = 'ACTIVE'
   order by m.tenant_id
$$;

-- The recipe of ADR-013, in this order, in this one transaction: nothing for PUBLIC, EXECUTE for
-- the runtime role while the migration role still owns the function, then the transfer to
-- nexus_lookup under a CREATE grant that never outlives this transaction.
revoke all on function lookup.memberships_of_principal(text, text) from public;
grant execute on function lookup.memberships_of_principal(text, text) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.memberships_of_principal(text, text) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
