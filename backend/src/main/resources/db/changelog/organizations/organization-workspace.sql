--liquibase formatted sql

--changeset nexus:organizations-lookup-reads-organization-name
--comment: The organization lookup of ORG-03 returns name and slug: the lookup role may read exactly those two columns of tenants, through the read-only policy it already has.

-- What a person sees in their list of organizations (UC-ORG-02): name, slug, status and their
-- role. The lookup role already reads tenants (id, status) for the membership lookup; it gains
-- name and slug, and nothing else (no version, no creation time). ApprovedLookupAccess declares the
-- new columns, and the build fails if any other one is readable.
grant select (name, slug) on public.tenants to nexus_lookup;

--changeset nexus:organizations-lookup-organizations-of-principal splitStatements:true
--comment: Production organization lookup (ADR-013 recipe): the organizations where one authenticated principal holds an active membership, with name, slug, status and role, in one statement.

-- Contract: for exactly this (issuer, subject), one row per ACTIVE membership with the
-- organization's identifier, name, slug and status, and the principal's role there; nothing for an
-- unknown principal, a principal without memberships or a revoked membership. A suspended
-- organization is returned with its status (UC-ORG-02, GOV-15): the list is what tells the person
-- why the organization cannot be opened. Equality only, STRICT, ordered by slug (unique, so the
-- order is total and does not depend on collation), five columns out.
--
-- Why a second function instead of widening lookup.memberships_of_principal: that one feeds every
-- tenant resolution and should not carry columns it never needs; changing its result would also
-- break its pinned declaration. This one serves only the list of the person's own organizations.
--
-- Trust boundary: as for the membership lookup, the arguments must be the issuer and subject of a
-- principal the application authenticated; the function only guarantees that one principal never
-- learns about another.
create function lookup.organizations_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, name text, slug text, tenant_status text, role text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select t.id, t.name, t.slug, t.status, m.role
    from public.identities i
    join public.memberships m on m.identity_id = i.id
    join public.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
     and m.status = 'ACTIVE'
   order by t.slug
$$;

-- The recipe of ADR-013, in this order, in this one transaction.
revoke all on function lookup.organizations_of_principal(text, text) from public;
grant execute on function lookup.organizations_of_principal(text, text) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.organizations_of_principal(text, text) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--changeset nexus:organizations-tenants-settings-update
--comment: Organization settings of ORG-03: the runtime role may change the name of the organization bound to the transaction, together with its version.

-- Only the name is a setting (FR-ORG-06); the version moves with it, because every change is
-- written as "update ... where version = :expected" and bumps it (optimistic concurrency, ADR-006).
-- Not slug, status or created_at: the slug is immutable, and suspension is ORG-04. The canonical
-- policy of tenants is FOR ALL on id, so the update reaches only the organization of the transaction
-- and cannot move it to another identifier.
grant update (name, version) on public.tenants to nexus_app;
