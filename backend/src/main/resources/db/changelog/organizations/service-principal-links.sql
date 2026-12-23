--liquibase formatted sql

--changeset nexus:organizations-service-principal-links-table
--comment: Links between a service principal and the one organization it acts for (IAM-05, ADR-016). Written only by the operator through the runbook; the runtime role has no privilege on it.

-- A service principal is an OAuth client authenticated with the Client Credentials grant; it is
-- identified exactly as a person is, by the issuer and subject of its validated token (the subject
-- of a Keycloak client credentials token is the client's service account). It is not an identity
-- and not a member: it has no role, appears in no member list and is never audited as a person.
--
-- Cardinality (BP-SEC-06, "service principal vinculado a um tenant"): at most one ACTIVE link per
-- principal, enforced by service_principal_links_one_active. A principal that must act for two
-- organizations needs two clients. Revoked links stay as history; relinking the same principal to
-- the same organization reactivates its row.
--
-- The tenant comes from the route and is checked against this table; a claim in the token is never
-- read. No secret is stored: the client secret stays in the identity provider.
create table public.service_principal_links (
  tenant_id  uuid        not null,
  issuer     text        not null,
  subject    text        not null,
  status     text        not null default 'ACTIVE',
  created_at timestamptz not null default now(),
  revoked_at timestamptz,
  constraint service_principal_links_pkey primary key (tenant_id, issuer, subject),
  constraint service_principal_links_tenant_fkey
    foreign key (tenant_id) references public.tenants (id),
  constraint service_principal_links_issuer_valid
    check (char_length(issuer) between 1 and 512 and issuer !~ '[[:space:][:cntrl:]]'),
  constraint service_principal_links_subject_valid
    check (char_length(subject) between 1 and 255 and subject !~ '[[:space:][:cntrl:]]'),
  constraint service_principal_links_status_valid check (status in ('ACTIVE', 'REVOKED')),
  -- Only a revoked link says when it ended.
  constraint service_principal_links_revocation_consistent
    check ((status = 'REVOKED') = (revoked_at is not null))
);

-- One organization per service principal: the decision of ADR-016 lives here, not in the code.
create unique index service_principal_links_one_active
  on public.service_principal_links (issuer, subject) where status = 'ACTIVE';

alter table public.service_principal_links enable row level security;
alter table public.service_principal_links force row level security;

-- The canonical policy every tenant-scoped table carries (ISO-02). The runtime role receives no
-- privilege on the table, so the policy grants nothing today; it bounds any future read of an
-- organization's own links to that organization.
create policy service_principal_links_tenant_isolation on public.service_principal_links
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

--changeset nexus:organizations-service-principal-links-lookup-reads
--comment: What the service principal lookup reads, column by column, for the lookup role only (ADR-013). Declared in ApprovedLookupAccess.APPLICATION.

-- tenants (id, status) is already granted to the lookup role by the membership lookup.
grant select (tenant_id, issuer, subject, status) on public.service_principal_links to nexus_lookup;
create policy service_principal_links_lookup_read on public.service_principal_links
  for select to nexus_lookup
  using (true);

--changeset nexus:organizations-lookup-service-principal-link splitStatements:true
--comment: Restricted lookup of the link between one service principal and one requested organization, before any tenant context exists (IAM-05, ADR-013).

-- Contract: for exactly this (issuer, subject) and this organization, one row with the
-- organization's status if the link is ACTIVE; nothing otherwise. It answers only about the
-- organization asked for, so a principal never learns which organization it is linked to by
-- probing: every other organization looks the same as one that does not exist. The status is
-- returned, not filtered, so a suspended organization is answered as suspended (GOV-15).
--
-- Trust boundary: the arguments must be the issuer and subject of a token the application has
-- already validated, and the organization of the route. The function cannot check that; the
-- integration access resolver is the only intended caller.
create function lookup.service_principal_link(p_issuer text, p_subject text, p_tenant uuid)
  returns table (tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select t.status
    from public.service_principal_links l
    join public.tenants t on t.id = l.tenant_id
   where l.issuer = p_issuer
     and l.subject = p_subject
     and l.tenant_id = p_tenant
     and l.status = 'ACTIVE'
$$;

-- The recipe of ADR-013: nothing for PUBLIC, EXECUTE for the runtime role while the migration role
-- still owns the function, then the transfer to nexus_lookup under a transient CREATE grant.
revoke all on function lookup.service_principal_link(text, text, uuid) from public;
grant execute on function lookup.service_principal_link(text, text, uuid) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.service_principal_link(text, text, uuid) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;
